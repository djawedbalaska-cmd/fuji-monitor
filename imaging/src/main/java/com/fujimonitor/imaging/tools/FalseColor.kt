package com.fujimonitor.imaging.tools

/**
 * Exposure false color: a discrete Rec.709 luma ramp from black through blue, cyan, green and
 * yellow to red. Applied to the display pixels only, so it replaces any LUT rather than
 * stacking with it.
 */
object FalseColor {
    fun apply(argb: IntArray): IntArray {
        val output = IntArray(argb.size)
        var index = 0
        while (index < argb.size) {
            val pixel = argb[index]
            val luma = Luma.of(pixel)
            val color = when {
                luma < 26 -> BLACK
                luma < 51 -> BLUE
                luma < 102 -> CYAN
                luma < 153 -> GREEN
                luma < 204 -> YELLOW
                else -> RED
            }
            output[index] = (pixel and ALPHA_MASK) or color
            index++
        }
        return output
    }

    private const val ALPHA_MASK = -0x1000000
    private const val BLACK = 0x000000
    private const val BLUE = 0x0000FF
    private const val CYAN = 0x00FFFF
    private const val GREEN = 0x00FF00
    private const val YELLOW = 0xFFFF00
    private const val RED = 0xFF0000
}
