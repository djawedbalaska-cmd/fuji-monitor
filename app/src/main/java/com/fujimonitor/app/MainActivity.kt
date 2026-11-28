package com.fujimonitor.app

import android.Manifest
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewModelScope
import com.fujimonitor.app.control.ControlPanel
import com.fujimonitor.app.control.ControlViewModel
import com.fujimonitor.app.monitor.MonitorScreen
import com.fujimonitor.app.monitor.MonitorViewModel
import com.fujimonitor.app.session.MonitorForegroundService
import com.fujimonitor.app.session.MonitorService
import com.fujimonitor.app.session.ScreenOnSessionController
import com.fujimonitor.app.session.SourceSwitcher
import com.fujimonitor.core.ConnectionState
import com.fujimonitor.core.demo.DemoSource
import com.fujimonitor.core.uvc.UsbPermissionRequester
import com.fujimonitor.core.uvc.UvcSource
import com.fujimonitor.core.wifi.JniFujiNative
import com.fujimonitor.core.wifi.WifiConnector
import com.fujimonitor.core.wifi.WifiFujiSource
import com.fujimonitor.monitor.overlay.OverlayLayoutStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private val requestPermissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }
    private lateinit var switcher: SourceSwitcher
    private lateinit var store: OverlayLayoutStore
    private lateinit var monitorService: MonitorService
    private lateinit var screenOnPreference: ScreenOnSessionController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = OverlayLayoutStore(getSharedPreferences(PREFERENCES_NAME, MODE_PRIVATE))
        switcher = SourceSwitcher(store)
        monitorService = (application as? MonitorApp)?.monitorService
            ?: MonitorService(applicationContext)
        screenOnPreference = ScreenOnSessionController(monitorService)

        setContent {
            SourcePickerScreen(
                switcher = switcher,
                store = store,
                screenOnPreference = screenOnPreference,
                onWifiSelected = {
                    requestPermissions.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION))
                    switcher.switch(WifiFujiSource(JniFujiNative(), WifiConnector(this)))
                },
                onUvcSelected = {
                    requestPermissions.launch(arrayOf(Manifest.permission.CAMERA))
                    switcher.switch(UvcSource(UsbPermissionRequester(this)))
                },
                onDemoSelected = { switcher.switch(DemoSource(25)) },
                onStartSession = ::startMonitoringService,
                onStopSession = ::stopMonitoringService,
            )
        }
    }

    override fun onDestroy() {
        if (isFinishing) {
            stopMonitoringService()
            screenOnPreference.onSessionStopped()
        }
        switcher.close()
        super.onDestroy()
    }

    private fun startMonitoringService() {
        ContextCompat.startForegroundService(
            this,
            Intent(this, MonitorForegroundService::class.java),
        )
    }

    private fun stopMonitoringService() {
        val intent = Intent(this, MonitorForegroundService::class.java).apply {
            action = MonitorForegroundService.ACTION_STOP
        }
        startService(intent)
    }

    private companion object {
        const val PREFERENCES_NAME = "fuji-monitor"
    }
}

/**
 * Source picker plus the session shell. Selecting a transport starts a session, which owns the
 * foreground service and one connection attempt; source switches create fresh ViewModels keyed
 * by the source while the shared [store] preserves every tool window.
 */
@Composable
fun SourcePickerScreen(
    switcher: SourceSwitcher,
    store: OverlayLayoutStore,
    screenOnPreference: ScreenOnSessionController,
    onWifiSelected: () -> Unit,
    onUvcSelected: () -> Unit,
    onDemoSelected: () -> Unit,
    onStartSession: () -> Unit,
    onStopSession: () -> Unit,
) {
    val source by switcher.source.collectAsState()
    val connection by source.connectionState.collectAsState(initial = ConnectionState.Disconnected)
    var sessionActive by remember { mutableStateOf(false) }
    val screenOn by screenOnPreference.enabled.collectAsState()
    val scope = rememberCoroutineScope()

    fun connect() {
        scope.launch(Dispatchers.IO) { source.connect() }
    }

    fun startSession() {
        onStartSession()
        screenOnPreference.onSessionStarted()
        sessionActive = true
    }

    fun stopSession() {
        onStopSession()
        screenOnPreference.onSessionStopped()
        sessionActive = false
        scope.launch(Dispatchers.IO) { source.disconnect() }
    }

    LaunchedEffect(source, sessionActive) {
        if (sessionActive) {
            // Wi-Fi setup and USB permission can block; never connect on Main.
            withContext(Dispatchers.IO) { source.connect() }
        }
    }

    MaterialTheme {
        Column(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(text = "Fuji Monitor", style = MaterialTheme.typography.headlineMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onWifiSelected(); startSession() }) { Text("Wi‑Fi") }
                Button(onClick = { onUvcSelected(); startSession() }) { Text("HDMI / UVC") }
                Button(onClick = { onDemoSelected(); startSession() }) { Text("Demo") }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(onClick = { startSession() }, enabled = !sessionActive) {
                    Text("Start session")
                }
                Button(onClick = { stopSession() }, enabled = sessionActive) {
                    Text("Stop session")
                }
                FilterChip(
                    selected = screenOn,
                    enabled = sessionActive,
                    onClick = { screenOnPreference.setEnabled(!screenOn) },
                    label = { Text("Screen stays on") },
                )
            }

            if (sessionActive) {
                // A source switch produces a new key, therefore a new pipeline and control state.
                val monitorViewModel = remember(source) { MonitorViewModel(source, store) }
                val controlViewModel = remember(source) { ControlViewModel(source) }
                DisposableEffect(source) {
                    onDispose {
                        controlViewModel.dispose()
                        monitorViewModel.viewModelScope.cancel()
                    }
                }

                MonitorScreen(
                    viewModel = monitorViewModel,
                    modifier = Modifier.weight(1f),
                    trailingControls = {
                        Text(
                            text = connection.label(),
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                        )
                        if (connection is ConnectionState.Connecting ||
                            connection is ConnectionState.Error ||
                            connection is ConnectionState.Disconnected
                        ) {
                            Button(onClick = { connect() }) { Text("Reconnect") }
                        }
                    },
                )
                if (controlViewModel.controlsAvailable) {
                    ControlPanel(controlViewModel)
                }
            }
        }
    }
}

private fun ConnectionState.label(): String = when (this) {
    ConnectionState.Disconnected -> "Disconnected"
    ConnectionState.Connecting -> "Connecting…"
    ConnectionState.Connected -> "Connected"
    is ConnectionState.Error -> "Error: $message"
}
