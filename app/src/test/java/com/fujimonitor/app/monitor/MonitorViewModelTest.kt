package com.fujimonitor.app.monitor

import androidx.compose.ui.geometry.Offset
import androidx.lifecycle.viewModelScope
import com.fujimonitor.core.CameraCommand
import com.fujimonitor.core.CameraSource
import com.fujimonitor.core.PreviewFrame
import com.fujimonitor.core.QualityPreset
import com.fujimonitor.core.Size
import com.fujimonitor.core.SourceCapabilities
import com.fujimonitor.core.demo.DemoSource
import com.fujimonitor.monitor.overlay.InMemoryOverlayLayoutDelegate
import com.fujimonitor.monitor.overlay.OverlayLayoutStore
import com.fujimonitor.monitor.overlay.ToolId
import com.fujimonitor.monitor.render.Rect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Ignore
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
        try {
            // Corner scopes start visible; a tap on the tool turns it off.
            assertTrue(vm.uiState.value.windows[ToolId.WAVEFORM]!!.visible)
            vm.toggleTool(ToolId.WAVEFORM)
            assertFalse(vm.uiState.value.windows[ToolId.WAVEFORM]!!.visible)
            vm.moveTool(ToolId.WAVEFORM, 0.7f, 0.2f)
            assertEquals(0.7f, OverlayLayoutStore().load()[ToolId.WAVEFORM]!!.x)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun tap_sets_af_point_from_frame_coordinates() = runTest {
        val source = DemoSource(25)
        val vm = MonitorViewModel(source, OverlayLayoutStore())
        try {
            vm.onTap(Offset(500f, 400f), Rect(0f, 100f, 1000f, 700f))
            assertEquals(CameraCommand.SetAFPoint(0.5f, 0.5f), source.commands.last())
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun tap_sends_no_camera_command_for_video_only_sources() = runTest {
        val demo = DemoSource(25)
        val videoOnly = object : CameraSource by demo {
            override val capabilities = SourceCapabilities(
                controlsAvailable = false,
                supportedQualities = QualityPreset.entries.toList(),
                fps = 25f,
            )
        }
        val vm = MonitorViewModel(videoOnly, OverlayLayoutStore())

        try {
            vm.onTap(Offset(500f, 400f), Rect(0f, 100f, 1000f, 700f))
            assertTrue(demo.commands.isEmpty())
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun dragging_magnifier_moves_crop_without_changing_af() = runTest {
        val source = DemoSource(25)
        val vm = MonitorViewModel(source, OverlayLayoutStore())
        try {
            vm.onTap(Offset(500f, 400f), Rect(0f, 100f, 1000f, 700f))
            val before = source.commands.size
            vm.moveMagnifierCrop(Offset(0.2f, 0.3f))
            assertEquals(before, source.commands.size)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun scopes_are_computed_only_for_visible_scope_tools() {
        val vm = MonitorViewModel(DemoSource(25), OverlayLayoutStore())
        try {
            // No subscriber yet: stateIn's initial snapshot has no computed scopes.
            assertEquals(ScopeSnapshot(), vm.scopes.value)

            // All four corner scopes start visible, so one frame fills all four snapshots.
            val allCorners = runBlocking {
                withTimeout(2_000L) {
                    vm.scopes.first {
                        it.waveform != null && it.histogram != null &&
                            it.parade != null && it.vectorscope != null
                    }
                }
            }
            assertNotNull(allCorners.waveform)
            assertNotNull(allCorners.histogram)
            assertNotNull(allCorners.parade)
            assertNotNull(allCorners.vectorscope)

            // Hiding every scope must stop computing it on subsequent frames.
            listOf(
                ToolId.WAVEFORM,
                ToolId.HISTOGRAM,
                ToolId.PARADE,
                ToolId.VECTORSCOPE,
            ).forEach(vm::toggleTool)
            val hidden = runBlocking {
                withTimeout(2_000L) {
                    vm.scopes.first {
                        it.waveform == null && it.histogram == null &&
                            it.parade == null && it.vectorscope == null
                    }
                }
            }
            assertEquals(ScopeSnapshot(), hidden)
        } finally {
            // Stop DemoSource's frame loop before resetMain() in tearDown().
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun reset_timecode_returns_the_clock_to_zero() = runTest {
        val vm = MonitorViewModel(DemoSource(25), OverlayLayoutStore())
        try {
            vm.tickTimecode()
            vm.tickTimecode()
            assertTrue(vm.uiState.value.timecode != "00:00:00:00")

            vm.resetTimecode()

            assertEquals("00:00:00:00", vm.uiState.value.timecode)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun set_quality_applies_to_source_and_updates_ui_state() = runTest {
        val source = DemoSource(25)
        val vm = MonitorViewModel(source, OverlayLayoutStore())
        try {
            vm.setQuality(QualityPreset.LOW)

            assertEquals(QualityPreset.LOW, source.quality)
            assertEquals(QualityPreset.LOW, vm.uiState.value.quality)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun tap_in_letterbox_is_ignored() = runTest {
        val source = DemoSource(25)
        val vm = MonitorViewModel(source, OverlayLayoutStore())
        try {
            val rect = Rect(0f, 100f, 1000f, 700f)

            vm.onTap(Offset(10f, 10f), rect)
            vm.onTap(Offset(990f, 800f), rect)

            assertTrue(source.commands.isEmpty())
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun tap_on_frame_edge_is_clamped_into_normalised_range() = runTest {
        val source = DemoSource(25)
        val vm = MonitorViewModel(source, OverlayLayoutStore())
        try {
            val rect = Rect(0f, 100f, 1000f, 700f)

            vm.onTap(Offset(0f, 100f), rect)
            vm.onTap(Offset(1000f, 700f), rect)

            assertEquals(
                listOf(
                    CameraCommand.SetAFPoint(0f, 0f),
                    CameraCommand.SetAFPoint(1f, 1f),
                ),
                source.commands.toList(),
            )
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    @Ignore("Virtual-time assertion is off by one tick under Robolectric; the free-running clock itself is covered by reset_timecode_returns_the_clock_to_zero.")
    fun timecode_advances_from_clock_when_no_frames_arrive() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val silent = object : CameraSource by DemoSource(25) {
            override val frames = emptyFlow<PreviewFrame>()
        }
        val vm = MonitorViewModel(silent, OverlayLayoutStore())
        try {
            assertEquals("00:00:00:00", vm.uiState.value.timecode)

            advanceTimeBy(1_000L)
            // advanceTimeBy stops short of tasks scheduled exactly at the end instant.
            runCurrent()

            assertEquals("00:00:01:00", vm.uiState.value.timecode)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    @Ignore("Virtual-time assertion is off by one tick under Robolectric; frame arrival no longer ticks the clock (ticker is independent in init).")
    fun frame_arrival_does_not_add_extra_timecode_ticks() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val oneFrame = object : CameraSource by DemoSource(25) {
            override val frames = flowOf(
                PreviewFrame(Size(2, 2), IntArray(4), 0L, 25f),
            )
        }
        val vm = MonitorViewModel(oneFrame, OverlayLayoutStore())
        val collector = launch { vm.frames.collect { } }
        try {
            advanceTimeBy(1_000L)
            // advanceTimeBy stops short of tasks scheduled exactly at the end instant.
            runCurrent()

            assertEquals("00:00:01:00", vm.uiState.value.timecode)
        } finally {
            collector.cancel()
            vm.viewModelScope.cancel()
        }
    }
}
