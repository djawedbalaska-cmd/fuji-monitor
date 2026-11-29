package com.fujimonitor.app.connect

import com.fujimonitor.core.ConnectionState
import com.fujimonitor.imaging.pipeline.ProcessedFrame
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** User-visible state of a Camera Wi‑Fi connection attempt. */
sealed interface CameraConnectStatus {
    data object Setup : CameraConnectStatus
    data object Connecting : CameraConnectStatus
    data object WaitingForLiveView : CameraConnectStatus
    data object Ready : CameraConnectStatus
    data class Error(val message: String) : CameraConnectStatus
}

/**
 * Gates monitor entry on both a connected transport and a first live frame.
 *
 * Connection errors are surfaced verbatim. A camera that accepts PTP but never sends a frame
 * times out into an explicit error instead of leaving the user looking at a black monitor.
 */
class CameraConnectGate(
    connection: Flow<ConnectionState>,
    frames: Flow<ProcessedFrame>,
    scope: CoroutineScope,
    noFrameTimeoutMs: Long = 10_000L,
) {
    private val _status = MutableStateFlow<CameraConnectStatus>(CameraConnectStatus.Setup)
    val status: StateFlow<CameraConnectStatus> = _status.asStateFlow()

    private var timeoutJob: Job? = null
    private var sawConnected = false

    init {
        scope.launch {
            connection.collect { state ->
                when (state) {
                    ConnectionState.Disconnected -> {
                        timeoutJob?.cancel()
                        sawConnected = false
                        _status.value = CameraConnectStatus.Setup
                    }
                    ConnectionState.Connecting -> {
                        // Every new attempt starts a fresh live-view wait window, including a retry
                        // after the no-frame timeout where the previous handle was still open.
                        timeoutJob?.cancel()
                        sawConnected = false
                        _status.value = CameraConnectStatus.Connecting
                    }
                    ConnectionState.Connected -> {
                        if (!sawConnected) {
                            timeoutJob?.cancel()
                            sawConnected = true
                            _status.value = CameraConnectStatus.WaitingForLiveView
                            timeoutJob = launch {
                                delay(noFrameTimeoutMs)
                                if (_status.value == CameraConnectStatus.WaitingForLiveView) {
                                    _status.value = CameraConnectStatus.Error(NO_FRAME_MESSAGE)
                                }
                            }
                        }
                    }
                    is ConnectionState.Error -> {
                        timeoutJob?.cancel()
                        sawConnected = false
                        _status.value = CameraConnectStatus.Error(state.message)
                    }
                }
            }
        }
        scope.launch {
            frames.collect {
                if (_status.value == CameraConnectStatus.WaitingForLiveView) {
                    timeoutJob?.cancel()
                    _status.value = CameraConnectStatus.Ready
                }
            }
        }
    }

    companion object {
        const val NO_FRAME_MESSAGE =
            "No live view from camera. Check camera output and Wi-Fi connection."
    }
}
