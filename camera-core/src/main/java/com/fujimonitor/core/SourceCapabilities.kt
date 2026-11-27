package com.fujimonitor.core

/**
 * What a [CameraSource] can do.
 *
 * [controlsAvailable] is `false` for video-only transports (HDMI/UVC) where no camera
 * control channel exists, and `true` for Wi-Fi and demo sources.
 */
data class SourceCapabilities(
    val controlsAvailable: Boolean,
    val supportedQualities: List<QualityPreset>,
    val fps: Float,
)
