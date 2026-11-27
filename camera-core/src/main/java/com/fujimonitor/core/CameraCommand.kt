package com.fujimonitor.core

/** A command sent to the camera body. */
sealed interface CameraCommand {
    data object Shutter : CameraCommand
    data object RecordStart : CameraCommand
    data object RecordStop : CameraCommand
    data class SetAFPoint(val x: Float, val y: Float) : CameraCommand
    data class FocusStep(val steps: Int) : CameraCommand
    data class SetProperty(val property: CameraProperty, val value: PropertyValue) : CameraCommand
}
