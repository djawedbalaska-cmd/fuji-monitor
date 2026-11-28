package com.fujimonitor.imaging.pipeline

import com.fujimonitor.core.PreviewFrame
import com.fujimonitor.imaging.lut.CubeLut
import com.fujimonitor.imaging.tools.FalseColor
import com.fujimonitor.imaging.tools.FocusPeaking
import com.fujimonitor.imaging.tools.Zebra

/** Display-only tools requested for one frame. */
data class RenderOptions(
    val lut: CubeLut?,
    val falseColor: Boolean,
    val zebra: Boolean,
    val peaking: Boolean,
)

/** Display pixels plus the untouched frame that scopes must be calculated from. */
data class ProcessedFrame(val pixels: IntArray, val scopeSource: PreviewFrame)

/**
 * Builds display pixels from a clean decoded frame.
 *
 * Scopes always read [PreviewFrame] directly: [ProcessedFrame.scopeSource] returns the original
 * frame unchanged, and no scope is computed from processed pixels. False color replaces the LUT
 * rather than stacking with it; zebra and focus peaking draw over the resulting display pixels.
 */
object RenderPipeline {
    fun process(frame: PreviewFrame, options: RenderOptions): ProcessedFrame {
        var pixels = when {
            options.falseColor -> FalseColor.apply(frame.pixels)
            options.lut != null -> options.lut.apply(frame.pixels)
            else -> frame.pixels.copyOf()
        }
        if (options.zebra) pixels = Zebra.apply(pixels)
        if (options.peaking) pixels = FocusPeaking.apply(pixels, frame.size)
        return ProcessedFrame(pixels, frame)
    }
}
