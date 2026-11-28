package com.fujimonitor.app.session

import com.fujimonitor.core.CameraCommand
import com.fujimonitor.core.PreviewFrame
import com.fujimonitor.core.Size
import com.fujimonitor.core.demo.DemoSource
import com.fujimonitor.imaging.recording.Encoder
import com.fujimonitor.imaging.recording.PreviewRecorder
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [30])
class PreviewCaptureControllerTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun toggle_starts_preview_recording_in_app_owned_directory() = runTest {
        val source = DemoSource(25)
        val encoder = FakeEncoder()
        val controller = PreviewCaptureController(
            source = source,
            outputDirectory = temp.root,
            recorder = PreviewRecorder(encoder),
            clock = { 1234L },
        )
        try {
            controller.toggleRecording(flowOf(frame()))
            encoder.started.await()

            assertTrue(controller.state.value.recording)
            assertEquals(null, controller.state.value.error)
            assertNotNull(controller.state.value.status)
            assertTrue(controller.state.value.status!!.contains("preview-1234.mp4"))
            assertEquals(temp.root, encoder.output?.parentFile)
            assertTrue(source.commands.isEmpty())
        } finally {
            controller.dispose()
        }
    }

    @Test
    fun second_toggle_stops_preview_without_sending_camera_commands() = runTest {
        val source = DemoSource(25)
        val encoder = FakeEncoder()
        val controller = PreviewCaptureController(
            source,
            temp.root,
            PreviewRecorder(encoder),
            clock = { 1234L },
        )

        controller.toggleRecording(flowOf(frame()))
        encoder.started.await()
        controller.toggleRecording(flowOf(frame()))

        assertFalse(controller.state.value.recording)
        assertEquals(1, encoder.stopCount)
        assertTrue(source.commands.isEmpty())
        assertEquals(emptyList<CameraCommand>(), source.commands.toList())
    }

    @Test
    fun grab_still_saves_jpeg_and_reports_path() = runTest {
        val controller = PreviewCaptureController(DemoSource(25), temp.root, clock = { 1234L })

        controller.grabStill(frame())

        val expected = File(temp.root, "still-1234.jpg")
        assertTrue("Expected $expected to exist", expected.exists())
        assertEquals(null, controller.state.value.error)
        assertTrue(controller.state.value.status!!.contains("still-1234.jpg"))
    }

    @Test
    fun grab_still_without_frame_reports_error() = runTest {
        val controller = PreviewCaptureController(DemoSource(25), temp.root, clock = { 1234L })

        controller.grabStill(null)

        assertNotNull(controller.state.value.error)
        assertEquals(false, controller.state.value.recording)
    }

    @Test
    fun dispose_stops_an_active_preview_recording() = runTest {
        val encoder = FakeEncoder()
        val controller = PreviewCaptureController(
            DemoSource(25),
            temp.root,
            PreviewRecorder(encoder),
        )
        controller.toggleRecording(flowOf(frame()))
        encoder.started.await()

        controller.dispose()

        assertFalse(controller.state.value.recording)
        assertEquals(1, encoder.stopCount)
    }

    private class FakeEncoder : Encoder {
        private val starts = AtomicInteger()
        private val stops = AtomicInteger()
        val started = CompletableDeferred<Unit>()
        var output: File? = null
            private set
        val startCount: Int get() = starts.get()
        val stopCount: Int get() = stops.get()

        override fun start(width: Int, height: Int, fps: Float, output: File) {
            this.output = output
            starts.incrementAndGet()
            started.complete(Unit)
        }

        override fun encode(frame: PreviewFrame) = Unit

        override fun stop(): File {
            stops.incrementAndGet()
            return requireNotNull(output)
        }
    }
}

private fun frame() = PreviewFrame(
    size = Size(2, 2),
    pixels = intArrayOf(-1, -1, -1, -1),
    timestampUs = 1_000L,
    frameRate = 25f,
)
