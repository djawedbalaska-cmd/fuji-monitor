package com.fujimonitor.app

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.enableEdgeToEdge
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.fujimonitor.app.navigation.AppScreen
import com.fujimonitor.app.session.MonitorForegroundService
import com.fujimonitor.app.session.MonitorService
import com.fujimonitor.app.session.MonitorSessionHost
import com.fujimonitor.app.session.ScreenOnSessionController
import com.fujimonitor.app.session.SourceSwitcher
import com.fujimonitor.core.SourceType
import com.fujimonitor.core.demo.DemoSource
import com.fujimonitor.core.uvc.UsbPermissionRequester
import com.fujimonitor.core.uvc.UvcSource
import com.fujimonitor.core.wifi.JniFujiNative
import com.fujimonitor.core.wifi.WifiConnector
import com.fujimonitor.core.wifi.WifiFujiSource
import com.fujimonitor.monitor.overlay.OverlayLayoutStore
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class MainActivity : ComponentActivity() {

    private val requestCameraPermission =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }
    private lateinit var switcher: SourceSwitcher
    private lateinit var store: OverlayLayoutStore
    private lateinit var monitorService: MonitorService
    private lateinit var screenOnPreference: ScreenOnSessionController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The monitor is edge-to-edge; transparent dark scrims keep source pickers readable too.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        store = OverlayLayoutStore(getSharedPreferences(PREFERENCES_NAME, MODE_PRIVATE))
        switcher = SourceSwitcher(store)
        monitorService = (application as? MonitorApp)?.monitorService
            ?: MonitorService(applicationContext)
        screenOnPreference = ScreenOnSessionController(monitorService)

        setContent {
            FujiMonitorApp(
                switcher = switcher,
                store = store,
                screenOnPreference = screenOnPreference,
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
 * Manual source picker plus navigation to the dedicated connect page and full-screen monitor.
 *
 * [initialScreen] is a test seam: the app itself always starts on [AppScreen.SourcePicker]. A
 * non-picker initial screen does not bump [connectAttempt], so tests never auto-connect.
 */
@Composable
internal fun FujiMonitorApp(
    switcher: SourceSwitcher,
    store: OverlayLayoutStore,
    screenOnPreference: ScreenOnSessionController,
    initialScreen: AppScreen = AppScreen.SourcePicker,
    onWifiSelected: () -> Unit = {},
    onUvcSelected: () -> Unit = {},
    onDemoSelected: () -> Unit = {},
    onStartSession: () -> Unit = {},
    onStopSession: () -> Unit = {},
) {
    val source by switcher.source.collectAsState()
    val screenOn by screenOnPreference.enabled.collectAsState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var screen by remember { mutableStateOf(initialScreen) }
    var sessionActive by remember { mutableStateOf(initialScreen != AppScreen.SourcePicker) }
    var connectAttempt by remember { mutableIntStateOf(0) }
    var permissionMessage by remember { mutableStateOf<String?>(null) }
    val transportMutex = remember { Mutex() }
    var transportJob by remember { mutableStateOf<Job?>(null) }

    /** Serialize transport operations so Stop can never race a pending Reconnect/connect. */
    fun runTransportAction(action: suspend () -> Unit) {
        transportJob?.cancel()
        transportJob = scope.launch(Dispatchers.IO) {
            transportMutex.withLock { action() }
        }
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
        runTransportAction { source.disconnect() }
    }

    fun backToSources() {
        stopSession()
        connectAttempt = 0
        screen = AppScreen.SourcePicker
    }

    /**
     * User-initiated retry/reconnect: close the old transport first so Wi‑Fi cannot leak a PTP
     * handle, then issue exactly one connect call without bumping [connectAttempt] (which would
     * start a second connect from [LaunchedEffect]).
     */
    fun reconnectSource() {
        runTransportAction {
            source.disconnect()
            source.connect()
        }
        if (source.type == SourceType.WIFI) screen = AppScreen.CameraConnect
    }

    // Android 13+ needs NEARBY_WIFI_DEVICES (Location is still required for reliable SSID reads).
    // Only a granted result switches to the Wi-Fi source, so denied permissions never connect.
    val requestWifiPermissions =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
            val sdk = Build.VERSION.SDK_INT
            if (WifiPermissionPolicy.canConnect(sdk, granted)) {
                permissionMessage = null
                onWifiSelected()
                startSession()
                connectAttempt++
                screen = AppScreen.CameraConnect
            } else {
                permissionMessage = WifiPermissionPolicy.denialMessage(sdk)
            }
        }

    LaunchedEffect(source, sessionActive, connectAttempt) {
        if (sessionActive && connectAttempt > 0) {
            // Wi-Fi setup and USB permission can block; never connect on Main.
            runTransportAction { source.connect() }
        }
    }

    if (screen != AppScreen.SourcePicker) {
        val captureDirectory = remember { File(context.filesDir, "captures") }
        MonitorSessionHost(
            source = source,
            store = store,
            screen = screen,
            connection = source.connectionState,
            captureDirectory = captureDirectory,
            onRetry = ::reconnectSource,
            onReconnect = ::reconnectSource,
            onLiveViewReady = { screen = AppScreen.Monitor },
            onBackToSources = ::backToSources,
            onStopSession = ::stopSession,
            modifier = Modifier.fillMaxSize(),
        )
        return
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
                Button(
                    onClick = {
                        onUvcSelected()
                        startSession()
                        connectAttempt++
                        screen = AppScreen.Monitor
                    },
                ) { Text("HDMI / UVC") }
                Button(
                    onClick = {
                        onDemoSelected()
                        startSession()
                        connectAttempt++
                        screen = AppScreen.Monitor
                    },
                ) { Text("Demo") }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(onClick = ::startSession, enabled = !sessionActive) {
                    Text("Start session")
                }
                Button(onClick = ::stopSession, enabled = sessionActive) {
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
        }
    }
}
