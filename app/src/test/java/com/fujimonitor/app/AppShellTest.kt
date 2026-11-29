package com.fujimonitor.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.fujimonitor.app.navigation.AppScreen
import com.fujimonitor.app.session.MonitorService
import com.fujimonitor.app.session.ScreenOnSessionController
import com.fujimonitor.app.session.SourceSwitcher
import com.fujimonitor.core.CameraCommand
import com.fujimonitor.core.CameraProperty
import com.fujimonitor.core.CameraSource
import com.fujimonitor.core.ConnectionState
import com.fujimonitor.core.PreviewFrame
import com.fujimonitor.core.PropertyValue
import com.fujimonitor.core.QualityPreset
import com.fujimonitor.core.SourceCapabilities
import com.fujimonitor.core.SourceType
import com.fujimonitor.monitor.overlay.OverlayLayoutStore
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import org.junit.Assert.assertEquals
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

    @Test
    fun retry_disconnects_before_one_reconnect() {
        val store = OverlayLayoutStore()
        val switcher = SourceSwitcher(store)
        val source = RetrySource()
        switcher.switch(source)
        val screenOn = ScreenOnSessionController(MonitorService())

        composeTestRule.setContent {
            FujiMonitorApp(
                switcher = switcher,
                store = store,
                screenOnPreference = screenOn,
                initialScreen = AppScreen.CameraConnect,
            )
        }
        composeTestRule.onNodeWithText("Retry").performClick()
        composeTestRule.waitUntil(5_000L) {
            source.connectCalls.get() == 1 && source.disconnectCalls.get() == 1
        }

        assertEquals(1, source.connectCalls.get())
        assertEquals(1, source.disconnectCalls.get())
        assertEquals(listOf("disconnect", "connect"), source.events())
    }

    @Test
    fun back_during_reconnect_cancels_the_pending_connect() {
        val store = OverlayLayoutStore()
        val switcher = SourceSwitcher(store)
        val source = SlowRetrySource()
        switcher.switch(source)
        val screenOn = ScreenOnSessionController(MonitorService())

        composeTestRule.setContent {
            FujiMonitorApp(
                switcher = switcher,
                store = store,
                screenOnPreference = screenOn,
                initialScreen = AppScreen.CameraConnect,
            )
        }
        composeTestRule.onNodeWithText("Retry").performClick()
        composeTestRule.waitUntil(5_000L) { source.connectStarted.isCompleted }

        composeTestRule.onNodeWithText("Back to sources").performClick()
        composeTestRule.onNodeWithText("Fuji Monitor").assertIsDisplayed()
        source.allowConnect.complete(Unit)
        composeTestRule.waitUntil(5_000L) { source.events().contains("final-disconnect") }

        val events = source.events()
        assertEquals(-1, events.indexOf("connect-end"))
        assertEquals(
            listOf("disconnect", "connect-start", "final-disconnect"),
            events.filter { it != "connect-end" },
        )
    }
}

private class RetrySource : CameraSource {
    override val type = SourceType.WIFI
    override val capabilities = SourceCapabilities(
        controlsAvailable = true,
        supportedQualities = QualityPreset.entries.toList(),
        fps = 25f,
    )
    override val frames: Flow<PreviewFrame> = emptyFlow()
    override val connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    override val propertyEvents: Flow<CameraProperty> = emptyFlow()

    val connectCalls = AtomicInteger()
    val disconnectCalls = AtomicInteger()
    private val eventLog = Collections.synchronizedList(mutableListOf<String>())

    fun events(): List<String> = synchronized(eventLog) { eventLog.toList() }

    override suspend fun connect(): Result<Unit> {
        eventLog.add("connect")
        connectCalls.incrementAndGet()
        connectionState.value = ConnectionState.Connected
        return Result.success(Unit)
    }

    override fun disconnect() {
        eventLog.add("disconnect")
        disconnectCalls.incrementAndGet()
        connectionState.value = ConnectionState.Disconnected
    }

    override suspend fun setQuality(preset: QualityPreset): Result<Unit> = Result.success(Unit)
    override suspend fun send(command: CameraCommand): Result<Unit> = Result.success(Unit)
    override suspend fun readProperties(): Map<CameraProperty, PropertyValue> = emptyMap()
}

private class SlowRetrySource : CameraSource {
    override val type = SourceType.WIFI
    override val capabilities = SourceCapabilities(
        controlsAvailable = true,
        supportedQualities = QualityPreset.entries.toList(),
        fps = 25f,
    )
    override val frames: Flow<PreviewFrame> = emptyFlow()
    override val connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    override val propertyEvents: Flow<CameraProperty> = emptyFlow()

    val connectStarted = CompletableDeferred<Unit>()
    val allowConnect = CompletableDeferred<Unit>()
    private val eventLog = Collections.synchronizedList(mutableListOf<String>())

    fun events(): List<String> = synchronized(eventLog) { eventLog.toList() }

    override suspend fun connect(): Result<Unit> {
        eventLog.add("connect-start")
        connectStarted.complete(Unit)
        allowConnect.await()
        eventLog.add("connect-end")
        connectionState.value = ConnectionState.Connected
        return Result.success(Unit)
    }

    override fun disconnect() {
        eventLog.add(if (connectStarted.isCompleted) "final-disconnect" else "disconnect")
        connectionState.value = ConnectionState.Disconnected
    }

    override suspend fun setQuality(preset: QualityPreset): Result<Unit> = Result.success(Unit)
    override suspend fun send(command: CameraCommand): Result<Unit> = Result.success(Unit)
    override suspend fun readProperties(): Map<CameraProperty, PropertyValue> = emptyMap()
}
