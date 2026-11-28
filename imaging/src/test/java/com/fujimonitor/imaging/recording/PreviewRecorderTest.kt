package com.fujimonitor.imaging.recording

import com.fujimonitor.core.PreviewFrame
import com.fujimonitor.core.Size
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PreviewRecorderTest {

    @Test
    fun preview_recorder_uses_fake_encoder() = runTest {
        val encoder = FakeEncoder()
        val recorder = PreviewRecorder(encoder)
        val output = File("preview.mp4")

        val job = recorder.start(flowOf(frame()), output)
        job.join()

        assertFalse(job.isCancelled)
        assertTrue(recorder.isRecording)
        val out = recorder.stop()!!
        assertEquals("preview.mp4", out.name)
        assertSame(output, out)
        assertEquals(1, encoder.encodedFrames)
        assertEquals(1, encoder.startCount)
        assertEquals(1, encoder.stopCount)
        assertFalse(recorder.isRecording)
    }

    @Test
    fun preview_recorder_ignores_stop_when_not_recording() {
        val encoder = FakeEncoder()
        val recorder = PreviewRecorder(encoder)

        assertEquals(null, recorder.stop())
        assertEquals(0, encoder.stopCount)
        assertFalse(recorder.isRecording)
    }

    @Test
    fun encoder_start_failure_resets_state_and_allows_a_retry() = runTest {
        val encoder = ThrowingOnceEncoder()
        val recorder = PreviewRecorder(encoder)
        val output = File("preview.mp4")

        val failed = recorder.start(flowOf(frame()), output)
        failed.join()

        assertTrue(failed.isCompleted)
        assertFalse(recorder.isRecording)
        assertEquals(0, encoder.successfulStarts)

        val retry = recorder.start(flowOf(frame()), output)
        retry.join()

        assertFalse(retry.isCancelled)
        assertTrue(recorder.isRecording)
        assertEquals(1, encoder.successfulStarts)
        assertEquals(1, encoder.encodedFrames)
        assertEquals(output, recorder.stop())
        assertFalse(recorder.isRecording)
    }

    private class ThrowingOnceEncoder : Encoder {
        private val attempts = AtomicInteger()
        private val successes = AtomicInteger()
        private val encoded = AtomicInteger()

        val successfulStarts: Int get() = successes.get()
        val encodedFrames: Int get() = encoded.get()

        @Volatile
        private var output: File? = null

        override fun start(width: Int, height: Int, fps: Float, output: File) {
            if (attempts.getAndIncrement() == 0) {
                throw IllegalStateException("encoder unavailable")
            }
            successes.incrementAndGet()
            this.output = output
        }

        override fun encode(frame: PreviewFrame) {
            encoded.incrementAndGet()
        }

        override fun stop(): File = requireNotNull(output)
    }

    private class FakeEncoder : Encoder {
        private val encoded = AtomicInteger()
        private val starts = AtomicInteger()
        private val stops = AtomicInteger()

        val encodedFrames: Int get() = encoded.get()
        val startCount: Int get() = starts.get()
        val stopCount: Int get() = stops.get()

        @Volatile
        private var output: File? = null

        override fun start(width: Int, height: Int, fps: Float, output: File) {
            assertEquals(Size(2, 2), Size(width, height))
            assertEquals(30f, fps, 0f)
            this.output = output
            starts.incrementAndGet()
        }

        override fun encode(frame: PreviewFrame) {
            encoded.incrementAndGet()
        }

        override fun stop(): File {
            stops.incrementAndGet()
            return requireNotNull(output) { "encoder was not started" }
        }
    }

    private fun frame(): PreviewFrame = PreviewFrame(
        size = Size(2, 2),
        pixels = intArrayOf(1, 2, 3, 4),
        timestampUs = 1_000L,
        frameRate = 30f,
    )
}
