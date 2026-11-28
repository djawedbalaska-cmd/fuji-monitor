package com.fujimonitor.imaging.tools

/** Draws alternating yellow/black stripes over pixels at or above a luma [threshold]. */
object Zebra {
    fun apply(argb: IntArray, threshold: Int = 242): IntArray {
        require(threshold in 0..255) { "threshold must be in the 0..255 range" }
        val output = IntArray(argb.size)
        var index = 0
        while (index < argb.size) {
            val pixel = argb[index]
            output[index] = if (Luma.of(pixel) >= threshold) {
                (pixel and ALPHA_MASK) or if ((index and 1) == 0) YELLOW else BLACK
            } else {
                pixel
            }
            index++
        }
        return output
    }

    private const val ALPHA_MASK = -0x1000000
    private const val BLACK = 0x000000
    private const val YELLOW = 0xFFFF00
}
