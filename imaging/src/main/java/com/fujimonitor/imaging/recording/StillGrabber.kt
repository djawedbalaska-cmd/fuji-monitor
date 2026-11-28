package com.fujimonitor.imaging.recording

import android.graphics.Bitmap
import com.fujimonitor.core.PreviewFrame
import java.io.File

/** Saves a clean preview frame as a JPEG still. */
object StillGrabber {

    private const val JPEG_QUALITY = 95

    /** Returns [output] on success, or a failure for invalid pixels or a failed write. */
    fun save(frame: PreviewFrame, output: File): Result<File> = runCatching {
        val width = frame.size.width
        val height = frame.size.height
        require(width > 0 && height > 0) { "Frame has empty bounds: ${width}x$height" }
        require(frame.pixels.size == width * height) {
            "Expected ${width * height} ARGB pixels, got ${frame.pixels.size}"
        }

        val bitmap = Bitmap.createBitmap(frame.pixels, width, height, Bitmap.Config.ARGB_8888)
        try {
            output.parentFile?.mkdirs()
            output.outputStream().use { stream ->
                check(bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, stream)) {
                    "Bitmap compression failed"
                }
            }
            output
        } finally {
            bitmap.recycle()
        }
    }
}
