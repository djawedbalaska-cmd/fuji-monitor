package com.fujimonitor.core.wifi

import android.util.Log
import com.fujimonitor.core.CameraProperty

/**
 * X-T30 II Wi-Fi constants and PTP mappings.
 *
 * Every opcode below is defined verbatim in the pinned libfuji (`fujiptp.h`) or libpict
 * (`ptp.h`, `cl_data.h`) headers. Unknown properties are deliberately absent: asking for one
 * is logged and rejected instead of guessing a wire code.
 */
object XT30IIManifest {
    const val HOST: String = "192.168.0.1"
    const val CONTROL_PORT: Int = 55740
    const val EVENT_PORT: Int = 55741
    const val STREAM_PORT: Int = 55742
    const val DEFAULT_FPS: Float = 25f
    const val CLIENT_NAME: String = "FujiMonitor"

    /** Fuji liveview packets: 18-byte header followed by one JPEG. */
    const val FRAME_HEADER_SIZE: Int = 18

    // ptp.h
    const val SHUTTER_OPCODE: Int = 0x100E // PTP_OC_InitiateCapture

    // fujiptp.h - FujiVendorOpcodes
    const val RECORD_START_OPCODE: Int = 0x9020 // PTP_OC_FUJI_InitiateMovieCapture
    const val RECORD_STOP_OPCODE: Int = 0x9021 // PTP_OC_FUJI_TerminateMovieCapture

    // ptp.h / fujiptp.h - device property codes used by libfuji's event loop
    const val APERTURE_PROPERTY: Int = 0x5007 // PTP_DPC_FNumber
    const val SHUTTER_PROPERTY: Int = 0xD240 // PTP_DPC_FUJI_ShutterSpeed2
    const val ISO_PROPERTY: Int = 0xD02A // PTP_DPC_FUJI_ExposureIndex
    const val WHITE_BALANCE_PROPERTY: Int = 0xD178 // PTP_DPC_FUJI_LiveViewWhiteBalance
    const val FILM_SIMULATION_PROPERTY: Int = 0xD001 // PTP_DPC_FUJI_FilmSimulation
    const val FOCUS_POINT_PROPERTY: Int = 0xD347 // PTP_DPC_FUJI_FocusPoint
    const val QUALITY_PROPERTY: Int = 0xD018 // PTP_DPC_FUJI_Quality

    /**
     * No MF stepping opcode is defined in the pinned libfuji/libpict headers, and none has been
     * captured from the X-T30 II. It stays null rather than guessing a wire code; the UI disables
     * MF stepping while this is unverified.
     */
    val MF_STEP_OPCODE: Int? = null

    private val propertyCodes: Map<CameraProperty, Int> = mapOf(
        CameraProperty.APERTURE to APERTURE_PROPERTY,
        CameraProperty.SHUTTER to SHUTTER_PROPERTY,
        CameraProperty.ISO to ISO_PROPERTY,
        CameraProperty.WHITE_BALANCE to WHITE_BALANCE_PROPERTY,
        CameraProperty.FILM_SIMULATION to FILM_SIMULATION_PROPERTY,
    )

    private val codeToProperty: Map<Int, CameraProperty> =
        propertyCodes.entries.associate { (property, code) -> code to property }

    fun propertyOpcode(property: CameraProperty): Int? = propertyCodes[property]

    fun propertyForOpcode(opcode: Int): CameraProperty? = codeToProperty[opcode]

    fun unsupportedProperty(property: CameraProperty) {
        Log.w(TAG, "No pinned libfuji opcode for $property; ignoring")
    }

    private const val TAG = "XT30IIManifest"
}
