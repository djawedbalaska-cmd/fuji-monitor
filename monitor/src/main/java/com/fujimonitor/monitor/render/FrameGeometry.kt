package com.fujimonitor.monitor.render

import androidx.compose.ui.geometry.Offset
import com.fujimonitor.core.Size

/**
 * Axis-aligned rectangle in viewport coordinates. [left] and [top] are the leading edges;
 * [right] and [bottom] are the geometric trailing edges, so a point lying on `right`/`bottom`
 * maps to `1f` in [FrameGeometry.mapPoint].
 */
data class Rect(val left: Float, val top: Float, val right: Float, val bottom: Float)

/**
 * Geometry shared by the GL surface, tap handling and every overlay tool.
 *
 * All values are in viewport pixels; [mapPoint] converts those pixels back to frame-normalised
 * coordinates in `0f..1f`.
 */
object FrameGeometry {

    /**
     * Returns the centred, aspect-preserving rectangle of [frame] inside [viewport].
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
        val width = minOf(frame.width * scale, viewport.width.toDouble())
        val height = minOf(frame.height * scale, viewport.height.toDouble())
        val left = (viewport.width - width) / 2.0
        val top = (viewport.height - height) / 2.0
        val right = left + width
        val bottom = top + height
        return Rect(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat())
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
