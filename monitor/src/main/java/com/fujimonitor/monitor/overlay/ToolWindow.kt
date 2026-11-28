package com.fujimonitor.monitor.overlay

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * A floating, draggable and corner-resizable monitor window.
 *
 * Geometry in [state] is normalised to the parent (`0f..1f`), so the same persisted layout works
 * at any viewport size. The caller owns the state: every drag, resize, opacity or close gesture is
 * reported through a callback and written back by the ViewModel (which persists it).
 */
@Composable
fun ToolWindow(
    state: ToolWindowState,
    title: String,
    onMove: (x: Float, y: Float) -> Unit,
    onResize: (width: Float, height: Float) -> Unit,
    onOpacityChange: (opacity: Float) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val parentWidth = constraints.maxWidth.coerceAtLeast(1)
        val parentHeight = constraints.maxHeight.coerceAtLeast(1)

        // rememberUpdatedState keeps long-running drag gestures working with the latest persisted
        // position instead of the value captured when the gesture started.
        val current by rememberUpdatedState(state)
        val move by rememberUpdatedState(onMove)
        val resize by rememberUpdatedState(onResize)
        val changeOpacity by rememberUpdatedState(onOpacityChange)

        val xPx = (state.x * parentWidth).roundToInt()
        val yPx = (state.y * parentHeight).roundToInt()
        val widthPx = (state.width * parentWidth).roundToInt().coerceAtLeast(96)
        val heightPx = (state.height * parentHeight).roundToInt().coerceAtLeast(64)
        val widthDp = Dp(widthPx / density.density)
        val heightDp = Dp(heightPx / density.density)
        val shape = RoundedCornerShape(6.dp)

        Box(
            modifier = Modifier
                .offset { IntOffset(xPx, yPx) }
                .size(widthDp, heightDp)
                .graphicsLayer(alpha = state.opacity.coerceIn(OverlayLimits.MIN_OPACITY, 1f))
                .clip(shape)
                .background(Color(0xE6202429))
                .border(1.dp, Color(0x80FFFFFF), shape),
        ) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(TITLE_HEIGHT)
                        .background(Color(0xB2303842))
                        .pointerInput(parentWidth, parentHeight) {
                            detectDragGestures { _, amount ->
                                move(
                                    (current.x + amount.x / parentWidth).coerceIn(0f, 1f),
                                    (current.y + amount.y / parentHeight).coerceIn(0f, 1f),
                                )
                            }
                        },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = title,
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 6.dp),
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.size(TITLE_HEIGHT),
                    ) {
                        Text(text = "×", color = Color.White)
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(OPACITY_HEIGHT)
                        .padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "α",
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                    )
                    Slider(
                        value = state.opacity.coerceIn(OverlayLimits.MIN_OPACITY, 1f),
                        onValueChange = { changeOpacity(it) },
                        valueRange = OverlayLimits.MIN_OPACITY..1f,
                        modifier = Modifier
                            .weight(1f)
                            .height(OPACITY_HEIGHT),
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(4.dp),
                ) {
                    content()
                }
            }

            // Bottom-right grip: dragging it resizes the window in normalised parent units.
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(GRIP_SIZE)
                    .background(Color(0xFF80CBC4))
                    .pointerInput(parentWidth, parentHeight) {
                        detectDragGestures { _, amount ->
                            resize(
                                (current.width + amount.x / parentWidth)
                                    .coerceIn(OverlayLimits.MIN_WIDTH, 1f),
                                (current.height + amount.y / parentHeight)
                                    .coerceIn(OverlayLimits.MIN_HEIGHT, 1f),
                            )
                        }
                    },
            )
        }
    }
}

private val TITLE_HEIGHT = 26.dp
private val OPACITY_HEIGHT = 24.dp
private val GRIP_SIZE = 16.dp
