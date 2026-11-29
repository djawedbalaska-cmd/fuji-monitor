package com.fujimonitor.imaging.scope

/**
 * Chroma cluster counts on a square U/V grid. `bins[y * size + x]` counts pixels whose
 * normalized chroma landed in that cell; the centre of the grid is neutral grey.
 */
data class VectorscopeData(val bins: IntArray, val size: Int)
