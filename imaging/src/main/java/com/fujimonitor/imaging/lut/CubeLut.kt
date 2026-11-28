package com.fujimonitor.imaging.lut

import kotlin.math.roundToInt

/**
 * A standard 3D `.cube` lookup table. [data] holds `size³` RGB triplets in red-fastest order:
 * the red axis varies first, then green, then blue.
 *
 * Optional domain bounds describe the input range the table covers. Values outside the domain
 * are clamped to its nearest edge before interpolation.
 */
data class CubeLut(
    val size: Int,
    val data: FloatArray,
    val domainMin: FloatArray = DEFAULT_DOMAIN_MIN.copyOf(),
    val domainMax: FloatArray = DEFAULT_DOMAIN_MAX.copyOf(),
) {
    init {
        require(size in 1..MAX_SIZE) { "LUT size must be between 1 and $MAX_SIZE" }
        require(data.size == size * size * size * CHANNELS) { "LUT data must contain size³ RGB triplets" }
        require(domainMin.size == CHANNELS && domainMax.size == CHANNELS) { "domain must have 3 channels" }
        for (channel in 0 until CHANNELS) {
            require(domainMin[channel] < domainMax[channel]) { "domain max must exceed domain min" }
        }
    }

    /**
     * Applies trilinear interpolation to every ARGB pixel, returning a new array. Alpha is
     * copied unchanged; RGB results are clamped to the 0..255 byte range. No per-pixel objects
     * are allocated.
     */
    fun apply(argb: IntArray): IntArray {
        val output = IntArray(argb.size)
        val last = size - 1
        val minR = domainMin[0]
        val minG = domainMin[1]
        val minB = domainMin[2]
        val spanR = domainMax[0] - minR
        val spanG = domainMax[1] - minG
        val spanB = domainMax[2] - minB

        var pixelIndex = 0
        while (pixelIndex < argb.size) {
            val pixel = argb[pixelIndex]
            val redPos = normalize((pixel shr 16 and 0xFF) / 255f, minR, spanR) * last
            val greenPos = normalize((pixel shr 8 and 0xFF) / 255f, minG, spanG) * last
            val bluePos = normalize((pixel and 0xFF) / 255f, minB, spanB) * last

            val r0 = redPos.toInt().coerceIn(0, last)
            val g0 = greenPos.toInt().coerceIn(0, last)
            val b0 = bluePos.toInt().coerceIn(0, last)
            val r1 = minOf(r0 + 1, last)
            val g1 = minOf(g0 + 1, last)
            val b1 = minOf(b0 + 1, last)
            val fr = redPos - r0
            val fg = greenPos - g0
            val fb = bluePos - b0

            val o000 = offset(r0, g0, b0)
            val o100 = offset(r1, g0, b0)
            val o010 = offset(r0, g1, b0)
            val o110 = offset(r1, g1, b0)
            val o001 = offset(r0, g0, b1)
            val o101 = offset(r1, g0, b1)
            val o011 = offset(r0, g1, b1)
            val o111 = offset(r1, g1, b1)

            val r = toByte(trilinear(o000, o100, o010, o110, o001, o101, o011, o111, fr, fg, fb, 0))
            val g = toByte(trilinear(o000, o100, o010, o110, o001, o101, o011, o111, fr, fg, fb, 1))
            val b = toByte(trilinear(o000, o100, o010, o110, o001, o101, o011, o111, fr, fg, fb, 2))

            output[pixelIndex] = (pixel and ALPHA_MASK) or (r shl 16) or (g shl 8) or b
            pixelIndex++
        }
        return output
    }

    private fun normalize(value: Float, min: Float, span: Float): Float =
        ((value - min) / span).coerceIn(0f, 1f)

    /** Interpolates the eight neighbouring table entries for one output channel. */
    private fun trilinear(
        o000: Int,
        o100: Int,
        o010: Int,
        o110: Int,
        o001: Int,
        o101: Int,
        o011: Int,
        o111: Int,
        fr: Float,
        fg: Float,
        fb: Float,
        channel: Int,
    ): Float {
        val c000 = data[o000 + channel]
        val c100 = data[o100 + channel]
        val c010 = data[o010 + channel]
        val c110 = data[o110 + channel]
        val c001 = data[o001 + channel]
        val c101 = data[o101 + channel]
        val c011 = data[o011 + channel]
        val c111 = data[o111 + channel]

        val c00 = c000 + (c100 - c000) * fr
        val c10 = c010 + (c110 - c010) * fr
        val c01 = c001 + (c101 - c001) * fr
        val c11 = c011 + (c111 - c011) * fr
        val c0 = c00 + (c10 - c00) * fg
        val c1 = c01 + (c11 - c01) * fg
        return c0 + (c1 - c0) * fb
    }

    private fun offset(r: Int, g: Int, b: Int): Int = ((b * size + g) * size + r) * CHANNELS

    private fun toByte(value: Float): Int = (value * 255f).roundToInt().coerceIn(0, 255)

    private companion object {
        const val CHANNELS = 3
        const val MAX_SIZE = 256
        const val ALPHA_MASK = -0x1000000
        val DEFAULT_DOMAIN_MIN = floatArrayOf(0f, 0f, 0f)
        val DEFAULT_DOMAIN_MAX = floatArrayOf(1f, 1f, 1f)
    }
}
