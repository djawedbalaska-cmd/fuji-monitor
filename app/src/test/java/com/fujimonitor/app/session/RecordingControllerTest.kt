package com.fujimonitor.app.session

import com.fujimonitor.core.CameraCommand
import com.fujimonitor.core.CameraProperty
import com.fujimonitor.core.CameraSource
import com.fujimonitor.core.ConnectionState
import com.fujimonitor.core.PreviewFrame
import com.fujimonitor.core.PropertyValue
import com.fujimonitor.core.QualityPreset
import com.fujimonitor.core.Size
import com.fujimonitor.core.SourceCapabilities
import com.fujimonitor.core.SourceType
import com.fujimonitor.core.demo.DemoSource
import com.fujimonitor.imaging.recording.Encoder
import com.fujimonitor.imaging.recording.PreviewRecorder
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordingControllerTest {

    @Test
    fun camera_rec_and_preview_rec_are_independent() = runTest {
        val source = DemoSource(25)
        val encoder = FakeEncoder()
        val recorder = PreviewRecorder(encoder)
        val controller = RecordingController(source, recorder)
        try {
            controller.onCameraRecToggle(true)
            assertTrue(controller.cameraRecActive)
            assertEquals(CameraCommand.RecordStart, source.commands.last())

            controller.onPreviewRecordToggle(true, source.frames, File("phone.mp4"))

            controller.onCameraRecToggle(false)
            assertFalse(controller.cameraRecActive)
            assertEquals(CameraCommand.RecordStop, source.commands.last())
            assertTrue(recorder.isRecording)
            assertEquals(2, source.commands.size)
        } finally {
            controller.dispose()
        }
    }

    @Test
    fun failed_camera_rec_does_not_start_preview_recording() = runTest {
        val encoder = FakeEncoder()
        val recorder = PreviewRecorder(encoder)
        val controller = RecordingController(FailingSource(), recorder)
        try {
            controller.onCameraRecToggle(true)
            assertFalse(controller.cameraRecActive)
            assertFalse(recorder.isRecording)
            assertEquals(0, encoder.startCount)
        } finally {
            controller.dispose()
        }
    }

    @Test
    fun dispose_stops_preview_and_active_camera_recording() = runTest {
        val source = DemoSource(25)
        val encoder = FakeEncoder()
        val recorder = PreviewRecorder(encoder)
        val controller = RecordingController(source, recorder)

        controller.onCameraRecToggle(true)
        controller.onPreviewRecordToggle(true, flowOf(frame()), File("phone.mp4"))
        encoder.started.await()

        controller.dispose()

        assertFalse(controller.cameraRecActive)
        assertFalse(recorder.isRecording)
        assertEquals(1, encoder.stopCount)
        assertEquals(
            listOf(CameraCommand.RecordStart, CameraCommand.RecordStop),
            source.commands.toList(),
        )
    }

    @Test
    fun stopping_preview_recording_sends_no_camera_commands() = runTest {
        val source = DemoSource(25)
        val encoder = FakeEncoder()
        val recorder = PreviewRecorder(encoder)
        val controller = RecordingController(source, recorder)
        try {
            controller.onPreviewRecordToggle(true, flowOf(frame()), File("phone.mp4"))
            encoder.started.await()
            controller.onPreviewRecordToggle(false, flowOf(frame()), File("phone.mp4"))

            assertTrue(source.commands.isEmpty())
            assertFalse(recorder.isRecording)
            assertEquals(1, encoder.stopCount)
        } finally {
            controller.dispose()
        }
    }

    @Test
    fun preview_toggle_returns_collection_job_for_status_reporting() = runTest {
        val controller = RecordingController(DemoSource(25), PreviewRecorder(FakeEncoder()))
        try {
            val job = controller.onPreviewRecordToggle(true, flowOf(frame()), File("phone.mp4"))

            assertNotNull(job)
        } finally {
            controller.dispose()
        }
    }

    private class FakeEncoder : Encoder {
        private val stops = AtomicInteger()
        private val starts = AtomicInteger()

        val startCount: Int get() = starts.get()
        val stopCount: Int get() = stops.get()
        val started = CompletableDeferred<Unit>()

        @Volatile
        private var output: File? = null

        override fun start(width: Int, height: Int, fps: Float, output: File) {
            this.output = output
            starts.incrementAndGet()
            started.complete(Unit)
        }

        override fun encode(frame: PreviewFrame) = Unit

        override fun stop(): File {
            stops.incrementAndGet()
            return requireNotNull(output) { "encoder was not started" }
        }
    }

    private class FailingSource : CameraSource {
        override val type: SourceType = SourceType.DEMO
        override val capabilities: SourceCapabilities = SourceCapabilities(
            controlsAvailable = true,
            supportedQualities = QualityPreset.entries.toList(),
            fps = 25f,
        )
        override val frames: Flow<PreviewFrame> = flowOf(frame())
        override val connectionState: Flow<ConnectionState> =
            flowOf(ConnectionState.Disconnected)
        override val propertyEvents: Flow<CameraProperty> = emptyFlow()

        override suspend fun connect(): Result<Unit> = Result.success(Unit)
        override fun disconnect() = Unit
        override suspend fun setQuality(preset: QualityPreset): Result<Unit> = Result.success(Unit)
        override suspend fun send(command: CameraCommand): Result<Unit> =
            Result.failure(IllegalStateException("camera offline"))
        override suspend fun readProperties(): Map<CameraProperty, PropertyValue> = emptyMap()
    }
}

private fun frame(): PreviewFrame = PreviewFrame(
    size = Size(2, 2),
    pixels = intArrayOf(1, 2, 3, 4),
    timestampUs = 1_000L,
    frameRate = 30f,
)
