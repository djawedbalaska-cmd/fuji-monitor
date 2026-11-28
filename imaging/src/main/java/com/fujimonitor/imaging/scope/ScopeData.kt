package com.fujimonitor.imaging.scope

/** Luma waveform counts. Values are indexed as `values[column * bins + bin]`. */
data class WaveformData(val columns: Int, val bins: Int, val values: IntArray)

/** Whole-frame channel counts. Each array is indexed by bin. */
data class HistogramData(
    val bins: Int,
    val r: IntArray,
    val g: IntArray,
    val b: IntArray,
    val luma: IntArray,
)

/** RGB parade counts. Each channel is indexed as `channel[column * bins + bin]`. */
data class ParadeData(
    val columns: Int,
    val bins: Int,
    val r: IntArray,
    val g: IntArray,
    val b: IntArray,
)
