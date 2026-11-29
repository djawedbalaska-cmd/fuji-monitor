package com.fujimonitor.app.monitor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.fujimonitor.app.ui.MonitorTestTags
import com.fujimonitor.core.ConnectionState
import com.fujimonitor.core.QualityPreset
import com.fujimonitor.core.demo.DemoSource
import com.fujimonitor.monitor.overlay.OverlayLayoutStore
import kotlinx.coroutines.flow.emptyFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MonitorToolBarTest {

    @get:Rule
    val compose = createComposeRule()

    private fun state() = MonitorUiState(
        frames = emptyFlow(),
        windows = emptyMap(),
        timecode = "01:02:14:07",
        activeLut = null,
        showZebra = false,
        showPeaking = false,
        showFalseColor = false,
    )

    @Test
    fun bottom_bar_keeps_critical_controls_reachable_at_360dp() {
        var camTaps = 0
        compose.setContent {
            MaterialTheme {
                Box(Modifier.width(360.dp)) {
                    MonitorBottomBar(
                        state = state(),
                        quality = QualityPreset.HIGH,
                        onQualityPicked = {},
                        onPickLut = {},
                        onToggleTool = {},
                        onResetTimecode = {},
                        onToggleCameraControls = { camTaps++ },
                        onRetry = {},
                    )
                }
            }
        }

        listOf(
            MonitorTestTags.CAM,
            MonitorTestTags.REC,
            MonitorTestTags.GRAB,
            MonitorTestTags.QUALITY,
            MonitorTestTags.RESET_TC,
            MonitorTestTags.TOOLS,
            MonitorTestTags.LUT,
        ).forEach { compose.onNodeWithTag(it).assertIsDisplayed() }

        compose.onNodeWithTag(MonitorTestTags.CAM).performClick()
        assertEquals(1, camTaps)
    }

    @Test
    fun top_bar_shows_status_and_timecode() {
        val message = "Camera Wi-Fi is not the active network; join the camera AP manually"
        compose.setContent {
            MaterialTheme {
                MonitorTopBar(status = ConnectionState.Error(message), timecode = "01:02:14:07")
            }
        }

        compose.onNodeWithText(message).assertIsDisplayed()
        compose.onNodeWithText("01:02:14:07").assertIsDisplayed()
    }

    @Test
    fun camera_controls_are_hidden_until_cam_tapped() {
        val viewModel = MonitorViewModel(DemoSource(25), OverlayLayoutStore())
        compose.setContent {
            MaterialTheme {
                Box(Modifier.width(360.dp)) {
                    MonitorScreen(
                        viewModel = viewModel,
                        status = ConnectionState.Connected,
                        cameraControls = { Text("Camera controls") },
                    )
                }
            }
        }

        compose.onNodeWithText("Camera controls").assertIsNotDisplayed()
        compose.onNodeWithTag(MonitorTestTags.CAM).performClick()
        compose.onNodeWithText("Camera controls").assertIsDisplayed()
    }

    @Test
    fun reconnect_overlay_is_visible_when_frames_are_stale() {
        var retries = 0
        val viewModel = MonitorViewModel(DemoSource(25), OverlayLayoutStore())
        compose.setContent {
            MaterialTheme {
                Box(Modifier.width(360.dp)) {
                    MonitorScreen(
                        viewModel = viewModel,
                        status = ConnectionState.Connected,
                        onRetry = { retries++ },
                        frameStale = true,
                    )
                }
            }
        }

        compose.onNodeWithTag(MonitorTestTags.RECONNECT_OVERLAY).assertIsDisplayed()
        compose.onNodeWithText("Reconnect").assertIsDisplayed()
        compose.onNodeWithText("Back to sources").assertIsDisplayed()
        compose.onNodeWithText("Reconnect").performClick()
        assertEquals(1, retries)
    }

    @Test
    fun reset_timecode_button_invokes_callback() {
        var resets = 0
        compose.setContent {
            MaterialTheme {
                MonitorBottomBar(
                    state = state(),
                    quality = QualityPreset.HIGH,
                    onQualityPicked = {},
                    onPickLut = {},
                    onToggleTool = {},
                    onResetTimecode = { resets++ },
                    onToggleCameraControls = {},
                    onRetry = {},
                )
            }
        }

        compose.onNodeWithTag(MonitorTestTags.RESET_TC).performClick()
        assertEquals(1, resets)
    }

    @Test
    fun quality_picker_offers_all_presets_and_reports_selection() {
        val picked = mutableListOf<QualityPreset>()
        compose.setContent {
            MaterialTheme {
                MonitorBottomBar(
                    state = state(),
                    quality = QualityPreset.HIGH,
                    onQualityPicked = { picked += it },
                    onPickLut = {},
                    onToggleTool = {},
                    onResetTimecode = {},
                    onToggleCameraControls = {},
                    onRetry = {},
                )
            }
        }

        compose.onNodeWithTag(MonitorTestTags.QUALITY).performClick()
        compose.onNodeWithText("Low").performClick()
        assertEquals(listOf(QualityPreset.LOW), picked)
    }
}
