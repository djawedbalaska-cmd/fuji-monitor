package com.fujimonitor.imaging.recording

import com.fujimonitor.core.PreviewFrame
import java.io.File

/**
 * Sink for preview frames recorded on the phone.
 *
 * Platform encoders are hidden behind this interface so frame collection can be tested
 * without exercising Android media APIs.
 */
interface Encoder {
    fun start(width: Int, height: Int, fps: Float, output: File)
    fun encode(frame: PreviewFrame)
    fun stop(): File
}
