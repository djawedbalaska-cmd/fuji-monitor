package com.fujimonitor.app.monitor

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.fujimonitor.core.QualityPreset
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MonitorToolBarTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun reset_timecode_button_invokes_view_model_action() {
        var resets = 0
        compose.setContent {
            MaterialTheme {
                MonitorToolBar(
                    state = MonitorUiState(
                        frames = kotlinx.coroutines.flow.emptyFlow(),
                        windows = emptyMap(),
                        timecode = "00:00:10:00",
                        activeLut = null,
                        showZebra = false,
                        showPeaking = false,
                        showFalseColor = false,
                    ),
                    quality = QualityPreset.HIGH,
                    onQualityPicked = {},
                    onPickLut = {},
                    onToggleTool = {},
                    onResetTimecode = { resets++ },
                )
            }
        }

        compose.onNodeWithText("Reset TC").performClick()

        assertEquals(1, resets)
    }

    @Test
    fun quality_picker_offers_all_presets_and_reports_selection() {
        val picked = mutableListOf<QualityPreset>()
        compose.setContent {
            MaterialTheme {
                MonitorToolBar(
                    state = MonitorUiState(
                        frames = kotlinx.coroutines.flow.emptyFlow(),
                        windows = emptyMap(),
                        timecode = "00:00:00:00",
                        activeLut = null,
                        showZebra = false,
                        showPeaking = false,
                        showFalseColor = false,
                    ),
                    quality = QualityPreset.HIGH,
                    onQualityPicked = { picked += it },
                    onPickLut = {},
                    onToggleTool = {},
                    onResetTimecode = {},
                )
            }
        }

        compose.onNodeWithText("Quality: High").performClick()
        compose.onNodeWithText("Low").performClick()

        assertEquals(listOf(QualityPreset.LOW), picked)
    }

    @Test
    fun capture_controls_show_status_and_report_actions() {
        var toggles = 0
        var grabs = 0
        compose.setContent {
            MaterialTheme {
                MonitorToolBar(
                    state = MonitorUiState(
                        frames = kotlinx.coroutines.flow.emptyFlow(),
                        windows = emptyMap(),
                        timecode = "00:00:00:00",
                        activeLut = null,
                        showZebra = false,
                        showPeaking = false,
                        showFalseColor = false,
                    ),
                    quality = QualityPreset.MEDIUM,
                    onQualityPicked = {},
                    onPickLut = {},
                    onToggleTool = {},
                    onResetTimecode = {},
                    capture = MonitorCaptureControls(
                        state = com.fujimonitor.app.session.CaptureUiState(
                            recording = false,
                            status = "preview-1.mp4",
                        ),
                        onToggleRecording = { toggles++ },
                        onGrabStill = { grabs++ },
                    ),
                )
            }
        }

        compose.onNodeWithText("preview-1.mp4").assertIsDisplayed()
        compose.onNodeWithText("Rec preview").performClick()
        compose.onNodeWithText("Grab still").performClick()

        assertEquals(1, toggles)
        assertEquals(1, grabs)
    }
}
