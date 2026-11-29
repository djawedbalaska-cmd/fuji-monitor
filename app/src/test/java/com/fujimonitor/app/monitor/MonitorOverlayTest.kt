package com.fujimonitor.app.monitor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import org.junit.Assert.assertFalse
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.performTouchInput
import com.fujimonitor.app.session.CaptureUiState
import com.fujimonitor.app.session.PreviewCaptureActions
import com.fujimonitor.app.ui.MonitorTestTags
import com.fujimonitor.core.ConnectionState
import com.fujimonitor.core.PreviewFrame
import com.fujimonitor.core.demo.DemoSource
import com.fujimonitor.monitor.overlay.OverlayLayoutStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MonitorOverlayTest {

    @get:Rule
    val compose = createComposeRule()

    private fun viewModel() = MonitorViewModel(DemoSource(25), OverlayLayoutStore())

    @Test
    fun double_tap_toggles_top_and_bottom_bars() {
        compose.setContent {
            MaterialTheme {
                Box(Modifier.fillMaxSize()) {
                    MonitorScreen(
                        viewModel = viewModel(),
                        status = ConnectionState.Connected,
                    )
                }
            }
        }

        compose.onNodeWithTag(MonitorTestTags.TOP_BAR).assertIsDisplayed()
        compose.onNodeWithTag(MonitorTestTags.BOTTOM_BAR).assertIsDisplayed()

        compose.onNodeWithTag(MonitorTestTags.PREVIEW).performTouchInput { doubleClick() }
        compose.onNodeWithTag(MonitorTestTags.TOP_BAR).assertIsNotDisplayed()
        compose.onNodeWithTag(MonitorTestTags.BOTTOM_BAR).assertIsNotDisplayed()

        compose.onNodeWithTag(MonitorTestTags.PREVIEW).performTouchInput { doubleClick() }
        compose.onNodeWithTag(MonitorTestTags.TOP_BAR).assertIsDisplayed()
        compose.onNodeWithTag(MonitorTestTags.BOTTOM_BAR).assertIsDisplayed()
    }

    @Test
    fun single_tap_keeps_chrome_visible() {
        compose.setContent {
            MaterialTheme {
                Box(Modifier.fillMaxSize()) {
                    MonitorScreen(
                        viewModel = viewModel(),
                        status = ConnectionState.Connected,
                        overlayIdleTimeoutMs = 5_000L,
                    )
                }
            }
        }

        compose.onNodeWithTag(MonitorTestTags.PREVIEW).performTouchInput { click() }
        compose.onNodeWithTag(MonitorTestTags.TOP_BAR).assertIsDisplayed()
        compose.onNodeWithTag(MonitorTestTags.BOTTOM_BAR).assertIsDisplayed()
    }

    @Test
    fun bars_reappear_after_idle_timeout_and_preview_touch() {
        compose.setContent {
            MaterialTheme {
                Box(Modifier.fillMaxSize()) {
                    MonitorScreen(
                        viewModel = viewModel(),
                        status = ConnectionState.Connected,
                        overlayIdleTimeoutMs = 50L,
                    )
                }
            }
        }
        compose.waitUntil(1_000L) {
            runCatching {
                compose.onNodeWithTag(MonitorTestTags.BOTTOM_BAR).assertIsNotDisplayed()
            }.isSuccess
        }

        compose.onNodeWithTag(MonitorTestTags.PREVIEW).performTouchInput { click() }
        compose.waitUntil(1_000L) {
            runCatching {
                compose.onNodeWithTag(MonitorTestTags.BOTTOM_BAR).assertIsDisplayed()
            }.isSuccess
        }
    }

    @Test
    fun open_tool_menu_prevents_idle_auto_hide() {
        compose.setContent {
            MaterialTheme {
                Box(Modifier.fillMaxSize()) {
                    MonitorScreen(
                        viewModel = viewModel(),
                        status = ConnectionState.Connected,
                        overlayIdleTimeoutMs = 1_000L,
                    )
                }
            }
        }

        compose.onNodeWithTag(MonitorTestTags.TOOLS).performClick()
        val chromeHidWithMenuOpen = runCatching {
            compose.waitUntil(1_200L) {
                runCatching {
                    compose.onNodeWithTag(MonitorTestTags.TOP_BAR).assertIsNotDisplayed()
                }.isSuccess
            }
        }.isSuccess
        assertFalse(chromeHidWithMenuOpen)
        compose.onNodeWithTag(MonitorTestTags.TOP_BAR).assertIsDisplayed()
        compose.onNodeWithTag(MonitorTestTags.BOTTOM_BAR).assertIsDisplayed()
    }

    @Test
    fun video_only_sources_hide_camera_rec_and_cam() {
        compose.setContent {
            MaterialTheme {
                Box(Modifier.fillMaxSize()) {
                    MonitorScreen(
                        viewModel = viewModel(),
                        status = ConnectionState.Connected,
                        capture = FakeCapture(CaptureUiState()),
                        cameraControlsAvailable = false,
                    )
                }
            }
        }

        compose.onNodeWithTag(MonitorTestTags.CAM).assertIsNotDisplayed()
        compose.onNodeWithTag(MonitorTestTags.REC).assertIsNotDisplayed()
        compose.onNodeWithTag(MonitorTestTags.PREVIEW_REC).assertIsDisplayed()
    }

    @Test
    fun capture_error_is_visible_in_monitor() {
        compose.setContent {
            MaterialTheme {
                Box(Modifier.fillMaxSize()) {
                    MonitorScreen(
                        viewModel = viewModel(),
                        status = ConnectionState.Connected,
                        capture = FakeCapture(
                            CaptureUiState(error = "No preview frame available yet"),
                        ),
                    )
                }
            }
        }

        compose.onNodeWithText("No preview frame available yet").assertIsDisplayed()
    }
}

private class FakeCapture(initial: CaptureUiState) : PreviewCaptureActions {
    private val mutableState = MutableStateFlow(initial)
    override val state: StateFlow<CaptureUiState> = mutableState.asStateFlow()
    override fun toggleRecording(frames: Flow<PreviewFrame>) = Unit
    override suspend fun grabStill(frame: PreviewFrame?) = Unit
    override fun dispose() = Unit
}
