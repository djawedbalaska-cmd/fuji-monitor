package com.fujimonitor.app.connect

import com.fujimonitor.core.ConnectionState
import com.fujimonitor.core.PreviewFrame
import com.fujimonitor.core.Size
import com.fujimonitor.imaging.pipeline.ProcessedFrame
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CameraConnectGateTest {

    private fun frame(): ProcessedFrame = ProcessedFrame(
        pixels = intArrayOf(0),
        scopeSource = PreviewFrame(Size(1, 1), intArrayOf(0), 0L, 25f),
    )

    @Test
    fun status_tracks_connection_and_first_frame() = runTest {
        val connection = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
        val frames = MutableSharedFlow<ProcessedFrame>()
        val gate = CameraConnectGate(connection, frames, backgroundScope)

        assertEquals(CameraConnectStatus.Setup, gate.status.value)

        connection.value = ConnectionState.Connecting
        runCurrent()
        assertEquals(CameraConnectStatus.Connecting, gate.status.value)

        connection.value = ConnectionState.Connected
        runCurrent()
        assertEquals(CameraConnectStatus.WaitingForLiveView, gate.status.value)

        frames.emit(frame())
        runCurrent()
        assertEquals(CameraConnectStatus.Ready, gate.status.value)

        val error = "Camera Wi-Fi is not the active network; join the camera AP manually"
        connection.value = ConnectionState.Error(error)
        runCurrent()
        assertEquals(CameraConnectStatus.Error(error), gate.status.value)
    }

    @Test
    fun no_frame_timeout_emits_error_only_after_connected() = runTest {
        val connection = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
        val frames = MutableSharedFlow<ProcessedFrame>()
        val gate = CameraConnectGate(connection, frames, backgroundScope, noFrameTimeoutMs = 1_000L)

        advanceTimeBy(1_001L)
        assertEquals(CameraConnectStatus.Setup, gate.status.value)

        connection.value = ConnectionState.Connected
        runCurrent()
        assertEquals(CameraConnectStatus.WaitingForLiveView, gate.status.value)
        advanceTimeBy(999L)
        assertEquals(CameraConnectStatus.WaitingForLiveView, gate.status.value)
        advanceTimeBy(2L)
        assertEquals(
            CameraConnectStatus.Error(CameraConnectGate.NO_FRAME_MESSAGE),
            gate.status.value,
        )
    }

    @Test
    fun frame_before_connected_does_not_mark_live_view_ready() = runTest {
        val connection = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
        val frames = MutableSharedFlow<ProcessedFrame>()
        val gate = CameraConnectGate(connection, frames, backgroundScope, noFrameTimeoutMs = 10_000L)

        frames.emit(frame())
        runCurrent()
        assertEquals(CameraConnectStatus.Setup, gate.status.value)

        connection.value = ConnectionState.Connected
        runCurrent()
        assertEquals(CameraConnectStatus.WaitingForLiveView, gate.status.value)
    }

    @Test
    fun repeated_connected_does_not_cancel_live_view_timeout() = runTest {
        val connection = MutableSharedFlow<ConnectionState>(extraBufferCapacity = 4)
        val frames = MutableSharedFlow<ProcessedFrame>()
        val gate = CameraConnectGate(connection, frames, backgroundScope, noFrameTimeoutMs = 1_000L)

        connection.emit(ConnectionState.Connected)
        runCurrent()
        connection.emit(ConnectionState.Connected)
        runCurrent()
        assertEquals(CameraConnectStatus.WaitingForLiveView, gate.status.value)

        advanceTimeBy(1_001L)
        runCurrent()
        assertEquals(
            CameraConnectStatus.Error(CameraConnectGate.NO_FRAME_MESSAGE),
            gate.status.value,
        )
    }

    @Test
    fun retry_after_no_frame_timeout_accepts_new_connection_and_frame() = runTest {
        val connection = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
        val frames = MutableSharedFlow<ProcessedFrame>()
        val gate = CameraConnectGate(connection, frames, backgroundScope, noFrameTimeoutMs = 1_000L)

        connection.value = ConnectionState.Connected
        runCurrent()
        assertEquals(CameraConnectStatus.WaitingForLiveView, gate.status.value)
        advanceTimeBy(1_001L)
        runCurrent()
        assertEquals(
            CameraConnectStatus.Error(CameraConnectGate.NO_FRAME_MESSAGE),
            gate.status.value,
        )

        connection.value = ConnectionState.Connecting
        runCurrent()
        connection.value = ConnectionState.Connected
        runCurrent()
        assertEquals(CameraConnectStatus.WaitingForLiveView, gate.status.value)

        frames.emit(frame())
        runCurrent()
        assertEquals(CameraConnectStatus.Ready, gate.status.value)
    }
}
