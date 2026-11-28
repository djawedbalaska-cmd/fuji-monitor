package com.fujimonitor.app.control

import com.fujimonitor.core.CameraCommand
import com.fujimonitor.core.CameraProperty
import com.fujimonitor.core.CameraSource
import com.fujimonitor.core.PropertyValue
import com.fujimonitor.core.SourceType
import com.fujimonitor.core.demo.DemoSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ControlViewModelTest {

    @Before
    fun setUp() {
        // Make viewModelScope collection eager enough for emit-then-assert below.
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test fun property_events_update_pickers() = runTest {
        val source = DemoSource(25)
        val vm = ControlViewModel(source)
        vm.load()
        vm.onValuePicked(CameraProperty.ISO, PropertyValue("800", "800"))
        assertEquals(PropertyValue("800", "800"), vm.uiState.value.values[CameraProperty.ISO])
        assertEquals(CameraCommand.SetProperty(CameraProperty.ISO, PropertyValue("800", "800")), source.commands.last())
    }

    @Test fun unsupported_controls_are_hidden() = runTest {
        val source = object : CameraSource by DemoSource(25) {
            override suspend fun readProperties() = mapOf(CameraProperty.ISO to PropertyValue("400", "400"))
        }
        val vm = ControlViewModel(source)
        vm.load()
        assertEquals(setOf(CameraProperty.ISO), vm.uiState.value.available)
    }

    @Test fun camera_property_events_refresh_pickers() = runTest {
        val events = MutableSharedFlow<CameraProperty>()
        val source = object : CameraSource by DemoSource(25) {
            override val propertyEvents: Flow<CameraProperty> = events
        }
        val vm = ControlViewModel(source)
        vm.load()
        events.emit(CameraProperty.SHUTTER)
        assertEquals(PropertyValue("1/250", "1/250"), vm.uiState.value.values[CameraProperty.SHUTTER])
    }

    @Test fun rec_toggle_sends_only_camera_commands() = runTest {
        val source = DemoSource(25)
        val vm = ControlViewModel(source)
        vm.onRecToggle()
        assertTrue(vm.uiState.value.recActive)
        assertEquals(listOf(CameraCommand.RecordStart), source.commands)
        vm.onRecToggle()
        assertFalse(vm.uiState.value.recActive)
        assertEquals(listOf(CameraCommand.RecordStart, CameraCommand.RecordStop), source.commands)
    }

    @Test fun dispose_stops_property_event_refresh() = runTest {
        val events = MutableSharedFlow<CameraProperty>()
        val properties = mutableMapOf(CameraProperty.ISO to PropertyValue("400", "400"))
        val source = object : CameraSource by DemoSource(25) {
            override val propertyEvents: Flow<CameraProperty> = events
            override suspend fun readProperties(): Map<CameraProperty, PropertyValue> = properties.toMap()
        }
        val vm = ControlViewModel(source)
        vm.load()
        vm.dispose()

        properties[CameraProperty.ISO] = PropertyValue("800", "800")
        events.emit(CameraProperty.ISO)

        assertEquals(PropertyValue("400", "400"), vm.uiState.value.values[CameraProperty.ISO])
    }

    @Test fun rec_toggle_failure_keeps_previous_state() = runTest {
        val delegate = DemoSource(25)
        val source = object : CameraSource by delegate {
            override suspend fun send(command: CameraCommand): Result<Unit> {
                delegate.commands += command
                return if (command == CameraCommand.RecordStop) {
                    Result.failure(IllegalStateException("REC stop rejected"))
                } else {
                    Result.success(Unit)
                }
            }
        }
        val vm = ControlViewModel(source)

        vm.onRecToggle()
        assertTrue(vm.uiState.value.recActive)

        vm.onRecToggle()
        assertTrue(vm.uiState.value.recActive)
        assertEquals(
            listOf(CameraCommand.RecordStart, CameraCommand.RecordStop),
            delegate.commands,
        )
    }

    @Test fun failed_property_send_reverts_value_and_clears_pending() = runTest {
        val delegate = DemoSource(25)
        val rejected = CameraCommand.SetProperty(CameraProperty.ISO, PropertyValue("800", "800"))
        val source = object : CameraSource by delegate {
            override suspend fun send(command: CameraCommand): Result<Unit> =
                if (command == rejected) {
                    Result.failure(IllegalStateException("write rejected"))
                } else {
                    Result.success(Unit)
                }
        }
        val vm = ControlViewModel(source)
        vm.load()
        val before = vm.uiState.value.values

        vm.onValuePicked(CameraProperty.ISO, PropertyValue("800", "800"))

        assertEquals(before, vm.uiState.value.values)
        assertTrue(vm.pendingChanges.isEmpty())
    }

    @Test fun pick_before_load_is_queued_and_applied() = runTest {
        val delegate = DemoSource(25)
        // No property event on send: isolate the pre-load pick from event-driven refreshes.
        val source = object : CameraSource by delegate {
            override suspend fun send(command: CameraCommand): Result<Unit> {
                delegate.commands += command
                return Result.success(Unit)
            }
        }
        val vm = ControlViewModel(source)
        val picked = PropertyValue("800", "800")

        vm.onValuePicked(CameraProperty.ISO, picked)
        assertEquals(picked, vm.pendingChanges[CameraProperty.ISO]?.picked)

        vm.load()
        assertEquals(picked, vm.uiState.value.values[CameraProperty.ISO])
        assertTrue(vm.pendingChanges.isEmpty())
    }

    @Test fun focus_magnifier_is_ignored_without_controls() = runTest {
        val demo = DemoSource(25)
        val source = object : CameraSource by demo {
            override val capabilities = demo.capabilities.copy(controlsAvailable = false)
        }
        val vm = ControlViewModel(source)

        vm.onFocusMagnifierToggle()

        assertFalse(vm.uiState.value.focusMagnifier)
    }

    @Test fun focus_step_is_disabled_when_source_cannot_map_it() = runTest {
        val demo = DemoSource(25)
        val wifiLike = object : CameraSource by demo {
            override val type: SourceType = SourceType.WIFI
            override fun supports(command: CameraCommand): Boolean = false
        }
        val vm = ControlViewModel(wifiLike)

        assertFalse(vm.uiState.value.focusStepAvailable)
        vm.onFocusStep(1)

        assertTrue(demo.commands.isEmpty())
    }

    @Test fun focus_step_is_available_with_demo_source() = runTest {
        val vm = ControlViewModel(DemoSource(25))

        assertTrue(vm.uiState.value.focusStepAvailable)
    }
}
