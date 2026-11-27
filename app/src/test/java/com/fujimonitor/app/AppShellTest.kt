package com.fujimonitor.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AppShellTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun source_picker_is_visible() {
        composeTestRule.onNodeWithText("Fuji Monitor").assertIsDisplayed()
        composeTestRule.onNodeWithText("Wi‑Fi").assertIsDisplayed()
        composeTestRule.onNodeWithText("HDMI / UVC").assertIsDisplayed()
        composeTestRule.onNodeWithText("Demo").assertIsDisplayed()
    }
}
