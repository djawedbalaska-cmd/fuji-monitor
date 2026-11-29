package com.fujimonitor.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.fujimonitor.app.navigation.AppScreen
import com.fujimonitor.app.session.MonitorService
import com.fujimonitor.app.session.ScreenOnSessionController
import com.fujimonitor.app.session.SourceSwitcher
import com.fujimonitor.monitor.overlay.OverlayLayoutStore
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AppShellTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    private fun setApp(initialScreen: AppScreen) {
        val store = OverlayLayoutStore()
        val switcher = SourceSwitcher(store)
        val screenOn = ScreenOnSessionController(MonitorService())
        composeTestRule.setContent {
            FujiMonitorApp(
                switcher = switcher,
                store = store,
                screenOnPreference = screenOn,
                initialScreen = initialScreen,
            )
        }
    }

    @Test
    fun source_picker_is_visible_at_launch() {
        setApp(AppScreen.SourcePicker)

        composeTestRule.onNodeWithText("Fuji Monitor").assertIsDisplayed()
        composeTestRule.onNodeWithText("Wi‑Fi").assertIsDisplayed()
        composeTestRule.onNodeWithText("HDMI / UVC").assertIsDisplayed()
        composeTestRule.onNodeWithText("Demo").assertIsDisplayed()
    }

    @Test
    fun camera_connect_screen_is_visible_when_navigated() {
        setApp(AppScreen.CameraConnect)

        composeTestRule.onNodeWithText("Camera Wi‑Fi").assertIsDisplayed()
    }

    @Test
    fun monitor_button_returns_to_source_picker() {
        setApp(AppScreen.CameraConnect)

        composeTestRule.onNodeWithText("Back to sources").performClick()
        composeTestRule.onNodeWithText("Fuji Monitor").assertIsDisplayed()
    }
}
