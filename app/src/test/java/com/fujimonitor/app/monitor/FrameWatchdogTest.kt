package com.fujimonitor.app.monitor

import com.fujimonitor.core.PreviewFrame
import com.fujimonitor.core.Size
import com.fujimonitor.imaging.pipeline.ProcessedFrame
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FrameWatchdogTest {

    private fun frame() = ProcessedFrame(
        pixels = IntArray(4),
        scopeSource = PreviewFrame(Size(2, 2), IntArray(4), 0L, 25f),
    )

    @Test
    fun frame_watchdog_starts_fresh() = runTest {
        val frames = MutableSharedFlow<ProcessedFrame>()
        val watchdog = FrameWatchdog(frames, backgroundScope)

        assertFalse(watchdog.stale.value)
    }

    @Test
    fun frame_watchdog_marks_frames_stale_after_timeout() = runTest {
        val frames = MutableSharedFlow<ProcessedFrame>()
        val watchdog = FrameWatchdog(frames, backgroundScope)
        runCurrent()

        advanceTimeBy(3_001L)
        runCurrent()

        assertTrue(watchdog.stale.value)
    }

    @Test
    fun fresh_frame_clears_stale_state() = runTest {
        val frames = MutableSharedFlow<ProcessedFrame>()
        val watchdog = FrameWatchdog(frames, backgroundScope)
        runCurrent()
        advanceTimeBy(3_001L)
        runCurrent()
        assertTrue(watchdog.stale.value)

        frames.emit(frame())
        runCurrent()

        assertFalse(watchdog.stale.value)
    }

    @Test
    fun timeout_restarts_after_each_frame() = runTest {
        val frames = MutableSharedFlow<ProcessedFrame>()
        val watchdog = FrameWatchdog(frames, backgroundScope)
        runCurrent()

        frames.emit(frame())
        runCurrent()
        advanceTimeBy(2_999L)
        runCurrent()
        assertFalse(watchdog.stale.value)

        advanceTimeBy(2L)
        runCurrent()
        assertTrue(watchdog.stale.value)
    }
}
