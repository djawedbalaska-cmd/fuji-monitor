package com.fujimonitor.monitor.overlay

import androidx.compose.ui.geometry.Offset
import com.fujimonitor.monitor.render.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GuideLayerTest {

    private val frame = Rect(50f, 100f, 950f, 700f)

    @Test
    fun thirds_guides_are_inside_frame_rect() {
        val lines = GuideLayer.lines(GuideStyle.THIRDS, Rect(0f, 100f, 900f, 700f))
        assertEquals(4, lines.size)
        assertEquals(Offset(300f, 100f), lines[0].start)
        assertEquals(Offset(300f, 700f), lines[0].end)
    }

    @Test
    fun grid_and_crosshair_guides_use_frame_divisions() {
        val grid = GuideLayer.lines(GuideStyle.GRID_4X4, frame)
        assertEquals(6, grid.size)
        assertEquals(Offset(275f, 100f), grid[0].start)
        assertEquals(Offset(275f, 700f), grid[0].end)
        assertEquals(Offset(500f, 100f), grid[1].start)
        assertEquals(Offset(725f, 100f), grid[2].start)

        val crosshair = GuideLayer.lines(GuideStyle.CROSSHAIR, frame)
        assertEquals(2, crosshair.size)
        assertEquals(Offset(500f, 100f), crosshair[0].start)
        assertEquals(Offset(500f, 700f), crosshair[0].end)
        assertEquals(Offset(50f, 400f), crosshair[1].start)
        assertEquals(Offset(950f, 400f), crosshair[1].end)
    }

    @Test
    fun diagonals_span_the_frame_corners() {
        val lines = GuideLayer.lines(GuideStyle.DIAGONALS, frame)
        assertEquals(2, lines.size)
        assertEquals(Offset(50f, 100f), lines[0].start)
        assertEquals(Offset(950f, 700f), lines[0].end)
        assertEquals(Offset(950f, 100f), lines[1].start)
        assertEquals(Offset(50f, 700f), lines[1].end)
    }

    @Test
    fun all_guide_styles_stay_inside_the_displayed_frame_rect() {
        GuideStyle.entries.forEach { style ->
            val lines = GuideLayer.lines(style, frame)
            assertTrue("$style produced no lines", lines.isNotEmpty())
            lines.forEach { line ->
                assertInside(line.start, frame, style)
                assertInside(line.end, frame, style)
            }
        }
    }

    @Test
    fun aspect_guides_are_centered_and_preserve_the_requested_aspect() {
        val aspects = mapOf(
            GuideStyle.ASPECT_16_9 to 16f / 9f,
            GuideStyle.ASPECT_3_2 to 3f / 2f,
            GuideStyle.ASPECT_4_3 to 4f / 3f,
            GuideStyle.ASPECT_1_1 to 1f,
            GuideStyle.ASPECT_2_39_1 to 2.39f,
        )
        aspects.forEach { (style, aspect) ->
            val lines = GuideLayer.lines(style, frame)
            assertEquals("$style must draw a closed rectangle", 4, lines.size)
            val xs = lines.flatMap { listOf(it.start.x, it.end.x) }.distinct().sorted()
            val ys = lines.flatMap { listOf(it.start.y, it.end.y) }.distinct().sorted()
            assertEquals("$style x edges", 2, xs.size)
            assertEquals("$style y edges", 2, ys.size)

            val width = xs[1] - xs[0]
            val height = ys[1] - ys[0]
            assertEquals("$style aspect", aspect, width / height, 0.001f)
            assertEquals("$style horizontal centering", frame.left + (900f - width) / 2f, xs[0], 0.001f)
            assertEquals("$style vertical centering", frame.top + (600f - height) / 2f, ys[0], 0.001f)
        }
    }

    @Test
    fun safe_area_is_inset_from_every_frame_edge() {
        val lines = GuideLayer.lines(GuideStyle.SAFE_AREA, frame)
        assertEquals(4, lines.size)
        val xs = lines.flatMap { listOf(it.start.x, it.end.x) }.distinct().sorted()
        val ys = lines.flatMap { listOf(it.start.y, it.end.y) }.distinct().sorted()
        assertEquals(2, xs.size)
        assertEquals(2, ys.size)
        assertTrue(xs[0] > frame.left && xs[1] < frame.right)
        assertTrue(ys[0] > frame.top && ys[1] < frame.bottom)
    }

    private fun assertInside(point: Offset, rect: Rect, style: GuideStyle) {
        assertTrue(
            "$style x=${point.x} outside ${rect.left}..${rect.right}",
            point.x >= rect.left && point.x <= rect.right,
        )
        assertTrue(
            "$style y=${point.y} outside ${rect.top}..${rect.bottom}",
            point.y >= rect.top && point.y <= rect.bottom,
        )
    }
}
