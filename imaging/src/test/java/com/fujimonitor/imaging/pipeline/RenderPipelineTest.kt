package com.fujimonitor.imaging.pipeline

import com.fujimonitor.core.PreviewFrame
import com.fujimonitor.core.Size
import com.fujimonitor.imaging.lut.CubeLut
import com.fujimonitor.imaging.lut.CubeLutParser
import com.fujimonitor.imaging.scope.ScopeCalculator
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class RenderPipelineTest {

    @Test
    fun scopes_use_clean_frame_with_lut_and_false_color() {
        val clean = PreviewFrame(Size(2, 1), intArrayOf(WHITE, WHITE), 0L, 25f)
        val cleanHistogram = ScopeCalculator.histogram(clean, bins = 2)

        val processed = RenderPipeline.process(
            clean,
            RenderOptions(lut = identityLut(), falseColor = true, zebra = true, peaking = true),
        )

        assertSame(clean, processed.scopeSource)
        assertArrayEquals(cleanHistogram.luma, ScopeCalculator.histogram(processed.scopeSource, bins = 2).luma)
        assertFalse(processed.pixels.contentEquals(clean.pixels))
    }

    @Test
    fun false_color_replaces_instead_of_stacking_with_lut() {
        val blackLut = CubeLut(2, FloatArray(8 * 3))
        val clean = PreviewFrame(Size(2, 1), intArrayOf(WHITE, WHITE), 0L, 25f)

        val processed = RenderPipeline.process(
            clean,
            RenderOptions(lut = blackLut, falseColor = true, zebra = false, peaking = false),
        )

        // False color of overexposed pixels is red, not the LUT's black.
        assertArrayEquals(intArrayOf(RED, RED), processed.pixels)
        assertArrayEquals(intArrayOf(WHITE, WHITE), clean.pixels)
    }

    @Test
    fun lut_runs_before_zebra() {
        val data = identityData()
        val whiteCorner = ((1 * 2 + 1) * 2 + 1) * 3
        data[whiteCorner] = 0f
        data[whiteCorner + 1] = 0f
        data[whiteCorner + 2] = 0f
        val clean = PreviewFrame(Size(2, 1), intArrayOf(WHITE, WHITE), 0L, 25f)

        val processed = RenderPipeline.process(
            clean,
            RenderOptions(lut = CubeLut(2, data), falseColor = false, zebra = true, peaking = false),
        )

        // The LUT removes the highlight before zebra can stripe it.
        assertArrayEquals(intArrayOf(BLACK, BLACK), processed.pixels)
    }

    @Test
    fun lut_runs_before_focus_peaking() {
        val data = identityData()
        data[0] = 0.5f
        data[1] = 0.5f
        data[2] = 0.5f
        val whiteCorner = ((1 * 2 + 1) * 2 + 1) * 3
        data[whiteCorner] = 0.5f
        data[whiteCorner + 1] = 0.5f
        data[whiteCorner + 2] = 0.5f
        val clean = PreviewFrame(Size(2, 1), intArrayOf(BLACK, WHITE), 0L, 25f)

        val processed = RenderPipeline.process(
            clean,
            RenderOptions(lut = CubeLut(2, data), falseColor = false, zebra = false, peaking = true),
        )

        // The LUT flattens black and white to the same gray, so no edge is left to mark.
        val gray = argb(128, 128, 128)
        assertArrayEquals(intArrayOf(gray, gray), processed.pixels)
    }

    @Test
    fun without_tools_returns_a_copy_and_leaves_the_clean_frame_untouched() {
        val pixels = intArrayOf(BLACK, WHITE)
        val clean = PreviewFrame(Size(2, 1), pixels, 0L, 25f)

        val processed = RenderPipeline.process(
            clean,
            RenderOptions(lut = null, falseColor = false, zebra = false, peaking = false),
        )

        assertArrayEquals(pixels, processed.pixels)
        assertFalse(processed.pixels === pixels)
        assertSame(clean, processed.scopeSource)
        assertArrayEquals(intArrayOf(BLACK, WHITE), clean.pixels)
        assertEquals(clean.timestampUs, processed.scopeSource.timestampUs)
        assertTrue(processed.scopeSource === clean)
    }

    private fun identityLut(): CubeLut = CubeLutParser.parse(IDENTITY).getOrThrow()

    private fun identityData(): FloatArray {
        val data = FloatArray(8 * 3)
        for (b in 0..1) {
            for (g in 0..1) {
                for (r in 0..1) {
                    val offset = ((b * 2 + g) * 2 + r) * 3
                    data[offset] = r.toFloat()
                    data[offset + 1] = g.toFloat()
                    data[offset + 2] = b.toFloat()
                }
            }
        }
        return data
    }

    private fun argb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    private companion object {
        const val BLACK = -0x1000000
        const val WHITE = -1
        const val RED = -0x10000
        const val IDENTITY =
            "LUT_3D_SIZE 2\n0 0 0\n1 0 0\n0 1 0\n1 1 0\n0 0 1\n1 0 1\n0 1 1\n1 1 1\n"
    }
}
