package com.fujimonitor.app.monitor

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fujimonitor.app.session.CaptureUiState
import com.fujimonitor.app.session.PreviewCaptureActions
import com.fujimonitor.app.ui.MonitorPalette
import com.fujimonitor.app.ui.MonitorTestTags
import com.fujimonitor.core.ConnectionState
import com.fujimonitor.core.PreviewFrame
import com.fujimonitor.core.QualityPreset
import com.fujimonitor.core.Size
import com.fujimonitor.imaging.pipeline.ProcessedFrame
import com.fujimonitor.imaging.scope.HistogramData
import com.fujimonitor.imaging.scope.ParadeData
import com.fujimonitor.imaging.scope.VectorscopeData
import com.fujimonitor.imaging.scope.WaveformData
import com.fujimonitor.monitor.overlay.GuideLayer
import com.fujimonitor.monitor.overlay.GuideStyle
import com.fujimonitor.monitor.overlay.Line
import com.fujimonitor.monitor.overlay.ToolId
import com.fujimonitor.monitor.overlay.ToolWindow
import com.fujimonitor.monitor.render.FrameGeometry
import com.fujimonitor.monitor.render.MonitorSurface
import com.fujimonitor.monitor.render.Rect
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val OVERLAY_IDLE_TIMEOUT_MS = 3_000L

/**
 * Full-screen monitor: the live feed fills the display, chrome floats over it, and every tool
 * reads the same shared processed frame. The bars are deliberately compact so a 360dp phone keeps
 * all critical controls reachable without covering the picture.
 */
@Composable
fun MonitorScreen(
    viewModel: MonitorViewModel,
    modifier: Modifier = Modifier,
    status: ConnectionState = ConnectionState.Disconnected,
    /** Phone-side capture actions; a no-op default keeps previews and tests camera-free. */
    capture: PreviewCaptureActions = PreviewCaptureActions.NoOp,
    onRetry: () -> Unit = {},
    onBackToSources: () -> Unit = {},
    /** Camera controls stay hidden until the Cam button is tapped. */
    cameraControls: (@Composable () -> Unit)? = null,
    /** True when no processed frame has arrived for long enough to indicate live-view loss. */
    frameStale: Boolean = false,
    /** Camera REC lives on the control channel, never in the phone-side recorder. */
    onCameraRecToggle: () -> Unit = {},
    /** False for HDMI/UVC sources, which have no camera control channel. */
    cameraControlsAvailable: Boolean = true,
    /** Test seam for the idle-hide timer; production uses [OVERLAY_IDLE_TIMEOUT_MS]. */
    overlayIdleTimeoutMs: Long = OVERLAY_IDLE_TIMEOUT_MS,
) {
    val uiState by viewModel.uiState.collectAsState()
    val processed by viewModel.frames.collectAsState(initial = null as ProcessedFrame?)
    val scopes by viewModel.scopes.collectAsState()
    val captureState by capture.state.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var viewport by remember { mutableStateOf(Size(1, 1)) }
    var showCameraControls by remember { mutableStateOf(false) }
    var overlaysVisible by remember { mutableStateOf(true) }
    var menuExpanded by remember { mutableStateOf(false) }
    var transientCaptureMessage by remember { mutableStateOf<String?>(null) }
    var interactionEpoch by remember { mutableIntStateOf(0) }

    fun noteInteraction() {
        interactionEpoch++
    }

    LaunchedEffect(overlaysVisible, showCameraControls, menuExpanded, interactionEpoch) {
        if (!overlaysVisible || showCameraControls || menuExpanded) return@LaunchedEffect
        delay(overlayIdleTimeoutMs)
        overlaysVisible = false
    }

    LaunchedEffect(captureState.error, captureState.status) {
        val status = captureState.status
        transientCaptureMessage = captureState.error ?: status
        if (captureState.error == null && status != null) {
            delay(3_000L)
            if (transientCaptureMessage == status) transientCaptureMessage = null
        }
    }

    // Display pixels are derived from the already-processed shared frame. This is only a cheap
    // copy into a PreviewFrame for the GL host, never a second RenderPipeline invocation.
    val displayFrames = remember(viewModel) {
        viewModel.frames.map { frame ->
            PreviewFrame(
                size = frame.scopeSource.size,
                pixels = frame.pixels,
                timestampUs = frame.scopeSource.timestampUs,
                frameRate = frame.scopeSource.frameRate,
            )
        }
    }

    val lutLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }
            if (text != null) viewModel.loadLut(text)
        }
    }

    MaterialTheme {
        Box(modifier = modifier.fillMaxSize().background(MonitorPalette.Background)) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { size ->
                        viewport = Size(size.width.coerceAtLeast(1), size.height.coerceAtLeast(1))
                    },
            ) {
                val frameSize = processed?.scopeSource?.size ?: Size(16, 9)
                val frameRect = FrameGeometry.fit(frameSize, viewport)

                // Sibling (not parent) of the windows: taps on a window never move the AF point.
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .semantics { testTag = MonitorTestTags.PREVIEW }
                        .pointerInput(frameSize, viewport, overlaysVisible) {
                            detectTapGestures(
                                onDoubleTap = {
                                    noteInteraction()
                                    overlaysVisible = !overlaysVisible
                                },
                                onTap = { tap ->
                                    noteInteraction()
                                    if (!overlaysVisible) overlaysVisible = true
                                    viewModel.onTap(tap, frameRect)
                                },
                            )
                        },
                ) {
                    MonitorSurface(displayFrames, Modifier.matchParentSize())
                }

                Box(Modifier.matchParentSize()) {
                    AfBox(
                        afPoint = uiState.afPoint,
                        frameRect = frameRect,
                        modifier = Modifier.matchParentSize(),
                    )
                    if (overlaysVisible) {
                        uiState.windows.values.filter { it.visible }.forEach { window ->
                            ToolWindow(
                                state = window,
                                title = window.id.name,
                                onMove = { x, y ->
                                    noteInteraction()
                                    viewModel.moveTool(window.id, x, y)
                                },
                                onResize = { width, height ->
                                    noteInteraction()
                                    viewModel.resizeTool(window.id, width, height)
                                },
                                onOpacityChange = {
                                    noteInteraction()
                                    viewModel.setToolOpacity(window.id, it)
                                },
                                onClose = {
                                    noteInteraction()
                                    viewModel.toggleTool(window.id)
                                },
                            ) {
                                ToolContent(
                                    id = window.id,
                                    frame = processed,
                                    scopes = scopes,
                                    state = uiState,
                                    frameRect = frameRect,
                                    viewport = viewport,
                                    viewModel = viewModel,
                                    onInteract = ::noteInteraction,
                                )
                            }
                        }
                    }
                }
            }

            if (overlaysVisible) {
                MonitorTopBar(
                    status = status,
                    timecode = uiState.timecode,
                    modifier = Modifier.align(Alignment.TopCenter),
                )

                MonitorBottomBar(
                    state = uiState,
                    quality = uiState.quality,
                    onQualityPicked = { preset ->
                        noteInteraction()
                        scope.launch { viewModel.setQuality(preset) }
                    },
                    onPickLut = {
                        noteInteraction()
                        lutLauncher.launch("*/*")
                    },
                    onToggleTool = {
                        noteInteraction()
                        viewModel.toggleTool(it)
                    },
                    onResetTimecode = {
                        noteInteraction()
                        viewModel.resetTimecode()
                    },
                    onToggleCameraControls = {
                        noteInteraction()
                        showCameraControls = !showCameraControls
                    },
                    onRetry = {
                        noteInteraction()
                        onRetry()
                    },
                    capture = MonitorCaptureControls(
                        state = captureState,
                        onToggleRecording = {
                            noteInteraction()
                            capture.toggleRecording(viewModel.cleanFrames)
                        },
                        onGrabStill = {
                            noteInteraction()
                            scope.launch { capture.grabStill(processed?.scopeSource) }
                        },
                    ),
                    onCameraRecToggle = {
                        noteInteraction()
                        onCameraRecToggle()
                    },
                    cameraControlsAvailable = cameraControlsAvailable,
                    onMenuExpandedChange = { expanded ->
                        if (expanded) noteInteraction()
                        menuExpanded = expanded
                    },
                    modifier = Modifier.align(Alignment.BottomCenter),
                )

                if (showCameraControls && cameraControls != null) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 8.dp)
                            .background(MonitorPalette.Panel, RoundedCornerShape(6.dp))
                            .border(1.dp, MonitorPalette.Border, RoundedCornerShape(6.dp))
                            .padding(8.dp),
                    ) {
                        cameraControls()
                    }
                }
            }

            val captureMessage = captureState.error ?: transientCaptureMessage
            if (captureMessage != null) {
                Text(
                    text = captureMessage,
                    color = if (captureState.error != null) MonitorPalette.Rec else MonitorPalette.Muted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 52.dp)
                        .background(MonitorPalette.Panel)
                        .semantics { testTag = MonitorTestTags.CAPTURE_STATUS },
                )
            }

            if (frameStale) {
                MonitorReconnectOverlay(
                    onRetry = onRetry,
                    onBackToSources = onBackToSources,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
        }
    }
}

/** Thin translucent status strip: connection state on the left, monospaced timecode on the right. */
@Composable
fun MonitorTopBar(
    status: ConnectionState,
    timecode: String,
    modifier: Modifier = Modifier,
) {
    val (label, color) = when (status) {
        ConnectionState.Connected -> "LIVE" to MonitorPalette.Live
        is ConnectionState.Error -> "ERROR" to MonitorPalette.Rec
        else -> "RECONNECT" to MonitorPalette.Wave
    }
    Row(
        modifier = modifier
            .semantics { testTag = MonitorTestTags.TOP_BAR }
            .fillMaxWidth()
            .background(MonitorPalette.Panel)
            .border(1.dp, MonitorPalette.Border)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = color,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
        )
        if (status is ConnectionState.Error) {
            Text(
                text = status.message,
                color = MonitorPalette.Text,
                fontSize = 10.sp,
                modifier = Modifier.padding(start = 8.dp).weight(1f),
            )
        } else {
            Spacer(Modifier.weight(1f))
        }
        Text(
            text = timecode,
            color = MonitorPalette.Text,
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
        )
    }
}

/** Callbacks for phone-side capture, kept separate from camera REC. */
data class MonitorCaptureControls(
    val state: CaptureUiState,
    val onToggleRecording: () -> Unit,
    val onGrabStill: () -> Unit,
)

/**
 * Horizontally scrollable icon strip. The first seven controls are fixed at 40dp so all of them
 * remain on screen at 360dp; less critical tools follow in the same strip.
 */
@Composable
fun MonitorBottomBar(
    state: MonitorUiState,
    quality: QualityPreset,
    onQualityPicked: (QualityPreset) -> Unit,
    onPickLut: () -> Unit,
    onToggleTool: (ToolId) -> Unit,
    onResetTimecode: () -> Unit,
    onToggleCameraControls: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    capture: MonitorCaptureControls? = null,
    onCameraRecToggle: () -> Unit = {},
    cameraControlsAvailable: Boolean = true,
    onMenuExpandedChange: (Boolean) -> Unit = {},
) {
    var qualityExpanded by remember { mutableStateOf(false) }
    var toolsExpanded by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .semantics { testTag = MonitorTestTags.BOTTOM_BAR }
            .fillMaxWidth()
            .background(MonitorPalette.Panel)
            .border(1.dp, MonitorPalette.Border),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 2.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (cameraControlsAvailable) {
                BarButton("Cam", MonitorTestTags.CAM, onToggleCameraControls)
                BarButton("Rec", MonitorTestTags.REC, onCameraRecToggle, MonitorPalette.Rec)
            }
            BarButton("Grab", MonitorTestTags.GRAB, { capture?.onGrabStill?.invoke() })
            Box {
                BarButton(
                    qualityLabel(quality),
                    MonitorTestTags.QUALITY,
                    {
                        qualityExpanded = true
                        onMenuExpandedChange(true)
                    },
                )
                DropdownMenu(
                    expanded = qualityExpanded,
                    onDismissRequest = {
                        qualityExpanded = false
                        onMenuExpandedChange(toolsExpanded)
                    },
                ) {
                    QualityPreset.entries.forEach { preset ->
                        DropdownMenuItem(
                            text = { Text(text = qualityLabel(preset)) },
                            onClick = {
                                qualityExpanded = false
                                onMenuExpandedChange(toolsExpanded)
                                onQualityPicked(preset)
                            },
                        )
                    }
                }
            }
            BarButton("TC", MonitorTestTags.RESET_TC, onResetTimecode)
            Box {
                BarButton(
                    "Tools",
                    MonitorTestTags.TOOLS,
                    {
                        toolsExpanded = true
                        onMenuExpandedChange(true)
                    },
                )
                DropdownMenu(
                    expanded = toolsExpanded,
                    onDismissRequest = {
                        toolsExpanded = false
                        onMenuExpandedChange(qualityExpanded)
                    },
                ) {
                    ToolId.entries.forEach { id ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = id.name,
                                    color = if (state.windows[id]?.visible == true) {
                                        MonitorPalette.Live
                                    } else {
                                        MonitorPalette.Text
                                    },
                                )
                            },
                            onClick = {
                                toolsExpanded = false
                                onMenuExpandedChange(qualityExpanded)
                                onToggleTool(id)
                            },
                        )
                    }
                }
            }
            BarButton("LUT", MonitorTestTags.LUT, onPickLut)
            BarButton("Retry", "retry-button", onRetry, MonitorPalette.Muted)
            capture?.let { controls ->
                BarButton(
                    label = "PRec",
                    tag = MonitorTestTags.PREVIEW_REC,
                    onClick = controls.onToggleRecording,
                    color = if (controls.state.recording) MonitorPalette.Rec else MonitorPalette.Muted,
                )
            }
            ToolId.entries.forEach { id ->
                BarButton(
                    label = id.name.take(4),
                    tag = "tool-${id.name.lowercase()}",
                    onClick = { onToggleTool(id) },
                    color = if (state.windows[id]?.visible == true) MonitorPalette.Live else MonitorPalette.Muted,
                )
            }
        }
    }
}

@Composable
private fun BarButton(
    label: String,
    tag: String,
    onClick: () -> Unit,
    color: Color = MonitorPalette.Text,
) {
    val shape = RoundedCornerShape(4.dp)
    Box(
        modifier = Modifier
            .width(40.dp)
            .height(40.dp)
            .background(MonitorPalette.Panel, shape)
            .border(1.dp, MonitorPalette.Border, shape)
            .clickable(onClick = onClick)
            .semantics {
                testTag = tag
                contentDescription = label
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label.uppercase(),
            color = color,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

/** Centred, unmissable prompt when the camera stops sending live frames. */
@Composable
private fun MonitorReconnectOverlay(
    onRetry: () -> Unit,
    onBackToSources: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .background(MonitorPalette.Panel, RoundedCornerShape(6.dp))
            .border(1.dp, MonitorPalette.Rec, RoundedCornerShape(6.dp))
            .semantics { testTag = MonitorTestTags.RECONNECT_OVERLAY }
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "Live view interrupted",
            color = MonitorPalette.Rec,
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = "No live view from camera. Check camera output and Wi-Fi connection.",
            color = MonitorPalette.Muted,
            fontSize = 10.sp,
            textAlign = TextAlign.Center,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onRetry) { Text("Reconnect") }
            Button(onClick = onBackToSources) { Text("Back to sources") }
        }
    }
}

/** Corners-only AF frame: it shows the last valid tap without covering the subject. */
@Composable
private fun AfBox(
    afPoint: Offset,
    frameRect: Rect,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier.semantics { testTag = MonitorTestTags.AF_BOX }) {
        val centerX = frameRect.left + (frameRect.right - frameRect.left) * afPoint.x
        val centerY = frameRect.top + (frameRect.bottom - frameRect.top) * afPoint.y
        val half = 28f
        val arm = 12f
        val color = MonitorPalette.Text
        val left = centerX - half
        val right = centerX + half
        val top = centerY - half
        val bottom = centerY + half
        drawLine(color, Offset(left, top), Offset(left + arm, top), 2f)
        drawLine(color, Offset(left, top), Offset(left, top + arm), 2f)
        drawLine(color, Offset(right, top), Offset(right - arm, top), 2f)
        drawLine(color, Offset(right, top), Offset(right, top + arm), 2f)
        drawLine(color, Offset(left, bottom), Offset(left + arm, bottom), 2f)
        drawLine(color, Offset(left, bottom), Offset(left, bottom - arm), 2f)
        drawLine(color, Offset(right, bottom), Offset(right - arm, bottom), 2f)
        drawLine(color, Offset(right, bottom), Offset(right, bottom - arm), 2f)
        // Small centre tick keeps the measured AF point legible inside the open corners.
        drawLine(color, Offset(centerX - 4f, centerY), Offset(centerX + 4f, centerY), 1f)
        drawLine(color, Offset(centerX, centerY - 4f), Offset(centerX, centerY + 4f), 1f)
    }
}

private fun qualityLabel(preset: QualityPreset): String = when (preset) {
    QualityPreset.LOW -> "Low"
    QualityPreset.MEDIUM -> "Medium"
    QualityPreset.HIGH -> "High"
}

@Composable
private fun ToolContent(
    id: ToolId,
    frame: ProcessedFrame?,
    scopes: ScopeSnapshot,
    state: MonitorUiState,
    frameRect: Rect,
    viewport: Size,
    viewModel: MonitorViewModel,
    onInteract: () -> Unit,
) {
    when (id) {
        // Scope math is done in the ViewModel on Dispatchers.Default; composition only draws
        // the snapshot for the visible window.
        ToolId.WAVEFORM -> scopes.waveform?.let { WaveformCanvas(it) }
        ToolId.HISTOGRAM -> scopes.histogram?.let { HistogramCanvas(it) }
        ToolId.PARADE -> scopes.parade?.let { ParadeCanvas(it) }
        ToolId.VECTORSCOPE -> scopes.vectorscope?.let { VectorscopeCanvas(it) }
        ToolId.FALSE_COLOR -> InfoPanel(
            if (state.showFalseColor) "False color ON" else "False color OFF",
        )
        ToolId.ZEBRA -> InfoPanel(
            if (state.showZebra) "Zebra ON" else "Zebra OFF",
        )
        ToolId.PEAKING -> InfoPanel(
            if (state.showPeaking) "Peaking ON" else "Peaking OFF",
        )
        ToolId.FOCUS_CHECK -> FocusCheck(frame, state.magnifierCrop, viewModel, onInteract)
        ToolId.GUIDES -> GuideCanvas(GuideLayer.lines(GuideStyle.THIRDS, frameRect), viewport)
        ToolId.GRID -> GuideCanvas(GuideLayer.lines(GuideStyle.GRID_4X4, frameRect), viewport)
        ToolId.LUT -> InfoPanel(state.activeLut?.let { "LUT ${it.size}³" } ?: "No .cube loaded")
        ToolId.TIMECODE -> InfoPanel(state.timecode)
    }
}

@Composable
private fun InfoPanel(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            text = text,
            color = Color.White,
            style = MaterialTheme.typography.labelSmall,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun WaveformCanvas(data: WaveformData) {
    Canvas(Modifier.fillMaxSize()) {
        val max = data.values.maxOrNull()?.coerceAtLeast(1) ?: 1
        for (column in 0 until data.columns) {
            val base = column * data.bins
            val topBin = (0 until data.bins).firstOrNull { data.values[base + it] > 0 } ?: data.bins - 1
            val alpha = 0.35f + 0.65f * data.values[base + topBin] / max
            val x = column.toFloat() / data.columns * size.width
            val y = (1f - topBin.toFloat() / data.bins) * size.height
            drawLine(
                color = Color(0xFF81C784).copy(alpha = alpha),
                start = Offset(x, y),
                end = Offset(x, (y + 2f).coerceAtMost(size.height)),
                strokeWidth = 1f,
            )
        }
    }
}

@Composable
private fun HistogramCanvas(data: HistogramData) {
    Canvas(Modifier.fillMaxSize()) {
        val max = (0 until data.bins).maxOf { bin ->
            maxOf(data.r[bin], data.g[bin], data.b[bin], data.luma[bin]).coerceAtLeast(1)
        }
        val barWidth = size.width / data.bins + 1f
        for (bin in 0 until data.bins) {
            val height = data.luma[bin].toFloat() / max * size.height
            drawRect(
                color = Color(0xFFE0E0E0),
                topLeft = Offset(bin.toFloat() / data.bins * size.width, size.height - height),
                size = androidx.compose.ui.geometry.Size(barWidth, height),
            )
        }
    }
}

@Composable
private fun ParadeCanvas(data: ParadeData) {
    Canvas(Modifier.fillMaxSize()) {
        val bandHeight = size.height / 3f
        val colors = listOf(Color(0xFFEF5350), Color(0xFF66BB6A), Color(0xFF42A5F5))
        listOf(data.r, data.g, data.b).forEachIndexed { channel, channelData ->
            for (column in 0 until data.columns) {
                val base = column * data.bins
                val topBin = (0 until data.bins).firstOrNull { channelData[base + it] > 0 }
                    ?: data.bins - 1
                val x = column.toFloat() / data.columns * size.width
                val y = bandHeight * channel +
                    (1f - topBin.toFloat() / data.bins) * bandHeight
                drawLine(
                    color = colors[channel],
                    start = Offset(x, y),
                    end = Offset(x, (y + 2f).coerceAtMost(size.height)),
                    strokeWidth = 1f,
                )
            }
        }
    }
}

@Composable
private fun VectorscopeCanvas(data: VectorscopeData) {
    Canvas(Modifier.fillMaxSize()) {
        val stepX = size.width / data.size
        val stepY = size.height / data.size
        val points = ArrayList<Offset>()
        for (y in 0 until data.size) {
            for (x in 0 until data.size) {
                if (data.bins[y * data.size + x] > 0) {
                    points.add(Offset((x + 0.5f) * stepX, (y + 0.5f) * stepY))
                }
            }
        }
        drawPoints(
            points = points,
            pointMode = PointMode.Points,
            color = MonitorPalette.Vector,
            strokeWidth = minOf(stepX, stepY).coerceAtLeast(1f),
        )
    }
}

@Composable
private fun GuideCanvas(lines: List<Line>, viewport: Size) {
    Canvas(Modifier.fillMaxSize()) {
        val scaleX = size.width / viewport.width
        val scaleY = size.height / viewport.height
        lines.forEach { line ->
            drawLine(
                color = Color(0xFFFFD54F),
                start = Offset(line.start.x * scaleX, line.start.y * scaleY),
                end = Offset(line.end.x * scaleX, line.end.y * scaleY),
                strokeWidth = 1.5f,
            )
        }
    }
}

/**
 * Focus-check magnifier: a 25% crop of the clean frame, centred on the ViewModel's normalized
 * crop offset. Dragging it changes only that offset — no AF command is sent.
 */
@Composable
private fun FocusCheck(
    frame: ProcessedFrame?,
    crop: Offset,
    viewModel: MonitorViewModel,
    onInteract: () -> Unit,
) {
    val currentCrop by rememberUpdatedState(crop)
    var image by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(frame?.scopeSource, crop) {
        image = magnifiedCropAsync(frame?.scopeSource, crop)
    }
    var windowWidth by remember { mutableIntStateOf(1) }
    var windowHeight by remember { mutableIntStateOf(1) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { size ->
                windowWidth = size.width.coerceAtLeast(1)
                windowHeight = size.height.coerceAtLeast(1)
            }
            .pointerInput(windowWidth, windowHeight) {
                detectDragGestures { _, amount ->
                    onInteract()
                    viewModel.moveMagnifierCrop(
                        Offset(
                            x = (currentCrop.x + amount.x / windowWidth).coerceIn(0f, 1f),
                            y = (currentCrop.y + amount.y / windowHeight).coerceIn(0f, 1f),
                        ),
                    )
                }
            },
    ) {
        image?.let { bitmap ->
            Canvas(Modifier.fillMaxSize()) {
                drawImage(
                    image = bitmap,
                    dstSize = IntSize(size.width.toInt().coerceAtLeast(1), size.height.toInt().coerceAtLeast(1)),
                )
                val cx = size.width / 2f
                val cy = size.height / 2f
                val arm = 12f
                drawLine(
                    MonitorPalette.Live,
                    Offset(cx - arm, cy),
                    Offset(cx + arm, cy),
                    1f,
                )
                drawLine(
                    MonitorPalette.Live,
                    Offset(cx, cy - arm),
                    Offset(cx, cy + arm),
                    1f,
                )
            }
        }
    }
}

/**
 * Copies the magnifier pixels off Main. The pixel loop and `Bitmap` allocation can be costly on
 * a 4K preview, so composition only consumes the resulting [ImageBitmap].
 */
internal suspend fun magnifiedCropAsync(
    frame: PreviewFrame?,
    crop: Offset,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
): ImageBitmap? = if (frame == null) {
    null
} else {
    withContext(dispatcher) { magnifiedCrop(frame, crop) }
}

private fun magnifiedCrop(frame: PreviewFrame?, crop: Offset): ImageBitmap? {
    if (frame == null) return null
    val sourceWidth = frame.size.width
    val sourceHeight = frame.size.height
    val cropWidth = (sourceWidth * 0.25f).toInt().coerceAtLeast(1).coerceAtMost(sourceWidth)
    val cropHeight = (sourceHeight * 0.25f).toInt().coerceAtLeast(1).coerceAtMost(sourceHeight)
    val left = (crop.x * (sourceWidth - cropWidth)).toInt().coerceIn(0, sourceWidth - cropWidth)
    val top = (crop.y * (sourceHeight - cropHeight)).toInt().coerceIn(0, sourceHeight - cropHeight)
    val pixels = IntArray(cropWidth * cropHeight)
    for (row in 0 until cropHeight) {
        System.arraycopy(
            frame.pixels,
            (top + row) * sourceWidth + left,
            pixels,
            row * cropWidth,
            cropWidth,
        )
    }
    return Bitmap.createBitmap(pixels, cropWidth, cropHeight, Bitmap.Config.ARGB_8888).asImageBitmap()
}
