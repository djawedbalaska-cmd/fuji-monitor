package com.fujimonitor.app.monitor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.fujimonitor.app.ui.MonitorTestTags
import com.fujimonitor.core.CameraCommand
import com.fujimonitor.core.demo.DemoSource
import com.fujimonitor.monitor.overlay.OverlayLayoutStore
import com.fujimonitor.monitor.render.Rect
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class MonitorGestureTest {

    @get:Rule
    val compose = createComposeRule()

    private val frameRect = Rect(100f, 100f, 500f, 400f)

    @Test
    fun letterbox_tap_sends_no_af_command() = runTest(UnconfinedTestDispatcher()) {
        val source = DemoSource(25)
        val viewModel = MonitorViewModel(source, OverlayLayoutStore())

        viewModel.onTap(Offset(-10f, 100f), frameRect)
        runCurrent()

        assertTrue(source.commands.isEmpty())
    }

    @Test
    fun inside_tap_sends_one_af_command() = runTest(UnconfinedTestDispatcher()) {
        val source = DemoSource(25)
        val viewModel = MonitorViewModel(source, OverlayLayoutStore())

        viewModel.onTap(Offset(200f, 200f), frameRect)
        runCurrent()

        assertEquals(1, source.commands.size)
        val command = source.commands.single() as CameraCommand.SetAFPoint
        assertTrue(command.x in 0f..1f)
        assertTrue(command.y in 0f..1f)
    }

    @Test
    fun magnifier_drag_sends_no_af_command() = runTest(UnconfinedTestDispatcher()) {
        val source = DemoSource(25)
        val viewModel = MonitorViewModel(source, OverlayLayoutStore())

        viewModel.moveMagnifierCrop(Offset(0.4f, 0.6f))

        assertEquals(Offset(0.4f, 0.6f), viewModel.uiState.value.magnifierCrop)
        assertTrue(source.commands.isEmpty())
    }

    @Test
    fun af_box_is_displayed_in_full_screen_preview() {
        val viewModel = MonitorViewModel(DemoSource(25), OverlayLayoutStore())
        compose.setContent {
            MaterialTheme {
                Box(Modifier.width(360.dp)) {
                    MonitorScreen(viewModel = viewModel)
                }
            }
        }

        compose.onNodeWithTag(MonitorTestTags.AF_BOX).assertIsDisplayed()
    }
}
