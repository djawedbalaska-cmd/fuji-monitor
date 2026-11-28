package com.fujimonitor.imaging.scope

import com.fujimonitor.core.PreviewFrame
import com.fujimonitor.core.Size
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ScopeCalculatorTest {

    @Test
    fun `histogram counts R G B and rec709 luma in expected bins`() {
        val histogram = ScopeCalculator.histogram(colorsFrame(), bins = 2)

        assertEquals(2, histogram.bins)
        assertArrayEquals(intArrayOf(2, 2), histogram.r)
        assertArrayEquals(intArrayOf(2, 2), histogram.g)
        assertArrayEquals(intArrayOf(2, 2), histogram.b)
        // Rec.709: red (~54) and blue (~18) are dark, green (~182) and white (255) are bright.
        assertArrayEquals(intArrayOf(2, 2), histogram.luma)
    }

    @Test
    fun `rec709 luma puts red and blue in the low bin and green and white in the high bin`() {
        assertArrayEquals(intArrayOf(4, 0), lumaBins(red, bins = 2))
        assertArrayEquals(intArrayOf(4, 0), lumaBins(blue, bins = 2))
        assertArrayEquals(intArrayOf(0, 4), lumaBins(green, bins = 2))
        assertArrayEquals(intArrayOf(0, 4), lumaBins(white, bins = 2))

        // White must reach the last bin even when floating-point luma sums to just under 255.
        assertEquals(4, ScopeCalculator.histogram(singleColorFrame(white), bins = 256).luma[255])
    }

    @Test
    fun `waveform counts luma per x column`() {
        val waveform = ScopeCalculator.waveform(colorsFrame(), columns = 2, bins = 2)

        assertEquals(2, waveform.columns)
        assertEquals(2, waveform.bins)
        // x=0 holds red + blue (both dark), x=1 holds green + white (both bright).
        assertArrayEquals(intArrayOf(2, 0, 0, 2), waveform.values)

        val redLeftBlueRight = ScopeCalculator.waveform(
            frameOf(red, blue, red, blue),
            columns = 2,
            bins = 2,
        )
        assertArrayEquals(intArrayOf(2, 0, 2, 0), redLeftBlueRight.values)
    }

    @Test
    fun `parade counts each channel per x column`() {
        val parade = ScopeCalculator.parade(colorsFrame(), columns = 2, bins = 2)

        assertEquals(2, parade.columns)
        assertEquals(2, parade.bins)
        assertArrayEquals(intArrayOf(1, 1, 1, 1), parade.r)
        assertArrayEquals(intArrayOf(2, 0, 0, 2), parade.g)
        assertArrayEquals(intArrayOf(1, 1, 1, 1), parade.b)

        val redLeftBlueRight = ScopeCalculator.parade(
            frameOf(red, blue, red, blue),
            columns = 2,
            bins = 2,
        )
        assertArrayEquals(intArrayOf(0, 2, 2, 0), redLeftBlueRight.r)
        assertArrayEquals(intArrayOf(2, 0, 2, 0), redLeftBlueRight.g)
        assertArrayEquals(intArrayOf(2, 0, 0, 2), redLeftBlueRight.b)
    }

    @Test
    fun `large frames sample at most a quarter of pixels with stable columns`() {
        val width = 16
        val height = 16
        val pixels = IntArray(width * height) { index ->
            if (index % width < width / 2) argb(0, 0, 0) else white
        }
        val frame = PreviewFrame(Size(width, height), pixels, 0L, 30f)

        val waveform = ScopeCalculator.waveform(frame, columns = 4, bins = 2)
        // 256 pixels -> at most 64 samples; x columns 0,4,8,12 map to scope columns 0..3.
        assertArrayEquals(intArrayOf(16, 0, 16, 0, 0, 16, 0, 16), waveform.values)
        assertEquals(64, waveform.values.sum())
        assertArrayEquals(intArrayOf(32, 32), ScopeCalculator.histogram(frame, bins = 2).luma)
    }

    @Test
    fun `subsampling never exceeds a quarter of a large frame`() {
        val frame = PreviewFrame(Size(13, 5), IntArray(65) { white }, 0L, 30f)

        val samples = ScopeCalculator.waveform(frame, columns = 1, bins = 2).values.sum()
        assertTrue("expected 1..16 samples, got $samples", samples in 1..16)
    }

    @Test
    fun `small frames sample every pixel`() {
        val frame = PreviewFrame(Size(4, 4), IntArray(16) { white }, 0L, 30f)

        assertEquals(16, ScopeCalculator.waveform(frame, columns = 1, bins = 2).values.sum())
    }

    @Test
    fun `calculations do not modify the decoded frame`() {
        val pixels = intArrayOf(red, green, blue, white)
        val frame = PreviewFrame(Size(2, 2), pixels.copyOf(), 0L, 30f)

        ScopeCalculator.waveform(frame, columns = 2, bins = 2)
        ScopeCalculator.histogram(frame, bins = 2)
        ScopeCalculator.parade(frame, columns = 2, bins = 2)

        assertArrayEquals(pixels, frame.pixels)
    }

    @Test
    fun `rejects invalid arguments and malformed frames`() {
        val frame = colorsFrame()
        assertThrows(IllegalArgumentException::class.java) { ScopeCalculator.waveform(frame, columns = 0) }
        assertThrows(IllegalArgumentException::class.java) { ScopeCalculator.waveform(frame, bins = 0) }
        assertThrows(IllegalArgumentException::class.java) { ScopeCalculator.histogram(frame, bins = -1) }
        assertThrows(IllegalArgumentException::class.java) { ScopeCalculator.parade(frame, columns = 0) }
        assertThrows(IllegalArgumentException::class.java) { ScopeCalculator.parade(frame, bins = 0) }
        assertThrows(IllegalArgumentException::class.java) {
            ScopeCalculator.histogram(PreviewFrame(Size(2, 2), intArrayOf(red), 0L, 30f))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ScopeCalculator.histogram(PreviewFrame(Size(0, 0), IntArray(0), 0L, 30f))
        }
    }

    private val red = argb(255, 0, 0)
    private val green = argb(0, 255, 0)
    private val blue = argb(0, 0, 255)
    private val white = argb(255, 255, 255)

    private fun argb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    private fun frameOf(vararg colors: Int): PreviewFrame =
        PreviewFrame(Size(2, colors.size / 2), colors, 0L, 30f)

    private fun colorsFrame(): PreviewFrame = frameOf(red, green, blue, white)

    private fun singleColorFrame(color: Int): PreviewFrame =
        frameOf(color, color, color, color)

    private fun lumaBins(color: Int, bins: Int): IntArray =
        ScopeCalculator.histogram(singleColorFrame(color), bins = bins).luma
}
