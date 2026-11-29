package com.fujimonitor.imaging.scope

import com.fujimonitor.core.PreviewFrame
import com.fujimonitor.core.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VectorscopeTest {

    @Test
    fun vectorscope_counts_red_green_blue_clusters() {
        val pixels = IntArray(16) { argb(128, 128, 128) }
        pixels[0] = argb(255, 0, 0)
        pixels[1] = argb(0, 255, 0)
        pixels[2] = argb(0, 0, 255)
        val frame = PreviewFrame(Size(4, 4), pixels, 0L, 25f)

        val data = ScopeCalculator.vectorscope(frame)

        assertEquals(64, data.size)
        assertEquals(64 * 64, data.bins.size)
        assertTrue("red cluster missing", data.hasCluster(xFrom = 0, xUntil = 32, yFrom = 0, yUntil = 16))
        assertTrue("green cluster missing", data.hasCluster(xFrom = 0, xUntil = 32, yFrom = 48, yUntil = 64))
        assertTrue("blue cluster missing", data.hasCluster(xFrom = 48, xUntil = 64, yFrom = 32, yUntil = 64))
        assertTrue("grey should land near centre", data.hasCluster(xFrom = 30, xUntil = 34, yFrom = 30, yUntil = 34))
    }

    @Test
    fun vectorscope_accepts_empty_frame() {
        val frame = PreviewFrame(Size(4, 4), IntArray(16), 0L, 25f)

        val data = ScopeCalculator.vectorscope(frame)

        assertTrue(data.bins.all { it == 0 })
    }

    private fun VectorscopeData.hasCluster(
        xFrom: Int,
        xUntil: Int,
        yFrom: Int,
        yUntil: Int,
    ): Boolean = (yFrom until yUntil).any { y ->
        (xFrom until xUntil).any { x -> bins[y * size + x] > 0 }
    }

    private fun argb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or (r shl 16) or (g shl 8) or b
}
