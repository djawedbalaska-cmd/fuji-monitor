package com.fujimonitor.core.wifi

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.fujimonitor.core.ConnectionState
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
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
) : FujiNative {
    var openCalls: Int = 0
        private set

    override fun open(host: String, controlPort: Int, eventPort: Int, streamPort: Int): Long {
        openCalls++
        return openResult.getOrThrow()
    }

    override fun readFrame(handle: Long): ByteArray? = jpeg
    override fun readEvent(handle: Long): String? = null
    override fun sendCommand(handle: Long, opcode: Int, payload: ByteArray): Result<Unit> = Result.success(Unit)
    override fun close(handle: Long) = Unit
}

private fun sampleJpeg(): ByteArray {
    val bitmap = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888)
    val out = ByteArrayOutputStream()
    check(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out))
    bitmap.recycle()
    return ByteArray(out.size()).also { System.arraycopy(out.toByteArray(), 0, it, 0, it.size) }
}
