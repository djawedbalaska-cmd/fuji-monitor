package com.fujimonitor.core

/** Pixel dimensions of a frame. */
data class Size(val width: Int, val height: Int)

/**
 * A single decoded preview frame.
 *
 * [pixels] is row-major ARGB_8888, `size.width * size.height` entries long, packed the
 * same way as `android.graphics.Bitmap.Config.ARGB_8888`. [timestampUs] is the capture
 * time in microseconds from a monotonic clock. [frameRate] is the effective fps of the
 * source that produced the frame.
 */
data class PreviewFrame(
    val size: Size,
    val pixels: IntArray,
    val timestampUs: Long,
    val frameRate: Float,
) {
    // IntArray gives the generated equals/hashCode reference semantics, which makes two
    // otherwise identical frames unequal. Compare contents instead.
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PreviewFrame) return false
        return size == other.size &&
            timestampUs == other.timestampUs &&
            frameRate == other.frameRate &&
            pixels.contentEquals(other.pixels)
    }

    override fun hashCode(): Int {
        var result = size.hashCode()
        result = 31 * result + pixels.contentHashCode()
        result = 31 * result + timestampUs.hashCode()
        result = 31 * result + frameRate.hashCode()
        return result
    }
}
