package com.fujimonitor.core.uvc

import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbManager
import android.view.Surface
import com.fujimonitor.core.CameraCommand
import com.fujimonitor.core.ConnectionState
import com.fujimonitor.core.PreviewFrame
import com.fujimonitor.core.QualityPreset
import com.fujimonitor.core.Size
import com.fujimonitor.core.SourceType
import com.mikimn.droiduvc.StreamFormat
import com.mikimn.droiduvc.StreamMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [30])
class UvcSourceTest {

    @Test
    fun permission_denied_emits_error() = runTest {
        val source = UvcSource(FakePermissionRequester(granted = false))
        val result = source.connect()
        assertTrue(result.isFailure)
        assertTrue(source.connectionState.first() is ConnectionState.Error)
        assertEquals(SourceType.UVC, source.type)
    }

    @Test
    fun uvc_reports_no_camera_controls() {
        val source = UvcSource(FakePermissionRequester(granted = true))
        assertFalse(source.capabilities.controlsAvailable)
    }

    @Test
    fun send_never_sends_camera_commands() = runTest {
        val adapter = FakeCameraAdapter()
        val requester = FakePermissionRequester()
        val source = testSource(requester, adapter)
        assertTrue(source.connect().isSuccess)

        val result = source.send(CameraCommand.Shutter)

        assertTrue(result.isFailure)
        assertEquals(
            "Camera controls are unavailable over UVC",
            result.exceptionOrNull()?.message,
        )
        assertEquals(0, adapter.commandCalls)
        assertEquals(1, adapter.startCalls)
        assertEquals(0, adapter.stopCalls)
        assertTrue(source.readProperties().isEmpty())
        assertEquals(0, requester.unregisterCalls)
    }

    @Test
    fun set_quality_changes_negotiated_mode() = runTest {
        val adapter = FakeCameraAdapter()
        val source = testSource(FakePermissionRequester(), adapter)
        assertTrue(source.connect().isSuccess)
        assertEquals(StreamMode(StreamFormat.MJPEG, 1920, 1080, 60), adapter.startedModes.last())

        assertTrue(source.setQuality(QualityPreset.LOW).isSuccess)

        assertEquals(StreamMode(StreamFormat.MJPEG, 640, 360, 30), adapter.startedModes.last())
        assertEquals(1, adapter.stopCalls)
        assertEquals(30f, source.capabilities.fps, 0.001f)
        assertEquals(30f, source.frames.first().frameRate, 0.001f)
    }

    @Test
    fun detach_emits_error() = runTest {
        val requester = FakePermissionRequester()
        val source = testSource(requester, FakeCameraAdapter())
        assertTrue(source.connect().isSuccess)
        val error = async { source.connectionState.first { it is ConnectionState.Error } }

        requester.detach()

        assertEquals(ConnectionState.Error("UVC camera detached"), error.await())
        assertEquals(1, requester.unregisterCalls)
    }

    @Test
    fun frames_carry_negotiated_fps() = runTest {
        val source = testSource(FakePermissionRequester(), FakeCameraAdapter())
        assertTrue(source.connect().isSuccess)

        val frame = source.frames.first()

        assertEquals(60f, frame.frameRate, 0.001f)
        assertEquals(60f, source.capabilities.fps, 0.001f)
        assertEquals(Size(1920, 1080), frame.size)
        assertEquals(frame.size.width * frame.size.height, frame.pixels.size)
    }

    @Test
    fun negotiated_mode_drives_emitted_frames() = runTest {
        val negotiated = StreamMode(StreamFormat.MJPEG, 1280, 720, 30)
        val adapter = FakeCameraAdapter(negotiatedMode = negotiated)
        val readers = mutableListOf<FakeFrameReader>()
        val source = testSource(FakePermissionRequester(), adapter, readers)

        assertTrue(source.connect().isSuccess)

        val frame = source.frames.first()
        assertEquals(Size(1280, 720), frame.size)
        assertEquals(30f, frame.frameRate, 0.001f)
        assertEquals(30f, source.capabilities.fps, 0.001f)
        assertEquals(2, adapter.startCalls)
        assertEquals(StreamMode(StreamFormat.MJPEG, 1920, 1080, 60), adapter.startedModes[0])
        assertEquals(negotiated, adapter.startedModes[1])
        assertEquals(2, readers.size)
        assertEquals(1, readers[0].closeCalls)
        assertEquals(0, readers[1].closeCalls)
    }

    @Test
    fun negotiated_fps_is_fallback_when_reader_restart_fails() = runTest {
        val negotiated = StreamMode(StreamFormat.MJPEG, 1280, 720, 30)
        val adapter = FakeCameraAdapter(negotiatedMode = negotiated, failOnStart = 2)
        val readers = mutableListOf<FakeFrameReader>()
        val source = testSource(FakePermissionRequester(), adapter, readers)

        assertTrue(source.connect().isSuccess)
        readers[0].emit()

        val frame = source.frames.first { it.frameRate == 30f }
        assertEquals(30f, frame.frameRate, 0.001f)
        assertEquals(30f, source.capabilities.fps, 0.001f)
        assertEquals(2, adapter.startCalls)
        assertEquals(2, readers.size)
        assertEquals(0, readers[0].closeCalls)
        assertEquals(1, readers[1].closeCalls)
    }

    @Test
    fun set_quality_restart_failure_clears_session_and_releases_resources() = runTest {
        val adapter = FakeCameraAdapter(failOnStart = 2)
        val readers = mutableListOf<FakeFrameReader>()
        val source = testSource(FakePermissionRequester(), adapter, readers)
        assertTrue(source.connect().isSuccess)

        val failed = source.setQuality(QualityPreset.LOW)

        assertTrue(failed.isFailure)
        assertTrue(source.connectionState.first() is ConnectionState.Error)
        assertEquals(1, adapter.closeCalls)
        assertEquals(2, readers[0].closeCalls)
        val startsAfterFailure = adapter.startCalls

        assertTrue(source.setQuality(QualityPreset.MEDIUM).isSuccess)
        assertEquals(startsAfterFailure, adapter.startCalls)
    }

    @Test
    fun choose_mode_medium_prefers_closest_area() {
        assertEquals(
            StreamMode(StreamFormat.MJPEG, 1280, 720, 30),
            UvcSource.chooseMode(
                listOf(
                    StreamMode(StreamFormat.YUYV, 3840, 2160, 60),
                    StreamMode(StreamFormat.MJPEG, 640, 360, 30),
                    StreamMode(StreamFormat.MJPEG, 1280, 720, 30),
                    StreamMode(StreamFormat.MJPEG, 1920, 1080, 60),
                ),
                QualityPreset.MEDIUM,
            ),
        )
    }

    @Test
    fun choose_mode_high_falls_back_to_highest_fps_below_30() {
        assertEquals(
            StreamMode(StreamFormat.MJPEG, 640, 360, 24),
            UvcSource.chooseMode(
                listOf(
                    StreamMode(StreamFormat.YUYV, 3840, 2160, 15),
                    StreamMode(StreamFormat.MJPEG, 1920, 1080, 15),
                    StreamMode(StreamFormat.MJPEG, 640, 360, 24),
                ),
                QualityPreset.HIGH,
            ),
        )
    }

    private fun testSource(
        requester: FakePermissionRequester,
        adapter: FakeCameraAdapter,
        readers: MutableList<FakeFrameReader> = mutableListOf(),
    ): UvcSource = UvcSource(
        requester = requester,
        cameraFactory = { adapter },
        frameReaderFactory = { size, fps, sink ->
            FakeFrameReader(size, fps, sink).also { readers += it }
        },
        ioDispatcher = Dispatchers.IO,
    )
}

private class FakePermissionRequester(
    private val granted: Boolean = true,
    private val device: UsbDevice = fakeUvcDevice(),
) : UsbPermissionRequester() {
    var unregisterCalls: Int = 0
        private set
    private var detachCallback: (() -> Unit)? = null

    override fun request(device: UsbDevice): Boolean = granted
    override fun attachedDevices(): List<UsbDevice> = listOf(device)

    override fun openConnection(device: UsbDevice): UsbDeviceConnection? {
        val manager = RuntimeEnvironment.getApplication()
            .getSystemService(Context.USB_SERVICE) as UsbManager
        return manager.openDevice(device)
    }

    override fun registerDetachListener(onDetach: () -> Unit) {
        detachCallback = onDetach
    }

    override fun unregister() {
        unregisterCalls++
        detachCallback = null
    }

    fun detach() {
        detachCallback?.invoke()
    }
}

private class FakeCameraAdapter(
    private val negotiatedMode: StreamMode? = null,
    private val failOnStart: Int? = null,
) : UvcCameraAdapter {
    val modes = listOf(
        StreamMode(StreamFormat.YUYV, 3840, 2160, 60),
        StreamMode(StreamFormat.MJPEG, 640, 360, 30),
        StreamMode(StreamFormat.MJPEG, 1280, 720, 30),
        StreamMode(StreamFormat.MJPEG, 1920, 1080, 60),
    )
    val startedModes = mutableListOf<StreamMode>()
    var startCalls: Int = 0
        private set
    var stopCalls: Int = 0
        private set
    var closeCalls: Int = 0
        private set
    var commandCalls: Int = 0
        private set

    override fun supportedModes(): List<StreamMode> = modes

    override fun start(surface: Surface, mode: StreamMode): StreamMode {
        startCalls++
        startedModes += mode
        if (startCalls == failOnStart) error("simulated UVC start failure")
        return negotiatedMode ?: mode
    }

    override fun stop() {
        stopCalls++
    }

    override fun close() {
        closeCalls++
    }
}

private class FakeFrameReader(
    private val size: Size,
    private val fps: Float,
    private val sink: (PreviewFrame) -> Unit,
) : UvcFrameReader {
    override val surface: Surface = Surface(SurfaceTexture(1))
    var closeCalls: Int = 0
        private set

    init {
        emit()
    }

    fun emit() {
        val pixels = IntArray(size.width * size.height) { index ->
            (0xFF shl 24) or (index and 0xFFFFFF)
        }
        sink(PreviewFrame(size, pixels, timestampUs = 1_000L, frameRate = fps))
    }

    override fun close() {
        closeCalls++
    }
}

private fun fakeUvcDevice(): UsbDevice =
    ReflectionHelpers.callConstructor(UsbDevice::class.java).also {
        ReflectionHelpers.setField(it, "mName", "fake-uvc-device")
    }
