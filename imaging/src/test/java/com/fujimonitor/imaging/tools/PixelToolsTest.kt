package com.fujimonitor.imaging.tools

import com.fujimonitor.core.Size
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PixelToolsTest {

    @Test
    fun false_color_maps_shadow_midtone_and_highlight() {
        val result = FalseColor.apply(intArrayOf(BLACK, argb(128, 128, 128), WHITE))

        assertArrayEquals(intArrayOf(BLACK, GREEN, RED), result)
    }

    @Test
    fun zebra_stripes_only_pixels_at_or_above_the_threshold() {
        val pixels = intArrayOf(WHITE, argb(100, 100, 100))

        assertArrayEquals(intArrayOf(YELLOW, pixels[1]), Zebra.apply(pixels))

        assertArrayEquals(intArrayOf(YELLOW, BLACK), Zebra.apply(pixels, threshold = 100))
    }

    @Test
    fun focus_peaking_uses_frame_size_to_find_horizontal_edges() {
        val splitRows = intArrayOf(BLACK, BLACK, WHITE, WHITE)

        assertArrayEquals(intArrayOf(GREEN, GREEN, GREEN, GREEN), FocusPeaking.apply(splitRows, Size(2, 2)))

        val uniform = intArrayOf(WHITE, WHITE, WHITE, WHITE)
        assertArrayEquals(uniform, FocusPeaking.apply(uniform, Size(2, 2)))
    }

    @Test
    fun focus_peaking_rejects_pixel_count_that_does_not_match_size() {
        assertThrows(IllegalArgumentException::class.java) {
            FocusPeaking.apply(intArrayOf(BLACK), Size(2, 2))
        }
    }

    private fun argb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    private companion object {
        const val BLACK = -0x1000000
        const val WHITE = -1
        const val RED = -0x10000
        val GREEN = 0xFF00FF00.toInt()
        const val YELLOW = -0x100
    }
}
