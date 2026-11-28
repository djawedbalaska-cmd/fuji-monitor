package com.fujimonitor.app

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.fujimonitor.app.control.ControlPanel
import com.fujimonitor.app.control.ControlViewModel
import com.fujimonitor.app.monitor.MonitorScreen
import com.fujimonitor.app.monitor.MonitorViewModel
import com.fujimonitor.app.session.MonitorForegroundService
import com.fujimonitor.app.session.MonitorService
import com.fujimonitor.app.session.PreviewCaptureController
import com.fujimonitor.app.session.ScreenOnSessionController
import com.fujimonitor.app.session.SourceSwitcher
import com.fujimonitor.app.session.SourceViewModelStoreOwner
import com.fujimonitor.core.CameraSource
import com.fujimonitor.core.ConnectionState
import com.fujimonitor.core.demo.DemoSource
import com.fujimonitor.core.uvc.UsbPermissionRequester
import com.fujimonitor.core.uvc.UvcSource
import com.fujimonitor.core.wifi.JniFujiNative
import com.fujimonitor.core.wifi.WifiConnector
import com.fujimonitor.core.wifi.WifiFujiSource
import com.fujimonitor.monitor.overlay.OverlayLayoutStore
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private val requestCameraPermission =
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
                // Wi-Fi permissions are requested and checked in SourcePickerScreen before this
                // callback fires, so a denied Android 13+ request never starts a Wi-Fi connect.
                onWifiSelected = {
                    switcher.switch(WifiFujiSource(JniFujiNative(), WifiConnector(this)))
                },
                onUvcSelected = {
                    requestCameraPermission.launch(arrayOf(Manifest.permission.CAMERA))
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
    val context = LocalContext.current
    var permissionMessage by remember { mutableStateOf<String?>(null) }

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

    // Android 13+ needs NEARBY_WIFI_DEVICES (with location kept as a fallback for SSID reads).
    // Only a granted result switches to the Wi-Fi source, so LaunchedEffect cannot connect early.
    val requestWifiPermissions =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
            val sdk = Build.VERSION.SDK_INT
            if (WifiPermissionPolicy.canConnect(sdk, granted)) {
                permissionMessage = null
                onWifiSelected()
                startSession()
            } else {
                permissionMessage = WifiPermissionPolicy.denialMessage(sdk)
            }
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
                Button(
                    onClick = {
                        permissionMessage = null
                        requestWifiPermissions.launch(
                            WifiPermissionPolicy.permissionsFor(Build.VERSION.SDK_INT),
                        )
                    },
                ) { Text("Wi‑Fi") }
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
            permissionMessage?.let { message ->
                Text(text = message, color = Color(0xFFFF8A80))
            }

            if (sessionActive) {
                // A source switch produces a new owner, so ViewModels and capture state are
                // scoped to that source while the shared [store] preserves every tool window.
                val captureDirectory = remember { File(context.filesDir, "captures") }
                val viewModelOwner = remember(source) { SourceViewModelStoreOwner() }
                val monitorViewModel = remember(source, viewModelOwner, store) {
                    ViewModelProvider(
                        viewModelOwner,
                        monitorViewModelFactory(source, store),
                    )[MonitorViewModel::class.java]
                }
                val controlViewModel = remember(source) { ControlViewModel(source) }
                val captureController = remember(source, captureDirectory) {
                    PreviewCaptureController(source, captureDirectory)
                }
                DisposableEffect(source, viewModelOwner) {
                    onDispose {
                        controlViewModel.dispose()
                        captureController.dispose()
                        // Clearing the owner calls onCleared(); the ViewModel cancels its own
                        // viewModelScope. The Activity must not cancel that scope directly.
                        viewModelOwner.clear()
                    }
                }

                MonitorScreen(
                    viewModel = monitorViewModel,
                    modifier = Modifier.weight(1f),
                    capture = captureController,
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

@Suppress("UNCHECKED_CAST")
private fun monitorViewModelFactory(
    source: CameraSource,
    store: OverlayLayoutStore,
): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(MonitorViewModel::class.java)) {
            return MonitorViewModel(source, store) as T
        }
        throw IllegalArgumentException("Unknown ViewModel: $modelClass")
    }
}

private fun ConnectionState.label(): String = when (this) {
    ConnectionState.Disconnected -> "Disconnected"
    ConnectionState.Connecting -> "Connecting…"
    ConnectionState.Connected -> "Connected"
    is ConnectionState.Error -> "Error: $message"
}
