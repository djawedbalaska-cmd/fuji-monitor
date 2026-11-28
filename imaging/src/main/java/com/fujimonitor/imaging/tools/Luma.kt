package com.fujimonitor.imaging.tools

import kotlin.math.roundToInt

/** Rec.709 luma in the 0..255 byte range, matching the scopes' clean-frame calculation. */
internal object Luma {
    fun of(pixel: Int): Int {
        val r = pixel shr 16 and 0xFF
        val g = pixel shr 8 and 0xFF
        val b = pixel and 0xFF
        return (0.2126 * r + 0.7152 * g + 0.0722 * b).roundToInt().coerceIn(0, 255)
    }
}
