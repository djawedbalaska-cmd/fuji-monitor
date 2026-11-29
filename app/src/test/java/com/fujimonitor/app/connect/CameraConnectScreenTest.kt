package com.fujimonitor.app.connect

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CameraConnectScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private fun setContent(status: CameraConnectStatus, onRetry: () -> Unit = {}, onBack: () -> Unit = {}) {
        compose.setContent {
            MaterialTheme {
                Box(Modifier.width(360.dp)) {
                    CameraConnectScreen(status = status, onRetry = onRetry, onBack = onBack)
                }
            }
        }
    }

    @Test
    fun camera_wifi_screen_shows_setup_steps() {
        setContent(CameraConnectStatus.Setup)

        compose.onNodeWithText("Camera Wi‑Fi").assertIsDisplayed()
        compose.onNodeWithText("Join the camera's FUJIFILM-… network").assertIsDisplayed()
        compose.onNodeWithText("Keep mobile data / \"Switch to mobile data\" off").assertIsDisplayed()
        compose.onNodeWithText("Approve the pairing prompt on the camera").assertIsDisplayed()
        compose.onNodeWithText("Retry").assertIsDisplayed()
        compose.onNodeWithText("Back to sources").assertIsDisplayed()
    }

    @Test
    fun camera_wifi_screen_shows_error_and_retry() {
        var retries = 0
        val message = "Camera Wi-Fi is not the active network; join the camera AP manually"
        setContent(CameraConnectStatus.Error(message), onRetry = { retries++ })

        compose.onNodeWithText("Error: $message").assertIsDisplayed()
        compose.onNodeWithText("Retry").performClick()
        assertEquals(1, retries)
    }

    @Test
    fun camera_wifi_screen_shows_live_view_waiting() {
        setContent(CameraConnectStatus.WaitingForLiveView)

        compose.onNodeWithText("Connected — waiting for live view").assertIsDisplayed()
    }

    @Test
    fun camera_wifi_screen_back_returns_to_sources() {
        var backs = 0
        setContent(CameraConnectStatus.Setup, onBack = { backs++ })

        compose.onNodeWithText("Back to sources").performClick()
        assertEquals(1, backs)
    }
}
