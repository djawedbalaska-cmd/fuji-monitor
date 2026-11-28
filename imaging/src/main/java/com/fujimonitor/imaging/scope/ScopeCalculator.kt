package com.fujimonitor.imaging.scope

import com.fujimonitor.core.PreviewFrame
import kotlin.math.roundToInt

/**
 * Calculates exposure scopes directly from clean decoded [PreviewFrame] pixels.
 *
 * All counters are allocated once per call and accumulated in place; no objects are created
 * per pixel. Large frames use evenly spaced samples (at most a quarter of all pixels) so the
 * work stays bounded at preview rates, while small frames (fewer than [MIN_SUBSAMPLED_PIXELS]
 * pixels) are read in full.
 * Column mapping is derived from each sample's x coordinate, so a given x region always
 * contributes to the same waveform/parade column.
 */
object ScopeCalculator {
    private const val MIN_SUBSAMPLED_PIXELS = 64
    private const val SUBSAMPLE_DIVISOR = 4
    private const val CHANNEL_MAX = 255

    fun waveform(frame: PreviewFrame, columns: Int = 256, bins: Int = 64): WaveformData {
        requireGrid(frame, columns, bins)
        val values = IntArray(columns * bins)
        forEachSample(frame, columns, bins) { r, g, b, offset ->
            values[offset + bin(lumaValue(r, g, b), bins)]++
        }
        return WaveformData(columns, bins, values)
    }

    fun histogram(frame: PreviewFrame, bins: Int = 256): HistogramData {
        require(bins > 0) { "bins must be positive" }
        requireFrame(frame)
        val r = IntArray(bins)
        val g = IntArray(bins)
        val b = IntArray(bins)
        val luma = IntArray(bins)
        forEachSample(frame, columns = 1, bins = bins) { rr, gg, bb, _ ->
            r[bin(rr, bins)]++
            g[bin(gg, bins)]++
            b[bin(bb, bins)]++
            luma[bin(lumaValue(rr, gg, bb), bins)]++
        }
        return HistogramData(bins, r, g, b, luma)
    }

    fun parade(frame: PreviewFrame, columns: Int = 256, bins: Int = 64): ParadeData {
        requireGrid(frame, columns, bins)
        val r = IntArray(columns * bins)
        val g = IntArray(columns * bins)
        val b = IntArray(columns * bins)
        forEachSample(frame, columns, bins) { rr, gg, bb, offset ->
            r[offset + bin(rr, bins)]++
            g[offset + bin(gg, bins)]++
            b[offset + bin(bb, bins)]++
        }
        return ParadeData(columns, bins, r, g, b)
    }

    /** Inlined so the hot loop creates no lambda or iterator objects. */
    private inline fun forEachSample(
        frame: PreviewFrame,
        columns: Int,
        bins: Int,
        action: (r: Int, g: Int, b: Int, columnOffset: Int) -> Unit,
    ) {
        val pixels = frame.pixels
        val width = frame.size.width
        val pixelCount = width * frame.size.height
        val sampleCount =
            if (pixelCount < MIN_SUBSAMPLED_PIXELS) pixelCount else pixelCount / SUBSAMPLE_DIVISOR
        var sample = 0
        while (sample < sampleCount) {
            // Evenly spaced indices: deterministic per frame size and strictly <= 1/4 of
            // the pixels for large frames, even when the count is not a multiple of 4.
            val index = (sample.toLong() * pixelCount / sampleCount).toInt()
            val pixel = pixels[index]
            val column = (index % width) * columns / width
            action(
                pixel shr 16 and 0xFF,
                pixel shr 8 and 0xFF,
                pixel and 0xFF,
                column * bins,
            )
            sample++
        }
    }

    /** Rec.709 luma, rounded and clamped to the 0..255 byte range. */
    private fun lumaValue(r: Int, g: Int, b: Int): Int =
        (0.2126 * r + 0.7152 * g + 0.0722 * b).roundToInt().coerceIn(0, CHANNEL_MAX)

    private fun bin(value: Int, bins: Int): Int =
        minOf(value * bins / 256, bins - 1)

    private fun requireGrid(frame: PreviewFrame, columns: Int, bins: Int) {
        require(columns > 0) { "columns must be positive" }
        require(bins > 0) { "bins must be positive" }
        requireFrame(frame)
    }

    private fun requireFrame(frame: PreviewFrame) {
        val width = frame.size.width
        val height = frame.size.height
        require(width > 0 && height > 0) { "frame dimensions must be positive" }
        require(frame.pixels.size == width * height) { "pixel count must match frame size" }
    }
}
