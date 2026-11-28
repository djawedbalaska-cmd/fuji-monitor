package com.fujimonitor.app.monitor

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.fujimonitor.app.session.CaptureUiState
import com.fujimonitor.app.session.PreviewCaptureActions
import com.fujimonitor.core.PreviewFrame
import com.fujimonitor.core.QualityPreset
import com.fujimonitor.core.Size
import com.fujimonitor.imaging.pipeline.ProcessedFrame
import com.fujimonitor.imaging.scope.HistogramData
import com.fujimonitor.imaging.scope.ParadeData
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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Full monitor screen: GL preview, tool picker, `.cube` loader and one floating window per
 * visible tool. Every window reads the same shared processed frame; no tool reprocesses pixels.
 */
@Composable
fun MonitorScreen(
    viewModel: MonitorViewModel,
    modifier: Modifier = Modifier,
    /** Optional session controls (connection state, reconnect, other session actions). */
    trailingControls: (@Composable () -> Unit)? = null,
    /** Phone-side capture actions; a no-op default keeps previews and tests camera-free. */
    capture: PreviewCaptureActions = PreviewCaptureActions.NoOp,
) {
    val uiState by viewModel.uiState.collectAsState()
    val processed by viewModel.frames.collectAsState(initial = null as ProcessedFrame?)
    val scopes by viewModel.scopes.collectAsState()
    val captureState by capture.state.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var viewport by remember { mutableStateOf(Size(1, 1)) }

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
        Column(modifier = modifier.fillMaxSize().background(Color.Black)) {
            MonitorToolBar(
                state = uiState,
                quality = uiState.quality,
                onQualityPicked = { preset ->
                    scope.launch { viewModel.setQuality(preset) }
                },
                onPickLut = { lutLauncher.launch("*/*") },
                onToggleTool = { viewModel.toggleTool(it) },
                onResetTimecode = viewModel::resetTimecode,
                capture = MonitorCaptureControls(
                    state = captureState,
                    onToggleRecording = { capture.toggleRecording(viewModel.cleanFrames) },
                    onGrabStill = {
                        scope.launch { capture.grabStill(processed?.scopeSource) }
                    },
                ),
                trailingControls = trailingControls,
            )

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
                        .pointerInput(frameSize, viewport) {
                            detectTapGestures { tap -> viewModel.onTap(tap, frameRect) }
                        },
                ) {
                    MonitorSurface(displayFrames, Modifier.matchParentSize())
                }

                Box(Modifier.matchParentSize()) {
                    uiState.windows.values.filter { it.visible }.forEach { window ->
                        ToolWindow(
                            state = window,
                            title = window.id.name,
                            onMove = { x, y -> viewModel.moveTool(window.id, x, y) },
                            onResize = { width, height -> viewModel.resizeTool(window.id, width, height) },
                            onOpacityChange = { viewModel.setToolOpacity(window.id, it) },
                            onClose = { viewModel.toggleTool(window.id) },
                        ) {
                            ToolContent(
                                id = window.id,
                                frame = processed,
                                scopes = scopes,
                                state = uiState,
                                frameRect = frameRect,
                                viewport = viewport,
                                viewModel = viewModel,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Toolbar callbacks for phone-side capture, kept separate from camera REC. */
internal data class MonitorCaptureControls(
    val state: CaptureUiState,
    val onToggleRecording: () -> Unit,
    val onGrabStill: () -> Unit,
)

@Composable
internal fun MonitorToolBar(
    state: MonitorUiState,
    quality: QualityPreset,
    onQualityPicked: (QualityPreset) -> Unit,
    onPickLut: () -> Unit,
    onToggleTool: (ToolId) -> Unit,
    onResetTimecode: () -> Unit,
    capture: MonitorCaptureControls? = null,
    trailingControls: (@Composable () -> Unit)? = null,
) {
    var qualityExpanded by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF181C20))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Button(onClick = onPickLut) { Text(text = "Load .cube") }
        Box {
            Button(onClick = { qualityExpanded = true }) {
                Text(text = "Quality: ${quality.label()}")
            }
            DropdownMenu(
                expanded = qualityExpanded,
                onDismissRequest = { qualityExpanded = false },
            ) {
                QualityPreset.entries.forEach { preset ->
                    DropdownMenuItem(
                        text = { Text(text = preset.label()) },
                        onClick = {
                            qualityExpanded = false
                            onQualityPicked(preset)
                        },
                    )
                }
            }
        }
        Button(onClick = onResetTimecode) { Text(text = "Reset TC") }
        if (capture != null) {
            Button(onClick = capture.onToggleRecording) {
                Text(text = if (capture.state.recording) "Stop preview" else "Rec preview")
            }
            Button(onClick = capture.onGrabStill) { Text(text = "Grab still") }
            capture.state.error?.let { message ->
                Text(text = message, color = Color(0xFFFF8A80), style = MaterialTheme.typography.labelSmall)
            } ?: capture.state.status?.let { message ->
                Text(text = message, color = Color(0xFFB0BEC5), style = MaterialTheme.typography.labelSmall)
            }
        }
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
        ) {
            ToolId.entries.forEach { id ->
                FilterChip(
                    selected = state.windows[id]?.visible ?: false,
                    onClick = { onToggleTool(id) },
                    label = {
                        Text(
                            text = id.name,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    },
                    modifier = Modifier.padding(end = 4.dp),
                )
            }
        }
        Text(
            text = state.timecode,
            color = Color.White,
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.labelMedium,
        )
        if (trailingControls != null) {
            Row(verticalAlignment = Alignment.CenterVertically) { trailingControls() }
        }
    }
}

private fun QualityPreset.label(): String = when (this) {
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
) {
    when (id) {
        // Scope math is done in the ViewModel on Dispatchers.Default; composition only draws
        // the snapshot for the visible window.
        ToolId.WAVEFORM -> scopes.waveform?.let { WaveformCanvas(it) }
        ToolId.HISTOGRAM -> scopes.histogram?.let { HistogramCanvas(it) }
        ToolId.PARADE -> scopes.parade?.let { ParadeCanvas(it) }
        ToolId.FALSE_COLOR -> InfoPanel(
            if (state.showFalseColor) "False color ON" else "False color OFF",
        )
        ToolId.ZEBRA -> InfoPanel(
            if (state.showZebra) "Zebra ON" else "Zebra OFF",
        )
        ToolId.PEAKING -> InfoPanel(
            if (state.showPeaking) "Peaking ON" else "Peaking OFF",
        )
        ToolId.FOCUS_CHECK -> FocusCheck(frame, state.magnifierCrop, viewModel)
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
