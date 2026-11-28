package com.fujimonitor.monitor.overlay

import androidx.compose.ui.geometry.Offset
import com.fujimonitor.monitor.render.Rect

/** Framing and grid guide styles drawn on the shared guide layer. */
enum class GuideStyle {
    THIRDS,
    GRID_4X4,
    CROSSHAIR,
    DIAGONALS,
    SAFE_AREA,
    ASPECT_16_9,
    ASPECT_3_2,
    ASPECT_4_3,
    ASPECT_1_1,
    ASPECT_2_39_1,
}

/** A line segment in viewport pixel coordinates. */
data class Line(val start: Offset, val end: Offset)

/**
 * Pure geometry for guide overlays. Every line is derived from the displayed frame rect only, and
 * every endpoint stays within that rect — no guide extends into the letterbox/pillarbox area.
 */
object GuideLayer {

    private const val SAFE_AREA_MARGIN = 0.1f

    fun lines(style: GuideStyle, frameRect: Rect): List<Line> {
        val width = frameRect.right - frameRect.left
        val height = frameRect.bottom - frameRect.top
        require(width > 0f && height > 0f) { "Frame rect must have positive area, was $frameRect" }

        return when (style) {
            GuideStyle.THIRDS -> divisions(frameRect, columns = 3, rows = 3)
            GuideStyle.GRID_4X4 -> divisions(frameRect, columns = 4, rows = 4)
            GuideStyle.CROSSHAIR -> divisions(frameRect, columns = 2, rows = 2)
            GuideStyle.DIAGONALS -> diagonalLines(frameRect)
            GuideStyle.SAFE_AREA -> rectangle(
                Rect(
                    left = frameRect.left + width * SAFE_AREA_MARGIN,
                    top = frameRect.top + height * SAFE_AREA_MARGIN,
                    right = frameRect.right - width * SAFE_AREA_MARGIN,
                    bottom = frameRect.bottom - height * SAFE_AREA_MARGIN,
                ),
            )
            GuideStyle.ASPECT_16_9 -> aspectGuide(frameRect, 16.0 / 9.0)
            GuideStyle.ASPECT_3_2 -> aspectGuide(frameRect, 3.0 / 2.0)
            GuideStyle.ASPECT_4_3 -> aspectGuide(frameRect, 4.0 / 3.0)
            GuideStyle.ASPECT_1_1 -> aspectGuide(frameRect, 1.0)
            GuideStyle.ASPECT_2_39_1 -> aspectGuide(frameRect, 2.39)
        }
    }

    /** Vertical divisions first, then horizontal — the brief's `lines[0]` is the first third. */
    private fun divisions(frameRect: Rect, columns: Int, rows: Int): List<Line> {
        val width = frameRect.right - frameRect.left
        val height = frameRect.bottom - frameRect.top
        val lines = mutableListOf<Line>()
        for (column in 1 until columns) {
            val x = frameRect.left + width * column / columns
            lines += Line(Offset(x, frameRect.top), Offset(x, frameRect.bottom))
        }
        for (row in 1 until rows) {
            val y = frameRect.top + height * row / rows
            lines += Line(Offset(frameRect.left, y), Offset(frameRect.right, y))
        }
        return lines
    }

    private fun diagonalLines(frameRect: Rect): List<Line> = listOf(
        Line(Offset(frameRect.left, frameRect.top), Offset(frameRect.right, frameRect.bottom)),
        Line(Offset(frameRect.right, frameRect.top), Offset(frameRect.left, frameRect.bottom)),
    )

    /**
     * Largest centred rectangle with the requested aspect that fits inside the displayed frame.
     * Doubles are used for the fit and the result is clamped to the frame to avoid float drift
     * pushing an edge outside the frame rect.
     */
    private fun aspectGuide(frameRect: Rect, aspect: Double): List<Line> {
        val width = (frameRect.right - frameRect.left).toDouble()
        val height = (frameRect.bottom - frameRect.top).toDouble()
        val guideWidth = minOf(width, height * aspect)
        val guideHeight = minOf(height, width / aspect)
        val left = frameRect.left + ((width - guideWidth) / 2.0).toFloat()
        val top = frameRect.top + ((height - guideHeight) / 2.0).toFloat()
        return rectangle(
            Rect(
                left = left,
                top = top,
                right = (left + guideWidth.toFloat()).coerceAtMost(frameRect.right),
                bottom = (top + guideHeight.toFloat()).coerceAtMost(frameRect.bottom),
            ),
        )
    }

    private fun rectangle(rect: Rect): List<Line> = listOf(
        Line(Offset(rect.left, rect.top), Offset(rect.right, rect.top)),
        Line(Offset(rect.right, rect.top), Offset(rect.right, rect.bottom)),
        Line(Offset(rect.right, rect.bottom), Offset(rect.left, rect.bottom)),
        Line(Offset(rect.left, rect.bottom), Offset(rect.left, rect.top)),
    )
}
