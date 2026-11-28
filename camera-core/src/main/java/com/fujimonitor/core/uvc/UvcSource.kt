package com.fujimonitor.core.uvc

import android.graphics.ImageFormat
import android.hardware.usb.UsbDeviceConnection
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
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
import com.mikimn.droiduvc.StreamFormat
import com.mikimn.droiduvc.StreamMode
import com.mikimn.droiduvc.UvcCamera
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

/** Thin seam around droiduvc so JVM tests can supply a deterministic camera. */
internal interface UvcCameraAdapter {
    fun supportedModes(): List<StreamMode>
    fun start(surface: Surface, mode: StreamMode): StreamMode
    fun stop()
    fun close()
}

/** Thin seam around ImageReader so frames can be supplied without real hardware. */
internal interface UvcFrameReader {
    val surface: Surface
    fun close()
}

internal typealias UvcFrameReaderFactory = (Size, Float, (PreviewFrame) -> Unit) -> UvcFrameReader

/**
 * HDMI capture over USB Video Class. Video is the only transport here: droiduvc's camera
 * control channel is deliberately never touched, so [send] always fails and
 * [capabilities] always reports `controlsAvailable = false`.
 */
class UvcSource internal constructor(
    private val requester: UsbPermissionRequester,
    internal val cameraFactory: (Int) -> UvcCameraAdapter,
    internal val frameReaderFactory: UvcFrameReaderFactory,
    internal val ioDispatcher: CoroutineDispatcher,
) : CameraSource {

    /** Production entry point; the other constructor is a JVM-test seam. */
    constructor(requester: UsbPermissionRequester) : this(
        requester,
        ::defaultCameraFactory,
        ::defaultFrameReaderFactory,
        Dispatchers.IO,
    )

    override val type: SourceType = SourceType.UVC

    override val capabilities: SourceCapabilities
        get() = SourceCapabilities(
            controlsAvailable = false,
            supportedQualities = QualityPreset.entries.toList(),
            fps = _fps.value,
        )

    private val _frames = MutableSharedFlow<PreviewFrame>(
        replay = 1,
        extraBufferCapacity = FRAME_BUFFER_CAPACITY,
    )
    override val frames: Flow<PreviewFrame> = _frames.asSharedFlow()

    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    override val connectionState: Flow<ConnectionState> = _connectionState.asStateFlow()

    override val propertyEvents: Flow<CameraProperty> = emptyFlow()

    private val sessionLock = Any()

    @Volatile
    private var session: Session? = null

    @Volatile
    private var qualityPreset: QualityPreset = QualityPreset.HIGH

    private val _fps = MutableStateFlow(DEFAULT_FPS)

    /** Non-null only when the original reader must keep emitting at the negotiated fps. */
    @Volatile
    private var frameRateOverride: Float? = null

    override suspend fun connect(): Result<Unit> = withContext(ioDispatcher) {
        if (_connectionState.value == ConnectionState.Connected) return@withContext Result.success(Unit)
        _connectionState.value = ConnectionState.Connecting

        val devices = runCatching { requester.attachedDevices() }.getOrElse { emptyList() }
        val device = devices.firstOrNull()
            ?: return@withContext fail("No UVC camera attached")
        if (!runCatching { requester.request(device) }.getOrDefault(false)) {
            return@withContext fail("Camera/USB permission denied")
        }
        val connection = runCatching { requester.openConnection(device) }.getOrNull()
            ?: return@withContext fail("Could not open USB connection")

        requester.registerDetachListener(::onDetached)

        var adapter: UvcCameraAdapter? = null
        val started = runCatching {
            val camera = cameraFactory(connection.fileDescriptor).also { adapter = it }
            val active = startSession(camera, connection, qualityPreset)
            synchronized(sessionLock) {
                session = active
            }
            publish(active.mode)
        }
        started.fold(
            onSuccess = {
                _connectionState.value = ConnectionState.Connected
                Result.success(Unit)
            },
            onFailure = { error ->
                runCatching { adapter?.stop(); adapter?.close() }
                runCatching { connection.close() }
                requester.unregister()
                fail(error.message ?: "UVC connection failed")
            },
        )
    }

    override fun disconnect() {
        val active = synchronized(sessionLock) {
            val current = session
            session = null
            current
        }
        requester.unregister()
        _connectionState.value = ConnectionState.Disconnected
        if (active != null) {
            // stop()/close() are blocking USB operations; never run them on Main.
            // A per-release scope is cancelled when release completes, so dropping the source
            // does not leave a live IO coroutine or HandlerThread behind.
            val releaseScope = CoroutineScope(SupervisorJob() + ioDispatcher)
            releaseScope.launch {
                release(active)
            }.invokeOnCompletion { releaseScope.cancel() }
        }
    }

    override suspend fun setQuality(preset: QualityPreset): Result<Unit> {
        qualityPreset = preset
        val active = synchronized(sessionLock) { session }
            ?: return Result.success(Unit)

        return withContext(ioDispatcher) {
            val restarted = runCatching {
                active.adapter.stop()
                active.reader.close()
                val next = startSession(active.adapter, active.connection, preset)
                synchronized(sessionLock) {
                    if (session === active) session = next
                }
                publish(next.mode)
            }
            restarted.fold(
                onSuccess = { Result.success(Unit) },
                onFailure = { error ->
                    synchronized(sessionLock) {
                        if (session === active) session = null
                    }
                    release(active)
                    _connectionState.value = ConnectionState.Error(
                        error.message ?: "UVC stream restart failed",
                    )
                    Result.failure(error)
                },
            )
        }
    }

    override suspend fun send(command: CameraCommand): Result<Unit> =
        Result.failure(UnsupportedOperationException(CONTROLS_MESSAGE))

    override suspend fun readProperties(): Map<CameraProperty, PropertyValue> = emptyMap()

    private fun onDetached() {
        disconnect()
        _connectionState.value = ConnectionState.Error("UVC camera detached")
    }

    private fun emitFrame(frame: PreviewFrame) {
        val fallbackFps = frameRateOverride
        _frames.tryEmit(
            if (fallbackFps != null && fallbackFps != frame.frameRate) {
                frame.copy(frameRate = fallbackFps)
            } else {
                frame
            },
        )
    }

    private fun publish(mode: StreamMode) {
        _fps.value = mode.fps.toFloat()
    }

    /**
     * Starts a stream and reconciles the requested mode with the mode droiduvc negotiated.
     * The reader must be built from the negotiated binding; otherwise frames would be
     * labelled with the requested size/fps while capabilities reported the negotiated fps.
     */
    private fun startSession(
        camera: UvcCameraAdapter,
        connection: UsbDeviceConnection,
        preset: QualityPreset,
    ): Session {
        val modes = camera.supportedModes().filter { it.format != StreamFormat.OTHER }
        val selected = chooseMode(modes, preset)
            ?: error("No renderable UVC stream mode available")

        var selectedReader: UvcFrameReader? = null
        var replacementReader: UvcFrameReader? = null
        frameRateOverride = null
        try {
            val initialReader = frameReaderFactory(
                Size(selected.width, selected.height),
                selected.fps.toFloat(),
                ::emitFrame,
            ).also { selectedReader = it }
            val negotiated = camera.start(initialReader.surface, selected)
            var activeReader: UvcFrameReader = initialReader
            frameRateOverride = null

            if (modeBindingDiffers(selected, negotiated)) {
                try {
                    val replacement = frameReaderFactory(
                        Size(negotiated.width, negotiated.height),
                        negotiated.fps.toFloat(),
                        ::emitFrame,
                    ).also { replacementReader = it }
                    camera.start(replacement.surface, negotiated)
                    activeReader = replacement
                    replacementReader = null
                    initialReader.close()
                    selectedReader = null
                } catch (_: Throwable) {
                    runCatching { replacementReader?.close() }
                    replacementReader = null
                    // Keep the original reader, but label its frames with the negotiated fps.
                    frameRateOverride = negotiated.fps.toFloat()
                }
            }
            return Session(camera, connection, activeReader, negotiated)
        } catch (error: Throwable) {
            runCatching { replacementReader?.close() }
            runCatching { selectedReader?.close() }
            throw error
        }
    }

    private fun release(active: Session) {
        runCatching { active.adapter.stop() }
            .onFailure { Log.w(TAG, "Failed to stop UVC stream", it) }
        runCatching { active.adapter.close() }
            .onFailure { Log.w(TAG, "Failed to close UVC camera", it) }
        runCatching { active.reader.close() }
            .onFailure { Log.w(TAG, "Failed to close UVCImageReader", it) }
        runCatching { active.connection.close() }
            .onFailure { Log.w(TAG, "Failed to close USB connection", it) }
    }

    private fun fail(message: String): Result<Unit> {
        _connectionState.value = ConnectionState.Error(message)
        return Result.failure(IllegalStateException(message))
    }

    private data class Session(
        val adapter: UvcCameraAdapter,
        val connection: UsbDeviceConnection,
        val reader: UvcFrameReader,
        val mode: StreamMode,
    )

    companion object {
        const val CONTROLS_MESSAGE = "Camera controls are unavailable over UVC"
        const val DEFAULT_FPS = 30f
        private const val FRAME_BUFFER_CAPACITY = 8
        private const val TAG = "UvcSource"
        private const val MEDIUM_AREA = 1280 * 720
        private const val MIN_STREAM_FPS = 30

        private fun modeBindingDiffers(requested: StreamMode, negotiated: StreamMode): Boolean =
            requested.width != negotiated.width ||
                requested.height != negotiated.height ||
                requested.fps != negotiated.fps

        /**
         * MJPEG wins whenever the camera offers it; YUYV is the fallback. OTHER modes cannot
         * be rendered by droiduvc and are never requested.
         */
        internal fun chooseMode(modes: List<StreamMode>, preset: QualityPreset): StreamMode? {
            val renderable = modes.filter {
                it.format != StreamFormat.OTHER && it.width > 0 && it.height > 0 && it.fps > 0
            }
            val preferredFormat = if (renderable.any { it.format == StreamFormat.MJPEG }) {
                StreamFormat.MJPEG
            } else {
                StreamFormat.YUYV
            }
            val candidates = renderable.filter { it.format == preferredFormat }
            return when (preset) {
                QualityPreset.LOW -> candidates.minWithOrNull(
                    compareBy<StreamMode> { it.width * it.height }.thenBy { it.fps },
                )

                QualityPreset.MEDIUM -> candidates.minWithOrNull(
                    compareBy<StreamMode> { abs(it.width * it.height - MEDIUM_AREA) }
                        .thenBy { it.width * it.height },
                )

                QualityPreset.HIGH -> candidates.filter { it.fps >= MIN_STREAM_FPS }
                    .maxWithOrNull(compareBy<StreamMode> { it.width * it.height }.thenBy { it.fps })
                    ?: candidates.maxWithOrNull(
                        compareBy<StreamMode> { it.fps }.thenBy { it.width * it.height },
                    )
            }
        }
    }
}

private fun defaultCameraFactory(fileDescriptor: Int): UvcCameraAdapter =
    DroidUvcCameraAdapter(fileDescriptor)

private fun defaultFrameReaderFactory(
    size: Size,
    fps: Float,
    sink: (PreviewFrame) -> Unit,
): UvcFrameReader = ImageReaderFrameReader(size, fps, sink)

private class DroidUvcCameraAdapter(fileDescriptor: Int) : UvcCameraAdapter {
    private val camera = UvcCamera.open(fileDescriptor)

    override fun supportedModes(): List<StreamMode> = camera.supportedModes()
    override fun start(surface: Surface, mode: StreamMode): StreamMode = camera.start(surface, mode)
    override fun stop() = camera.stop()
    override fun close() = camera.close()
}

private class ImageReaderFrameReader(
    private val size: Size,
    private val fps: Float,
    private val sink: (PreviewFrame) -> Unit,
) : UvcFrameReader {

    private val thread = HandlerThread("uvc-frame-reader").also { it.start() }
    private val handler = Handler(thread.looper)
    private val reader = ImageReader.newInstance(
        size.width,
        size.height,
        ImageFormat.FLEX_RGBA_8888,
        MAX_IMAGES,
    )

    override val surface: Surface = reader.surface

    init {
        reader.setOnImageAvailableListener({ source ->
            val image = source.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                runCatching {
                    sink(
                        PreviewFrame(
                            size = size,
                            pixels = copyPixels(image, size.width, size.height),
                            timestampUs = if (image.timestamp > 0L) image.timestamp / 1_000L
                            else System.nanoTime() / 1_000L,
                            frameRate = fps,
                        ),
                    )
                }.onFailure { Log.w(TAG, "Dropping malformed UVC frame", it) }
            } finally {
                image.close()
            }
        }, handler)
    }

    override fun close() {
        reader.setOnImageAvailableListener(null, null)
        reader.close()
        handler.removeCallbacksAndMessages(null)
        thread.quitSafely()
    }

    private fun copyPixels(image: Image, width: Int, height: Int): IntArray {
        val planes = image.planes
        check(planes.size >= 4) { "FLEX_RGBA_8888 image must expose four planes" }
        val red = planes[0]
        val green = planes[1]
        val blue = planes[2]
        val alpha = planes[3]
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val r = red.buffer.get(red.buffer.position() + y * red.rowStride + x * red.pixelStride)
                    .toInt() and 0xFF
                val g = green.buffer.get(green.buffer.position() + y * green.rowStride + x * green.pixelStride)
                    .toInt() and 0xFF
                val b = blue.buffer.get(blue.buffer.position() + y * blue.rowStride + x * blue.pixelStride)
                    .toInt() and 0xFF
                val a = alpha.buffer.get(alpha.buffer.position() + y * alpha.rowStride + x * alpha.pixelStride)
                    .toInt() and 0xFF
                pixels[y * width + x] = (a shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return pixels
    }

    private companion object {
        const val TAG = "UvcFrameReader"
        const val MAX_IMAGES = 3
    }
}
