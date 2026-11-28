package com.fujimonitor.imaging.tools

import com.fujimonitor.core.Size
import kotlin.math.abs

/** Marks Sobel edges in green, using the frame [Size] so neighbour lookups stay within rows. */
object FocusPeaking {
    fun apply(argb: IntArray, size: Size, threshold: Int = 40): IntArray {
        require(size.width > 0 && size.height > 0) { "frame dimensions must be positive" }
        require(argb.size == size.width * size.height) { "pixel count must match frame size" }
        require(threshold >= 0) { "threshold must not be negative" }

        val width = size.width
        val height = size.height
        val count = width * height
        val luma = IntArray(count)
        var index = 0
        while (index < count) {
            luma[index] = Luma.of(argb[index])
            index++
        }

        val output = IntArray(count)
        var y = 0
        while (y < height) {
            val up = if (y == 0) 0 else y - 1
            val down = if (y == height - 1) height - 1 else y + 1
            val upRow = up * width
            val centerRow = y * width
            val downRow = down * width
            var x = 0
            while (x < width) {
                val left = if (x == 0) 0 else x - 1
                val right = if (x == width - 1) width - 1 else x + 1

                val gx = -luma[upRow + left] - 2 * luma[centerRow + left] - luma[downRow + left] +
                    luma[upRow + right] + 2 * luma[centerRow + right] + luma[downRow + right]
                val gy = -luma[upRow + left] - 2 * luma[upRow + x] - luma[upRow + right] +
                    luma[downRow + left] + 2 * luma[downRow + x] + luma[downRow + right]

                val pixelIndex = centerRow + x
                output[pixelIndex] = if ((abs(gx) + abs(gy)) / 4 >= threshold) {
                    (argb[pixelIndex] and ALPHA_MASK) or EDGE_COLOR
                } else {
                    argb[pixelIndex]
                }
                x++
            }
            y++
        }
        return output
    }

    private const val ALPHA_MASK = -0x1000000
    private const val EDGE_COLOR = 0x00FF00
}
