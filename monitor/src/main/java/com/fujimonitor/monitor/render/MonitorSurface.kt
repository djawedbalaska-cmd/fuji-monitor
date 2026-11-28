package com.fujimonitor.monitor.render

import android.opengl.GLSurfaceView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.fujimonitor.core.PreviewFrame
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn

/**
 * Compose host for the GL preview.
 *
 * The composable subscribes directly to the shared decoded-frame flow; there is no second decode
 * loop here. Frame collection and hand-off run on [Dispatchers.Default], while the actual texture
 * upload and draw happen on `GLSurfaceView`'s GL thread.
 */
@Composable
fun MonitorSurface(
    frames: Flow<PreviewFrame>,
    modifier: Modifier = Modifier,
) {
    val renderer = remember { GlFrameRenderer() }

    AndroidView(
        factory = { context ->
            GLSurfaceView(context).apply {
                setEGLContextClientVersion(2)
                setRenderer(renderer)
                renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
                renderer.attach(this)
            }
        },
        modifier = modifier,
        onRelease = {
            renderer.release()
        },
    )

    LaunchedEffect(frames, renderer) {
        frames
            .flowOn(Dispatchers.Default)
            .collect { frame -> renderer.render(frame) }
    }
}
