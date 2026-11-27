package com.fujimonitor.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AppShellTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun source_picker_is_visible() {
        composeTestRule.setContent {
            SourcePickerScreen()
        }

        composeTestRule.onNodeWithText("Fuji Monitor").assertIsDisplayed()
        composeTestRule.onNodeWithText("Wi‑Fi").assertIsDisplayed()
        composeTestRule.onNodeWithText("HDMI / UVC").assertIsDisplayed()
        composeTestRule.onNodeWithText("Demo").assertIsDisplayed()
    }
}
