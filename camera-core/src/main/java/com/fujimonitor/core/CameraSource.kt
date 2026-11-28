package com.fujimonitor.core

import kotlinx.coroutines.flow.Flow

/**
 * A source of preview frames plus the camera control channel.
 *
 * Implementations: the libfuji Wi-Fi source, the UVC/HDMI video-only source, and
 * [com.fujimonitor.core.demo.DemoSource] for UI development and tests.
 */
interface CameraSource {
    val type: SourceType
    val capabilities: SourceCapabilities

    /** Preview frames. Cold or hot depending on the implementation; collect while connected. */
    val frames: Flow<PreviewFrame>
    val connectionState: Flow<ConnectionState>

    /** Properties whose value changed on the camera. */
    val propertyEvents: Flow<CameraProperty>

    suspend fun connect(): Result<Unit>
    fun disconnect()
    suspend fun setQuality(preset: QualityPreset): Result<Unit>
    suspend fun send(command: CameraCommand): Result<Unit>

    /**
     * Whether this source can map [command] to a verified camera operation. Video-only sources
     * refuse everything; Wi-Fi refuses commands with no pinned model-specific opcode.
     */
    fun supports(command: CameraCommand): Boolean = capabilities.controlsAvailable

    /** Current value of every property the source reports. */
    suspend fun readProperties(): Map<CameraProperty, PropertyValue>
}
