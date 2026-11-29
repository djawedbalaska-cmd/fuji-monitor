package com.fujimonitor.app.monitor

import androidx.compose.ui.geometry.Offset
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fujimonitor.core.CameraCommand
import com.fujimonitor.core.CameraSource
import com.fujimonitor.core.PreviewFrame
import com.fujimonitor.core.QualityPreset
import com.fujimonitor.imaging.lut.CubeLut
import com.fujimonitor.imaging.lut.CubeLutParser
import com.fujimonitor.imaging.pipeline.ProcessedFrame
import com.fujimonitor.imaging.pipeline.RenderOptions
import com.fujimonitor.imaging.pipeline.RenderPipeline
import com.fujimonitor.imaging.scope.HistogramData
import com.fujimonitor.imaging.scope.ParadeData
import com.fujimonitor.imaging.scope.ScopeCalculator
import com.fujimonitor.imaging.scope.VectorscopeData
import com.fujimonitor.imaging.scope.WaveformData
import com.fujimonitor.monitor.overlay.OverlayLayoutStore
import com.fujimonitor.monitor.overlay.OverlayLimits
import com.fujimonitor.monitor.overlay.ToolId
import com.fujimonitor.monitor.overlay.ToolWindowState
import com.fujimonitor.monitor.render.FrameGeometry
import com.fujimonitor.monitor.render.Rect
import com.fujimonitor.monitor.timecode.TimecodeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Everything the monitor screen needs, including one shared processed-frame flow. */
data class MonitorUiState(
    val frames: Flow<ProcessedFrame>,
    val windows: Map<ToolId, ToolWindowState>,
    val timecode: String,
    val activeLut: CubeLut?,
    val showZebra: Boolean,
    val showPeaking: Boolean,
    val showFalseColor: Boolean,
    /** Selected decode/preview quality, applied through [CameraSource.setQuality]. */
    val quality: QualityPreset = QualityPreset.HIGH,
    /** Normalised focus-check crop centre; moved by the magnifier, never by an AF tap. */
    val magnifierCrop: Offset = Offset.Zero,
    /** Last AF point inside the picture, drawn as a corners-only box over the preview. */
    val afPoint: Offset = Offset(0.5f, 0.5f),
)

/** Scope values for one processed frame; a field is null unless its window is visible. */
data class ScopeSnapshot(
    val waveform: WaveformData? = null,
    val histogram: HistogramData? = null,
    val parade: ParadeData? = null,
    val vectorscope: VectorscopeData? = null,
)

/**
 * Owns the shared preview pipeline and all floating-window state.
 *
 * Frames are processed exactly once: [frames] is a single shared flow that every window reads.
 * Scopes use [ProcessedFrame.scopeSource], the untouched clean frame, never the display pixels.
 */
class MonitorViewModel(
    private val source: CameraSource,
    private val store: OverlayLayoutStore,
) : ViewModel() {

    private data class DisplaySettings(
        val lut: CubeLut? = null,
        val falseColor: Boolean = false,
        val zebra: Boolean = false,
        val peaking: Boolean = false,
    )

    private data class Placement(val x: Float, val y: Float, val width: Float, val height: Float)

    private val fps = source.capabilities.fps.roundToInt().coerceAtLeast(1)
    private val timecodeIntervalMs = (1_000L / fps).coerceAtLeast(1L)
    private val timecode = MutableStateFlow(TimecodeState(fps, 0L))
    private val settings = MutableStateFlow(DisplaySettings())

    private val _uiState = MutableStateFlow(
        MonitorUiState(
            frames = emptyFlow(),
            windows = defaultWindows() + store.load(),
            timecode = TimecodeState(fps, 0L).formatted(),
            activeLut = null,
            showZebra = false,
            showPeaking = false,
            showFalseColor = false,
        ),
    )
    val uiState: StateFlow<MonitorUiState> = _uiState.asStateFlow()

    /**
     * Decoded frames shared by the renderer, scopes and phone-side capture. One source
     * collection serves all consumers, so preview recording never opens a second native reader.
     */
    val cleanFrames: SharedFlow<PreviewFrame> = source.frames
        .flowOn(Dispatchers.IO)
        .shareIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(SHARE_STOP_TIMEOUT_MS),
            replay = 1,
        )

    /**
     * One processing pipeline for the whole screen. The upstream stays cold until a collector
     * subscribes and is kept alive for five seconds after the last collector leaves, so rotating
     * the screen or toggling a window never starts a second decode/process loop.
     */
    val frames: SharedFlow<ProcessedFrame> = cleanFrames
        .map { frame ->
            val current = settings.value
            RenderPipeline.process(
                frame,
                RenderOptions(
                    lut = current.lut,
                    falseColor = current.falseColor,
                    zebra = current.zebra,
                    peaking = current.peaking,
                ),
            )
        }
        .flowOn(Dispatchers.Default)
        .shareIn(viewModelScope, SharingStarted.WhileSubscribed(SHARE_STOP_TIMEOUT_MS), replay = 1)

    /**
     * Scope calculations run on [Dispatchers.Default] downstream of the already-shared frame
     * flow, at most once per frame, and only for scope windows that are actually visible. The
     * screen just draws these snapshots; it never computes scope math during composition.
     */
    val scopes: StateFlow<ScopeSnapshot> = frames
        .map { processed ->
            val windows = uiState.value.windows
            val cleanFrame = processed.scopeSource
            ScopeSnapshot(
                waveform = if (windows[ToolId.WAVEFORM]?.visible == true) {
                    ScopeCalculator.waveform(cleanFrame)
                } else {
                    null
                },
                histogram = if (windows[ToolId.HISTOGRAM]?.visible == true) {
                    ScopeCalculator.histogram(cleanFrame)
                } else {
                    null
                },
                parade = if (windows[ToolId.PARADE]?.visible == true) {
                    ScopeCalculator.parade(cleanFrame)
                } else {
                    null
                },
                vectorscope = if (windows[ToolId.VECTORSCOPE]?.visible == true) {
                    ScopeCalculator.vectorscope(cleanFrame)
                } else {
                    null
                },
            )
        }
        .flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(SHARE_STOP_TIMEOUT_MS),
            initialValue = ScopeSnapshot(),
        )

    init {
        _uiState.update { it.copy(frames = frames) }
        // Free-running timecode: frame arrival must never double-tick it, and it keeps counting
        // when the camera stops sending frames. Cancelled with viewModelScope on owner clear.
        viewModelScope.launch {
            while (isActive) {
                delay(timecodeIntervalMs)
                updateTimecode { it.tick() }
            }
        }
    }

    fun toggleTool(id: ToolId) {
        val becomingVisible = !(uiState.value.windows[id]?.visible ?: false)
        updateWindow(id) { it.copy(visible = becomingVisible) }
        // Display effects are driven by their matching tool window: opening it turns the effect
        // on, closing it turns the effect off for every subsequent frame.
        when (id) {
            ToolId.ZEBRA -> updateSettings { it.copy(zebra = becomingVisible) }
            ToolId.PEAKING -> updateSettings { it.copy(peaking = becomingVisible) }
            ToolId.FALSE_COLOR -> updateSettings { it.copy(falseColor = becomingVisible) }
            else -> Unit
        }
    }

    fun moveTool(id: ToolId, x: Float, y: Float) {
        updateWindow(id) {
            it.copy(x = x.coerceIn(0f, 1f), y = y.coerceIn(0f, 1f))
        }
    }

    fun resizeTool(id: ToolId, width: Float, height: Float) {
        updateWindow(id) {
            it.copy(
                width = width.coerceIn(OverlayLimits.MIN_WIDTH, 1f),
                height = height.coerceIn(OverlayLimits.MIN_HEIGHT, 1f),
            )
        }
    }

    fun setToolOpacity(id: ToolId, opacity: Float) {
        updateWindow(id) { it.copy(opacity = opacity.coerceIn(OverlayLimits.MIN_OPACITY, 1f)) }
    }

    /** Maps a viewport tap through the displayed frame rect and sends an AF point command. */
    fun onTap(point: Offset, frameRect: Rect) {
        // Video-only transports have no camera command channel; never even attempt a send.
        if (!source.capabilities.controlsAvailable) return
        // Letterbox bars are not part of the picture: tapping there must not move the AF point.
        if (
            point.x < frameRect.left || point.x > frameRect.right ||
            point.y < frameRect.top || point.y > frameRect.bottom
        ) {
            return
        }
        val normalized = FrameGeometry.mapPoint(point, frameRect)
        val inside = Offset(
            normalized.x.coerceIn(0f, 1f),
            normalized.y.coerceIn(0f, 1f),
        )
        setAfPoint(inside)
        viewModelScope.launch {
            source.send(
                CameraCommand.SetAFPoint(
                    normalized.x.coerceIn(0f, 1f),
                    normalized.y.coerceIn(0f, 1f),
                ),
            )
        }
    }

    /** Records the AF target for the corners-only overlay after a valid inside-frame tap. */
    fun setAfPoint(point: Offset) {
        val af = Offset(point.x.coerceIn(0f, 1f), point.y.coerceIn(0f, 1f))
        _uiState.update { it.copy(afPoint = af) }
    }

    /**
     * Moves only the focus-check crop. Dragging the magnifier is a UI gesture, not a tap on the
     * camera's AF target, so this must never call [onTap] or send a command.
     */
    fun moveMagnifierCrop(offset: Offset) {
        val crop = Offset(offset.x.coerceIn(0f, 1f), offset.y.coerceIn(0f, 1f))
        _uiState.update { it.copy(magnifierCrop = crop) }
    }

    fun tickTimecode() = updateTimecode { it.tick() }

    fun resetTimecode() = updateTimecode { it.reset() }

    /** Applies a quality preset through the active source; failures leave the picker unchanged. */
    suspend fun setQuality(preset: QualityPreset) {
        if (source.setQuality(preset).isSuccess) {
            _uiState.update { it.copy(quality = preset) }
        }
    }

    /** Parses `.cube` text; an invalid file leaves the active LUT unchanged. */
    fun loadLut(text: String) {
        val lut = CubeLutParser.parse(text).getOrNull() ?: return
        updateSettings { it.copy(lut = lut) }
    }

    fun clearLut() = updateSettings { it.copy(lut = null) }

    private fun updateWindow(id: ToolId, transform: (ToolWindowState) -> ToolWindowState) {
        _uiState.update { state ->
            val current = state.windows[id] ?: return@update state
            state.copy(windows = state.windows + (id to transform(current)))
        }
        store.save(uiState.value.windows)
    }

    private fun updateSettings(transform: (DisplaySettings) -> DisplaySettings) {
        settings.update(transform)
        val current = settings.value
        _uiState.update {
            it.copy(
                activeLut = current.lut,
                showFalseColor = current.falseColor,
                showZebra = current.zebra,
                showPeaking = current.peaking,
            )
        }
    }

    private fun updateTimecode(transform: (TimecodeState) -> TimecodeState) {
        timecode.value = transform(timecode.value)
        val formatted = timecode.value.formatted()
        _uiState.update { it.copy(timecode = formatted) }
    }

    private fun defaultWindows(): Map<ToolId, ToolWindowState> =
        ToolId.entries.associateWith { id ->
            val placement = defaultPlacement(id)
            ToolWindowState(
                id = id,
                visible = id in CORNER_SCOPES,
                x = placement.x,
                y = placement.y,
                width = placement.width,
                height = placement.height,
            )
        }

    private fun defaultPlacement(id: ToolId): Placement = when (id) {
        ToolId.WAVEFORM -> Placement(0.02f, 0.10f, 0.28f, 0.18f)
        ToolId.HISTOGRAM -> Placement(0.70f, 0.10f, 0.28f, 0.18f)
        ToolId.PARADE -> Placement(0.02f, 0.70f, 0.28f, 0.18f)
        ToolId.VECTORSCOPE -> Placement(0.70f, 0.70f, 0.28f, 0.18f)
        ToolId.FALSE_COLOR -> Placement(0.80f, 0.02f, 0.18f, 0.14f)
        ToolId.ZEBRA -> Placement(0.80f, 0.17f, 0.18f, 0.14f)
        ToolId.PEAKING -> Placement(0.80f, 0.32f, 0.18f, 0.14f)
        ToolId.FOCUS_CHECK -> Placement(0.73f, 0.47f, 0.25f, 0.30f)
        ToolId.GUIDES -> Placement(0.28f, 0.04f, 0.32f, 0.24f)
        ToolId.GRID -> Placement(0.61f, 0.04f, 0.18f, 0.24f)
        ToolId.LUT -> Placement(0.73f, 0.78f, 0.25f, 0.15f)
        ToolId.TIMECODE -> Placement(0.02f, 0.02f, 0.25f, 0.15f)
    }

    private companion object {
        const val SHARE_STOP_TIMEOUT_MS = 5_000L
        val CORNER_SCOPES = setOf(
            ToolId.WAVEFORM,
            ToolId.HISTOGRAM,
            ToolId.PARADE,
            ToolId.VECTORSCOPE,
        )
    }
}
