package com.fujimonitor.monitor.overlay

/**
 * Normalised limits shared by the ViewModel (state clamping) and [ToolWindow] (gesture clamping).
 * Keeping one definition prevents a window from being persisted at a size its own UI rejects.
 */
object OverlayLimits {
    const val MIN_WIDTH: Float = 0.08f
    const val MIN_HEIGHT: Float = 0.06f
    const val MIN_OPACITY: Float = 0.2f
}
