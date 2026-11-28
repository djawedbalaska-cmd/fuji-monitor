package com.fujimonitor.core.wifi

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.fujimonitor.core.CameraCommand
import com.fujimonitor.core.CameraProperty
import com.fujimonitor.core.ConnectionState
import com.fujimonitor.core.QualityPreset
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [30])
class WifiFujiSourceTest {

    @Test
    fun handshake_failure_emits_error_state() = runTest {
        val fake = FakeFujiNative(openResult = Result.failure(IllegalStateException("handshake rejected")))
        val source = WifiFujiSource(fake, FakeConnector(ssid = "FUJIFILM-XT30II", verified = true))
        val result = source.connect()
        assertTrue(result.isFailure)
        assertEquals(ConnectionState.Error("handshake rejected"), source.connectionState.first())
    }

    @Test
    fun streams_parsed_frames_from_wifi() = runTest {
        val source = WifiFujiSource(FakeFujiNative(), FakeConnector("FUJIFILM-XT30II", true))
        source.connect()
        val frame = source.frames.first()
        assertEquals(1280, frame.size.width)
        assertEquals(25f, frame.frameRate)
    }

    @Test
    fun wrong_ssid_fails_before_connect() = runTest {
        val fake = FakeFujiNative()
        val source = WifiFujiSource(fake, FakeConnector("SomeOtherNetwork", true))
        assertTrue(source.connect().isFailure)
        assertEquals(0, fake.openCalls)
    }

    @Test
    fun send_dispatches_on_io_worker() = runTest {
        val fake = FakeFujiNative()
        val source = WifiFujiSource(fake, FakeConnector("FUJIFILM-XT30II", true))
        source.connect()
        assertTrue(source.send(CameraCommand.Shutter).isSuccess)
        val commandThread = fake.commandThread
        assertTrue("sendCommand ran on $commandThread, expected an IO worker",
            commandThread?.contains("DefaultDispatcher-worker") == true)
        assertTrue("sendCommand must not run on the caller thread",
            commandThread != Thread.currentThread().name)
    }

    @Test
    fun sample_size_mapping() {
        assertEquals(4, WifiFujiSource.sampleSizeFor(QualityPreset.LOW))
        assertEquals(2, WifiFujiSource.sampleSizeFor(QualityPreset.MEDIUM))
        assertEquals(1, WifiFujiSource.sampleSizeFor(QualityPreset.HIGH))
    }

    @Test
    fun set_quality_low_is_local_only() = runTest {
        val fake = FakeFujiNative()
        val source = WifiFujiSource(fake, FakeConnector("FUJIFILM-XT30II", true))
        source.connect()
        assertTrue(source.setQuality(QualityPreset.LOW).isSuccess)
        assertEquals(0, fake.commandCalls)
    }

    @Test
    fun low_quality_caps_decoded_frame_size() = runTest {
        val source = WifiFujiSource(FakeFujiNative(), FakeConnector("FUJIFILM-XT30II", true))
        source.connect()
        assertTrue(source.setQuality(QualityPreset.LOW).isSuccess)
        val frame = source.frames.first()
        assertTrue("Expected width < 1280, got ${frame.size.width}", frame.size.width < 1280)
        assertTrue("Expected height < 720, got ${frame.size.height}", frame.size.height < 720)
    }

    @Test
    fun connect_seeds_properties_from_first_event_poll() = runTest {
        val fake = FakeFujiNative(eventJson = """{"ISO":"320","APERTURE":"F4"}""")
        val source = WifiFujiSource(fake, FakeConnector("FUJIFILM-XT30II", true))

        assertTrue(source.connect().isSuccess)

        assertEquals("320", source.readProperties()[CameraProperty.ISO]?.raw)
        assertEquals("F4", source.readProperties()[CameraProperty.APERTURE]?.raw)
    }

    @Test
    fun focus_step_is_rejected_without_a_pinned_opcode() = runTest {
        val fake = FakeFujiNative()
        val source = WifiFujiSource(fake, FakeConnector("FUJIFILM-XT30II", true))
        source.connect()

        assertNull("No MF-step opcode may be invented", XT30IIManifest.MF_STEP_OPCODE)
        assertFalse(source.supports(CameraCommand.FocusStep(1)))
        val result = source.send(CameraCommand.FocusStep(1))
        assertTrue(result.isFailure)
        assertTrue(
            "Expected an explicit unsupported message, got ${result.exceptionOrNull()?.message}",
            result.exceptionOrNull()?.message?.contains("no verified X-T30 II opcode") == true,
        )
        assertEquals(0, fake.commandCalls)
    }
}

private class FakeConnector(
    private val ssid: String,
    private val verified: Boolean,
) : WifiConnector(RuntimeEnvironment.getApplication()) {
    override fun currentSsid(): String? = ssid
    override fun bindToCameraNetwork(): Boolean = verified
}

private class FakeFujiNative(
    private val openResult: Result<Long> = Result.success(1L),
    private val jpeg: ByteArray = sampleJpeg(),
    private val eventJson: String? = null,
) : FujiNative {
    var openCalls: Int = 0
        private set
    var commandCalls: Int = 0
        private set
    var commandThread: String? = null
        private set

    override fun open(host: String, controlPort: Int, eventPort: Int, streamPort: Int): Long {
        openCalls++
        return openResult.getOrThrow()
    }

    override fun readFrame(handle: Long): ByteArray? = jpeg
    override fun readEvent(handle: Long): String? = eventJson
    override fun sendCommand(handle: Long, opcode: Int, payload: ByteArray): Result<Unit> {
        commandCalls++
        commandThread = Thread.currentThread().name
        return Result.success(Unit)
    }
    override fun close(handle: Long) = Unit
}

private fun sampleJpeg(): ByteArray {
    val bitmap = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888)
    val out = ByteArrayOutputStream()
    check(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out))
    bitmap.recycle()
    return ByteArray(out.size()).also { System.arraycopy(out.toByteArray(), 0, it, 0, it.size) }
}
