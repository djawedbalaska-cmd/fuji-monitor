package com.fujimonitor.app.control

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import com.fujimonitor.core.CameraSource
import com.fujimonitor.core.QualityPreset
import com.fujimonitor.core.SourceCapabilities
import com.fujimonitor.core.demo.DemoSource
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w480dp-h800dp")
class ControlPanelTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun control_panel_hides_for_video_only_sources() {
        val source = object : CameraSource by DemoSource(25) {
            override val capabilities = SourceCapabilities(
                controlsAvailable = false,
                supportedQualities = QualityPreset.entries.toList(),
                fps = 25f,
            )
        }
        val vm = ControlViewModel(source)

        composeTestRule.setContent { ControlPanel(vm) }

        composeTestRule.onAllNodesWithText("REC").assertCountEquals(0)
        composeTestRule.onAllNodesWithText("SHUTTER").assertCountEquals(0)
        composeTestRule.onAllNodesWithText("Focus magnifier").assertCountEquals(0)
    }

    @Test
    fun control_panel_shows_properties_returned_by_the_source() {
        val vm = ControlViewModel(DemoSource(25))
        runBlocking { vm.load() }

        composeTestRule.setContent { ControlPanel(vm) }

        composeTestRule.onNodeWithText("REC").assertIsDisplayed()
        composeTestRule.onNodeWithText("SHUTTER", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("FILM_SIMULATION", substring = true).assertIsDisplayed()
    }
}
