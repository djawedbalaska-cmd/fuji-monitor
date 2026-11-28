package com.fujimonitor.app.session

import com.fujimonitor.app.control.ControlViewModel
import com.fujimonitor.core.CameraSource
import com.fujimonitor.core.SourceType
import com.fujimonitor.core.demo.DemoSource
import com.fujimonitor.core.uvc.UsbPermissionRequester
import com.fujimonitor.core.uvc.UvcSource
import com.fujimonitor.monitor.overlay.InMemoryOverlayLayoutDelegate
import com.fujimonitor.monitor.overlay.OverlayLayoutStore
import com.fujimonitor.monitor.overlay.ToolId
import com.fujimonitor.monitor.overlay.ToolWindowState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SourceSwitcherTest {

    @Before
    fun setUp() {
        InMemoryOverlayLayoutDelegate.ProcessWide.clear()
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun switching_source_preserves_tool_layout() = runTest {
        val store = OverlayLayoutStore()
        store.save(mapOf(ToolId.WAVEFORM to ToolWindowState(ToolId.WAVEFORM, true, 0.2f, 0.3f, 0.4f, 0.5f)))
        val switcher = SourceSwitcher(store)
        switcher.switch(DemoSource(25))
        switcher.switch(UvcSource(UsbPermissionRequester()))
        assertEquals(0.2f, store.load()[ToolId.WAVEFORM]!!.x)
        assertEquals(SourceType.UVC, switcher.source.value.type)
    }

    @Test
    fun switch_disconnects_previous_source() = runTest {
        val switcher = SourceSwitcher(OverlayLayoutStore(), UnconfinedTestDispatcher(testScheduler))
        val first = RecordingSource(SourceType.DEMO)
        val second = RecordingSource(SourceType.UVC)

        switcher.switch(first)
        assertEquals(0, first.disconnectCount)

        switcher.switch(second)

        assertEquals(1, first.disconnectCount)
        assertEquals(0, second.disconnectCount)
        assertEquals(SourceType.UVC, switcher.source.value.type)
    }

    @Test
    fun overlay_layout_survives_two_switches_through_the_single_store() = runTest {
        val store = OverlayLayoutStore()
        val switcher = SourceSwitcher(store, UnconfinedTestDispatcher(testScheduler))
        store.save(
            mapOf(
                ToolId.ZEBRA to ToolWindowState(ToolId.ZEBRA, true, 0.11f, 0.22f, 0.33f, 0.44f),
            ),
        )

        switcher.switch(RecordingSource(SourceType.DEMO))
        switcher.switch(RecordingSource(SourceType.UVC))

        val restored = store.load()[ToolId.ZEBRA]!!
        assertEquals(0.11f, restored.x)
        assertEquals(0.22f, restored.y)
        assertEquals(0.33f, restored.width)
        assertEquals(0.44f, restored.height)
        assertTrue(restored.visible)
        assertEquals(SourceType.UVC, switcher.source.value.type)
    }

    @Test
    fun close_cancels_deferred_disconnect_work() = runTest {
        val switcher = SourceSwitcher(OverlayLayoutStore(), UnconfinedTestDispatcher(testScheduler))
        val first = RecordingSource(SourceType.DEMO)

        switcher.switch(first)
        switcher.close()
        switcher.switch(RecordingSource(SourceType.UVC))

        assertEquals(0, first.disconnectCount)
        assertEquals(SourceType.UVC, switcher.source.value.type)
    }

    @Test
    fun controls_available_flag_follows_the_active_source() = runTest {
        val switcher = SourceSwitcher(OverlayLayoutStore(), UnconfinedTestDispatcher(testScheduler))

        switcher.switch(UvcSource(UsbPermissionRequester()))
        val uvcControls = ControlViewModel(switcher.source.value)
        assertFalse(uvcControls.controlsAvailable)
        uvcControls.dispose()

        switcher.switch(DemoSource(25))
        val demoControls = ControlViewModel(switcher.source.value)
        assertTrue(demoControls.controlsAvailable)
        demoControls.dispose()
    }

    private class RecordingSource(override val type: SourceType) :
        CameraSource by DemoSource(25) {
        var disconnectCount: Int = 0
            private set

        override fun disconnect() {
            disconnectCount++
        }
    }
}
