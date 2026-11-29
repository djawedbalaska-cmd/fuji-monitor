package com.fujimonitor.app.session

import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.fujimonitor.app.connect.CameraConnectGate
import com.fujimonitor.app.connect.CameraConnectScreen
import com.fujimonitor.app.connect.CameraConnectStatus
import com.fujimonitor.app.control.ControlPanel
import com.fujimonitor.app.control.ControlViewModel
import com.fujimonitor.app.monitor.MonitorScreen
import com.fujimonitor.app.monitor.MonitorViewModel
import com.fujimonitor.app.navigation.AppScreen
import com.fujimonitor.core.CameraSource
import com.fujimonitor.core.ConnectionState
import com.fujimonitor.monitor.overlay.OverlayLayoutStore
import java.io.File
import kotlinx.coroutines.flow.Flow

/**
 * Owns exactly one monitoring session for one source.
 *
 * Navigation between the connect page and the monitor must never create a second frame
 * pipeline, so all source-scoped objects live here and are keyed by [source]. The shared
 * [store] survives source switches; the session objects do not.
 */
@Composable
internal fun MonitorSessionHost(
    source: CameraSource,
    store: OverlayLayoutStore,
    screen: AppScreen,
    connection: Flow<ConnectionState>,
    captureDirectory: File,
    onRetry: () -> Unit,
    onLiveViewReady: () -> Unit,
    onBackToSources: () -> Unit,
    onStopSession: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val owner = remember(source) { SourceViewModelStoreOwner() }
    val monitorViewModel = remember(source, owner, store) {
        ViewModelProvider(owner, monitorViewModelFactory(source, store))[MonitorViewModel::class.java]
    }
    val controlViewModel = remember(source) { ControlViewModel(source) }
    val captureController = remember(source, captureDirectory) {
        PreviewCaptureController(source, captureDirectory)
    }

    val scope = rememberCoroutineScope()
    val gate = remember(source, scope) {
        CameraConnectGate(
            connection = connection,
            frames = monitorViewModel.frames,
            scope = scope,
        )
    }
    val gateStatus by gate.status.collectAsState()
    val connectionState by connection.collectAsState(initial = ConnectionState.Disconnected)

    DisposableEffect(source, owner) {
        onDispose {
            controlViewModel.dispose()
            captureController.dispose()
            // Clearing the owner calls onCleared(); the ViewModel cancels its own viewModelScope.
            owner.clear()
        }
    }

    LaunchedEffect(gateStatus) {
        if (gateStatus is CameraConnectStatus.Ready) onLiveViewReady()
    }

    if (screen == AppScreen.CameraConnect) {
        CameraConnectScreen(
            status = gateStatus,
            onRetry = onRetry,
            onBack = onBackToSources,
            modifier = modifier,
        )
        return
    }

    MonitorScreen(
        viewModel = monitorViewModel,
        modifier = modifier,
        capture = captureController,
        trailingControls = {
            Text(
                text = connectionState.label(),
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
            )
            Button(onClick = onRetry) { Text("Reconnect") }
        },
    )
    if (controlViewModel.controlsAvailable) {
        ControlPanel(controlViewModel)
    }
}

@Suppress("UNCHECKED_CAST")
internal fun monitorViewModelFactory(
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

internal fun ConnectionState.label(): String = when (this) {
    ConnectionState.Disconnected -> "Disconnected"
    ConnectionState.Connecting -> "Connecting…"
    ConnectionState.Connected -> "Connected"
    is ConnectionState.Error -> "Error: $message"
}
