package com.fujimonitor.core.wifi

import android.util.Log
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
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Real Fujifilm Wi-Fi transport. JPEG bytes arrive from libfuji JNI and are decoded here
 * with Android's [android.graphics.BitmapFactory], keeping the module boundary acyclic
 * (`:camera-core` must not depend on `:imaging`).
 */
class WifiFujiSource(
    private val native: FujiNative,
    private val connector: WifiConnector,
) : CameraSource {

    override val type: SourceType = SourceType.WIFI

    override val capabilities: SourceCapabilities = SourceCapabilities(
        controlsAvailable = true,
        supportedQualities = QualityPreset.entries.toList(),
        fps = XT30IIManifest.DEFAULT_FPS,
    )

    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    override val connectionState: Flow<ConnectionState> = _connectionState.asStateFlow()

    private val _propertyEvents = MutableSharedFlow<CameraProperty>(extraBufferCapacity = 16)
    override val propertyEvents: Flow<CameraProperty> = _propertyEvents.asSharedFlow()

    private val properties = ConcurrentHashMap<CameraProperty, PropertyValue>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var handle: Long = 0L
    private var eventJob: Job? = null

    @Volatile
    private var qualityPreset: QualityPreset = QualityPreset.HIGH

    override val frames: Flow<PreviewFrame> = flow {
        while (handle != 0L && currentCoroutineContext().isActive) {
            val activeHandle = handle
            val jpeg = withContext(Dispatchers.IO) { native.readFrame(activeHandle) }
            if (jpeg == null) {
                delay(FRAME_POLL_INTERVAL_MS)
                continue
            }
            val frame = decodeJpeg(jpeg)
            if (frame == null) {
                delay(FRAME_POLL_INTERVAL_MS)
            } else {
                emit(frame)
            }
        }
    }

    override suspend fun connect(): Result<Unit> {
        val ssid = connector.currentSsid()
        if (!connector.verifySsid(ssid)) {
            return fail("Connect the phone to the camera's FUJIFILM- Wi-Fi network first")
        }
        if (!connector.bindToCameraNetwork()) {
            return fail("Camera Wi-Fi is not the active network; join the camera AP manually")
        }

        _connectionState.value = ConnectionState.Connecting
        val opened = withContext(Dispatchers.IO) {
            runCatching {
                native.open(
                    XT30IIManifest.HOST,
                    XT30IIManifest.CONTROL_PORT,
                    XT30IIManifest.EVENT_PORT,
                    XT30IIManifest.STREAM_PORT,
                )
            }
        }
        return opened.fold(
            onSuccess = { newHandle ->
                handle = newHandle
                // The first native event poll carries the camera's current property values.
                // Consume it here so pickers are populated immediately after connect instead of
                // waiting for a spontaneous change on the camera.
                withContext(Dispatchers.IO) { seedProperties(newHandle) }
                _connectionState.value = ConnectionState.Connected
                startEventPolling()
                Result.success(Unit)
            },
            onFailure = { error ->
                _connectionState.value = ConnectionState.Error(error.message ?: "Camera connection failed")
                Result.failure(error)
            },
        )
    }

    override fun disconnect() {
        eventJob?.cancel()
        eventJob = null
        val activeHandle = handle
        handle = 0L
        if (activeHandle != 0L) {
            runCatching { native.close(activeHandle) }
                .onFailure { Log.w(TAG, "Failed to close camera handle", it) }
        }
        _connectionState.value = ConnectionState.Disconnected
    }

    override suspend fun setQuality(preset: QualityPreset): Result<Unit> {
        qualityPreset = preset
        // X-T30 II wire values are not pinned, so quality is a local decode/scope cap only.
        Log.i(TAG, "Quality $preset applied locally (no camera property write)")
        return Result.success(Unit)
    }

    override fun supports(command: CameraCommand): Boolean = when (command) {
        is CameraCommand.FocusStep -> XT30IIManifest.MF_STEP_OPCODE != null
        else -> super.supports(command)
    }

    override suspend fun send(command: CameraCommand): Result<Unit> = withContext(Dispatchers.IO) {
        // Callers run on Main (viewModelScope); re-read the volatile handle on the IO worker.
        val activeHandle = handle
        if (activeHandle == 0L) {
            return@withContext Result.failure(IllegalStateException("Camera is not connected"))
        }

        val (opcode, payload) = when (command) {
            CameraCommand.Shutter -> XT30IIManifest.SHUTTER_OPCODE to ByteArray(0)
            CameraCommand.RecordStart -> XT30IIManifest.RECORD_START_OPCODE to ByteArray(0)
            CameraCommand.RecordStop -> XT30IIManifest.RECORD_STOP_OPCODE to ByteArray(0)
            is CameraCommand.SetAFPoint ->
                XT30IIManifest.FOCUS_POINT_PROPERTY to ByteBuffer.allocate(8)
                    .order(ByteOrder.LITTLE_ENDIAN)
                    .putFloat(command.x)
                    .putFloat(command.y)
                    .array()
            is CameraCommand.SetProperty -> {
                val opcodeForProperty = XT30IIManifest.propertyOpcode(command.property)
                if (opcodeForProperty == null) {
                    XT30IIManifest.unsupportedProperty(command.property)
                    return@withContext Result.failure(IllegalArgumentException("Unsupported property ${command.property}"))
                }
                val raw = parseRawValue(command.value.raw)
                    ?: return@withContext Result.failure(IllegalArgumentException("Non-numeric value ${command.value.raw}"))
                opcodeForProperty to ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(raw).array()
            }
            is CameraCommand.FocusStep -> {
                // Wire the command only when a model-specific opcode has been pinned and verified.
                val opcode = XT30IIManifest.MF_STEP_OPCODE
                    ?: return@withContext Result.failure(
                        UnsupportedOperationException(
                            "MF stepping unavailable over Wi-Fi: no verified X-T30 II opcode",
                        ),
                    )
                opcode to ByteBuffer.allocate(4)
                    .order(ByteOrder.LITTLE_ENDIAN)
                    .putInt(command.steps)
                    .array()
            }
        }
        native.sendCommand(activeHandle, opcode, payload)
    }

    override suspend fun readProperties(): Map<CameraProperty, PropertyValue> = properties.toMap()

    /** Consumes one property snapshot from the existing native event/property read path. */
    private fun seedProperties(activeHandle: Long) {
        val json = runCatching { native.readEvent(activeHandle) }.getOrNull()
        if (json.isNullOrBlank()) return
        runCatching { publishEvent(json) }
            .onFailure { Log.w(TAG, "Malformed camera property snapshot", it) }
    }

    private fun startEventPolling() {
        eventJob?.cancel()
        eventJob = scope.launch {
            while (handle != 0L && isActive) {
                val activeHandle = handle
                val json = native.readEvent(activeHandle)
                if (!json.isNullOrBlank()) {
                    runCatching { publishEvent(json) }
                        .onFailure { Log.w(TAG, "Malformed camera event payload", it) }
                }
                delay(EVENT_POLL_INTERVAL_MS)
            }
        }
    }

    private fun publishEvent(json: String) {
        val payload = JSONObject(json)
        val keys = payload.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val property = runCatching { CameraProperty.valueOf(key) }.getOrNull()
            if (property == null) {
                Log.w(TAG, "Ignoring unknown camera property change: $key")
                continue
            }
            val value = payload.optString(key)
            properties[property] = PropertyValue(value, value)
            _propertyEvents.tryEmit(property)
        }
    }

    private fun decodeJpeg(jpeg: ByteArray): PreviewFrame? {
        val options = android.graphics.BitmapFactory.Options().apply {
            inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888
            inSampleSize = sampleSizeFor(qualityPreset)
        }
        val bitmap = android.graphics.BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, options) ?: return null
        return try {
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            PreviewFrame(
                size = Size(bitmap.width, bitmap.height),
                pixels = pixels,
                timestampUs = System.nanoTime() / NANOS_PER_MICRO,
                frameRate = XT30IIManifest.DEFAULT_FPS,
            )
        } finally {
            bitmap.recycle()
        }
    }

    private fun fail(message: String): Result<Unit> {
        _connectionState.value = ConnectionState.Error(message)
        return Result.failure(IllegalStateException(message))
    }

    private fun parseRawValue(raw: String): Int? = runCatching {
        if (raw.startsWith("0x", ignoreCase = true)) raw.substring(2).toInt(16) else raw.toInt()
    }.getOrNull()

    companion object {
        internal fun sampleSizeFor(preset: QualityPreset): Int = when (preset) {
            QualityPreset.LOW -> 4
            QualityPreset.MEDIUM -> 2
            QualityPreset.HIGH -> 1
        }

        const val TAG = "WifiFujiSource"
        const val FRAME_POLL_INTERVAL_MS = 40L
        const val EVENT_POLL_INTERVAL_MS = 200L
        const val NANOS_PER_MICRO = 1_000L
    }
}
