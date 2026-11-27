package com.fujimonitor.imaging.frame

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.fujimonitor.core.PreviewFrame
import com.fujimonitor.core.Size

/**
 * Decodes the JPEG payload of a Fuji Wi-Fi preview frame into a [PreviewFrame].
 *
 * The bitmap is decoded as `ARGB_8888` and its pixels are copied into a row-major [IntArray]
 * before the bitmap is recycled, so the resulting frame owns no native memory.
 */
object JpegDecoder {

    /**
     * Decodes [jpeg] into a [PreviewFrame] stamped with [timestampUs] and [frameRate].
     *
     * Returns [Result.failure] when [jpeg] is empty or is not a decodable JPEG.
     */
    fun decode(jpeg: ByteArray, timestampUs: Long, frameRate: Float): Result<PreviewFrame> =
        runCatching {
            require(jpeg.isNotEmpty()) { "JPEG payload is empty" }

            val options = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inScaled = false
            }
            val decoded = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, options)
                ?: error("JPEG payload of ${jpeg.size} bytes could not be decoded")

            // Some decoders ignore inPreferredConfig; normalise so pixels are always ARGB_8888.
            val bitmap = if (decoded.config == Bitmap.Config.ARGB_8888) {
                decoded
            } else {
                decoded.copy(Bitmap.Config.ARGB_8888, false) ?: decoded
            }

            try {
                val width = bitmap.width
                val height = bitmap.height
                require(width > 0 && height > 0) { "Decoded frame has empty bounds: ${width}x$height" }

                val pixels = IntArray(width * height)
                bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
                PreviewFrame(Size(width, height), pixels, timestampUs, frameRate)
            } finally {
                if (bitmap !== decoded) bitmap.recycle()
                decoded.recycle()
            }
        }
}
