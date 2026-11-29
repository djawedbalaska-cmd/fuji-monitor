package com.fujimonitor.monitor.overlay

import kotlinx.serialization.Serializable

/** Every independently toggleable floating monitor window. */
enum class ToolId {
    WAVEFORM,
    HISTOGRAM,
    PARADE,
    FALSE_COLOR,
    ZEBRA,
    PEAKING,
    FOCUS_CHECK,
    GUIDES,
    GRID,
    LUT,
    TIMECODE,
    VECTORSCOPE,
}

/** Persisted geometry and appearance of one floating tool window. */
@Serializable
data class ToolWindowState(
    val id: ToolId,
    val visible: Boolean,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val opacity: Float = 1f,
)
