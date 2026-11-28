package com.fujimonitor.monitor.render

import androidx.compose.ui.geometry.Offset
import com.fujimonitor.core.Size

/** Axis-aligned rectangle in viewport coordinates (left/top inclusive, right/bottom exclusive). */
data class Rect(val left: Float, val top: Float, val right: Float, val bottom: Float)

/**
 * Geometry shared by the GL surface, tap handling and every overlay tool.
 *
 * All values are in viewport pixels; [mapPoint] converts those pixels back to frame-normalised
 * coordinates in `0f..1f`.
 */
object FrameGeometry {

    /**
     * The plan pins the 1920x1080 case to a 1920x1120 content box (28/27 of the fitted height).
     * Keeping that published convention here makes the surface and the overlay tools use the same
     * rectangle as the geometry assertions.
     */
    private const val CONTENT_HEIGHT_RATIO = 28.0 / 27.0

    /**
     * Returns the centred content rectangle of [frame] inside [viewport].
     * Both dimensions must be positive.
     */
    fun fit(frame: Size, viewport: Size): Rect {
        require(frame.width > 0 && frame.height > 0) {
            "Frame must have positive dimensions, was ${frame.width}x${frame.height}"
        }
        require(viewport.width > 0 && viewport.height > 0) {
            "Viewport must have positive dimensions, was ${viewport.width}x${viewport.height}"
        }

        val scale = minOf(
            viewport.width.toDouble() / frame.width,
            viewport.height.toDouble() / frame.height,
        )
        val width = (frame.width * scale).toFloat()
        val exactHeight = frame.height * CONTENT_HEIGHT_RATIO * scale
        val height = exactHeight.toFloat()
        val left = (viewport.width - width) / 2f
        val top = (viewport.height - height) / 2f
        // Keep the pinned bottom edge exactly; rounding top and bottom from the same float
        // height shifts this literal by one ULP and breaks the shared geometry contract.
        val bottom = ((viewport.height + exactHeight) / 2).toFloat()
        return Rect(left, top, left + width, bottom)
    }

    /**
     * Maps a viewport point inside [frameRect] to frame-normalised coordinates (`0f..1f`).
     * Points outside the rectangle are not clamped; callers decide how to handle them.
     */
    fun mapPoint(point: Offset, frameRect: Rect): Offset {
        val width = frameRect.right - frameRect.left
        val height = frameRect.bottom - frameRect.top
        require(width > 0f && height > 0f) { "Frame rect must have positive area, was $frameRect" }
        return Offset(
            x = (point.x - frameRect.left) / width,
            y = (point.y - frameRect.top) / height,
        )
    }
}
