package com.fujimonitor.imaging.frame

import android.graphics.Bitmap
import android.graphics.Color
import com.fujimonitor.core.Size
import java.io.ByteArrayOutputStream
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class JpegDecoderTest {

    @Test
    fun decodes_1x1_jpeg_to_argb() {
        val jpeg = Base64.getDecoder().decode("/9j/4AAQSkZJRgABAQEAYABgAAD/2wBDAP//////////////////////////////////////////////////////////////////////////////////////2wBDAf//////////////////////////////////////////////////////////////////////////////////////wAARCAABAAEDASIAAhEBAxEB/8QAFQABAQAAAAAAAAAAAAAAAAAAAAX/xAAUEAEAAAAAAAAAAAAAAAAAAAAA/8QAFQEBAQAAAAAAAAAAAAAAAAAAAAX/xAAUEQEAAAAAAAAAAAAAAAAAAAAA/9oADAMBAAIRAxEAPwCdABmX/9k=")
        val frame = JpegDecoder.decode(jpeg, 42L, 25f).getOrThrow()
        assertEquals(Size(1, 1), frame.size)
        assertEquals(42L, frame.timestampUs)
    }

    @Test
    fun keeps_frame_rate_and_copies_one_pixel_per_pixel() {
        val frame = JpegDecoder.decode(onePixelJpeg(), 7L, 30f).getOrThrow()
        assertEquals(30f, frame.frameRate)
        assertEquals(1, frame.pixels.size)
        assertTrue("alpha channel must be opaque", Color.alpha(frame.pixels[0]) == 255)
    }

    @Test
    fun decodes_multi_pixel_jpeg_with_one_pixel_per_pixel() {
        val frame = JpegDecoder.decode(solidJpeg(4, 3, Color.RED), 0L, 60f).getOrThrow()
        assertEquals(Size(4, 3), frame.size)
        assertEquals(12, frame.pixels.size)
        // JPEG is lossy, so assert the dominant channel rather than an exact colour.
        assertTrue(
            frame.pixels.all { pixel ->
                Color.alpha(pixel) == 255 &&
                    Color.red(pixel) > 200 &&
                    Color.green(pixel) < 80 &&
                    Color.blue(pixel) < 80
            },
        )
    }

    @Test
    fun fails_on_empty_payload() {
        assertTrue(JpegDecoder.decode(ByteArray(0), 0L, 30f).isFailure)
    }

    @Test
    fun success_result_is_not_failure() {
        assertFalse(JpegDecoder.decode(onePixelJpeg(), 0L, 30f).isFailure)
    }

    private fun onePixelJpeg(): ByteArray = solidJpeg(1, 1, Color.BLACK)

    private fun solidJpeg(width: Int, height: Int, color: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(color)
        return ByteArrayOutputStream().use { out ->
            assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 100, out))
            out.toByteArray()
        }
    }
}
