package com.fujimonitor.core.demo

import com.fujimonitor.core.CameraCommand
import com.fujimonitor.core.CameraProperty
import com.fujimonitor.core.CameraSource
import com.fujimonitor.core.ConnectionState
import com.fujimonitor.core.PreviewFrame
import com.fujimonitor.core.PropertyValue
import com.fujimonitor.core.QualityPreset
import com.fujimonitor.core.Size
import com.fujimonitor.core.SourceCapabilities
import com.fujimonitor.core.SourceType
import java.util.Collections
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow

/**
 * Hardware-free [CameraSource] that renders a synthetic gradient at [fps] and fakes the
 * camera control channel, so preview and control UI can be exercised without a camera.
 *
 * Every [send] call is appended to [commands] for assertions, and [capabilities] reports
 * `controlsAvailable = true` even though nothing is really being controlled.
 */
class DemoSource(
    private val fps: Float = DEFAULT_FPS,
    private val frameSize: Size = DEFAULT_FRAME_SIZE,
) : CameraSource {

    /** Convenience for whole-number frame rates, e.g. `DemoSource(fps = 25)`. */
    constructor(fps: Int, frameSize: Size = DEFAULT_FRAME_SIZE) : this(fps.toFloat(), frameSize)

    init {
        require(fps > 0f) { "fps must be positive, was $fps" }
    }

    override val type: SourceType = SourceType.DEMO

    override val capabilities: SourceCapabilities = SourceCapabilities(
        controlsAvailable = true,
        supportedQualities = QualityPreset.entries.toList(),
        fps = fps,
    )

    /** Every command passed to [send], in arrival order. */
    val commands: MutableList<CameraCommand> =
        Collections.synchronizedList(mutableListOf<CameraCommand>())

    /** Quality preset currently applied by [setQuality]. */
    var quality: QualityPreset = QualityPreset.HIGH
        private set

    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    override val connectionState: Flow<ConnectionState> = _connectionState.asStateFlow()

    private val _propertyEvents = MutableSharedFlow<CameraProperty>(extraBufferCapacity = 16)
    override val propertyEvents: Flow<CameraProperty> = _propertyEvents.asSharedFlow()

    private val properties: Map<CameraProperty, PropertyValue> = mapOf(
        CameraProperty.APERTURE to PropertyValue("F8", "f/8"),
        CameraProperty.SHUTTER to PropertyValue("1/250", "1/250"),
        CameraProperty.ISO to PropertyValue("400", "400"),
        CameraProperty.WHITE_BALANCE to PropertyValue("5500K", "Daylight"),
        CameraProperty.FILM_SIMULATION to PropertyValue("PROVIA", "PROVIA/Standard"),
    )

    /**
     * Synthetic gradient frames. This is a cold flow that starts emitting as soon as it is
     * collected, whether or not [connect] was called, so preview UI can be built without a
     * connect step.
     */
    override val frames: Flow<PreviewFrame> = flow {
        var frameIndex = 0
        while (true) {
            emit(renderFrame(frameIndex))
            frameIndex++
            delay(frameIntervalMillis())
        }
    }

    override suspend fun connect(): Result<Unit> {
        if (_connectionState.value == ConnectionState.Connected) return Result.success(Unit)
        _connectionState.value = ConnectionState.Connecting
        delay(CONNECT_LATENCY_MS)
        _connectionState.value = ConnectionState.Connected
        return Result.success(Unit)
    }

    override fun disconnect() {
        _connectionState.value = ConnectionState.Disconnected
    }

    override suspend fun setQuality(preset: QualityPreset): Result<Unit> {
        quality = preset
        return Result.success(Unit)
    }

    override suspend fun send(command: CameraCommand): Result<Unit> {
        commands += command
        if (command is CameraCommand.SetProperty) {
            _propertyEvents.tryEmit(command.property)
        }
        return Result.success(Unit)
    }

    override suspend fun readProperties(): Map<CameraProperty, PropertyValue> = properties

    private fun frameIntervalMillis(): Long =
        (MILLIS_PER_SECOND / fps).toLong().coerceAtLeast(1L)

    private fun renderFrame(frameIndex: Int): PreviewFrame {
        val width = frameSize.width
        val height = frameSize.height
        val maxX = (width - 1).coerceAtLeast(1)
        val maxY = (height - 1).coerceAtLeast(1)
        val bandStart = (frameIndex.toLong() * BAND_STEP_PX % width).toInt()
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            val green = y * 255 / maxY
            val rowBase = y * width
            for (x in 0 until width) {
                val red = x * 255 / maxX
                val inBand = x >= bandStart && x < bandStart + BAND_WIDTH_PX
                val blue = if (inBand) 255 else red / 3
                pixels[rowBase + x] = (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
            }
        }
        return PreviewFrame(
            size = frameSize,
            pixels = pixels,
            timestampUs = System.nanoTime() / NANOS_PER_MICRO,
            frameRate = fps,
        )
    }

    companion object {
        const val DEFAULT_FPS: Float = 30f
        val DEFAULT_FRAME_SIZE: Size = Size(640, 360)

        private const val MILLIS_PER_SECOND = 1000f
        private const val CONNECT_LATENCY_MS = 120L
        private const val NANOS_PER_MICRO = 1_000L
        private const val BAND_STEP_PX = 4
        private const val BAND_WIDTH_PX = 24
    }
}
