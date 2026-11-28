package com.fujimonitor.app.monitor

import androidx.compose.ui.geometry.Offset
import com.fujimonitor.core.CameraCommand
import com.fujimonitor.core.demo.DemoSource
import com.fujimonitor.monitor.overlay.InMemoryOverlayLayoutDelegate
import com.fujimonitor.monitor.overlay.OverlayLayoutStore
import com.fujimonitor.monitor.overlay.ToolId
import com.fujimonitor.monitor.render.Rect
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
class MonitorViewModelTest {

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
    fun toggles_window_and_persists_layout() = runTest {
        val vm = MonitorViewModel(DemoSource(25), OverlayLayoutStore())
        assertFalse(vm.uiState.value.windows[ToolId.WAVEFORM]!!.visible)
        vm.toggleTool(ToolId.WAVEFORM)
        assertTrue(vm.uiState.value.windows[ToolId.WAVEFORM]!!.visible)
        vm.moveTool(ToolId.WAVEFORM, 0.7f, 0.2f)
        assertEquals(0.7f, OverlayLayoutStore().load()[ToolId.WAVEFORM]!!.x)
    }

    @Test
    fun tap_sets_af_point_from_frame_coordinates() = runTest {
        val source = DemoSource(25)
        val vm = MonitorViewModel(source, OverlayLayoutStore())
        vm.onTap(Offset(500f, 400f), Rect(0f, 100f, 1000f, 700f))
        assertEquals(CameraCommand.SetAFPoint(0.5f, 0.5f), source.commands.last())
    }

    @Test
    fun dragging_magnifier_moves_crop_without_changing_af() = runTest {
        val source = DemoSource(25)
        val vm = MonitorViewModel(source, OverlayLayoutStore())
        vm.onTap(Offset(500f, 400f), Rect(0f, 100f, 1000f, 700f))
        val before = source.commands.size
        vm.moveMagnifierCrop(Offset(0.2f, 0.3f))
        assertEquals(before, source.commands.size)
    }
}
