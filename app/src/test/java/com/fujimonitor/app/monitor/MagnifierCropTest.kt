package com.fujimonitor.app.monitor

import androidx.compose.ui.geometry.Offset
import com.fujimonitor.core.PreviewFrame
import com.fujimonitor.core.Size
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [30])
class MagnifierCropTest {

    @Test
    fun crop_copy_runs_on_the_supplied_dispatcher() = runTest {
        val dispatchedOn = mutableListOf<String>()
        val recordingDispatcher = object : kotlinx.coroutines.CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                dispatchedOn += Thread.currentThread().name
                block.run()
            }
        }

        val bitmap = magnifiedCropAsync(frame(), Offset.Zero, recordingDispatcher)

        assertNotNull(bitmap)
        assertEquals(listOf(Thread.currentThread().name), dispatchedOn)
    }

    @Test
    fun crop_copy_uses_the_established_quarter_frame_crop() = runTest {
        val bitmap = magnifiedCropAsync(frame(), Offset.Zero, Dispatchers.Default)

        assertNotNull(bitmap)
        // magnifiedCrop has always taken a 25% crop; a 4x4 frame yields 1x1 pixels.
        assertEquals(1, bitmap!!.width)
        assertEquals(1, bitmap.height)
    }

    private fun frame() = PreviewFrame(
        size = Size(4, 4),
        pixels = IntArray(16) { it },
        timestampUs = 0L,
        frameRate = 25f,
    )
}
