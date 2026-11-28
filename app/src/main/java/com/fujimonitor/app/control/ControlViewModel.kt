package com.fujimonitor.app.control

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fujimonitor.core.CameraCommand
import com.fujimonitor.core.CameraProperty
import com.fujimonitor.core.CameraSource
import com.fujimonitor.core.PropertyValue
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Current camera settings and the toggle state of the control panel. */
data class ControlUiState(
    val values: Map<CameraProperty, PropertyValue>,
    val available: Set<CameraProperty>,
    val recActive: Boolean,
    val focusMagnifier: Boolean,
)

/**
 * Owns the camera controls for one source. Camera announcements refresh the pickers, and every
 * user action becomes a [CameraCommand] sent through that source — never a phone-side action.
 */
class ControlViewModel(private val source: CameraSource) : ViewModel() {

    private val _uiState = MutableStateFlow(ControlUiState(emptyMap(), emptySet(), false, false))
    val uiState: StateFlow<ControlUiState> = _uiState.asStateFlow()

    /** Video-only sources have no control channel, so the whole panel must be hidden. */
    val controlsAvailable: Boolean = source.capabilities.controlsAvailable

    private var eventsJob: Job? = null

    /**
     * Optimistic selections that have not yet been confirmed by a changed reading from the
     * camera. A source may answer a SetProperty with a property event before the command
     * reaches the camera; without this, that stale reading would immediately undo the pick.
     */
    private data class PendingChange(val previous: PropertyValue, val picked: PropertyValue)

    private val pendingChanges = mutableMapOf<CameraProperty, PendingChange>()

    init {
        eventsJob = viewModelScope.launch {
            source.propertyEvents.collect { load() }
        }
    }

    /** Reads every property the source reports; absent properties are not offered in the UI. */
    suspend fun load(): Result<Unit> = runCatching {
        val properties = source.readProperties().toMap()
        val resolved = synchronized(pendingChanges) {
            val values = properties.mapValues { (property, value) ->
                val pending = pendingChanges[property]
                if (pending != null && value == pending.previous) pending.picked else value
            }
            // A reading that differs from the pre-pick value is the camera's answer (or an
            // outside change); from now on the camera is authoritative for that property.
            pendingChanges.entries.removeAll { (property, pending) ->
                properties[property] != pending.previous
            }
            values
        }
        _uiState.update { state ->
            state.copy(values = resolved, available = properties.keys)
        }
    }

    fun onValuePicked(property: CameraProperty, value: PropertyValue) {
        if (!controlsAvailable) return
        val previous = _uiState.value.values[property]
        synchronized(pendingChanges) {
            if (previous != null && previous != value) {
                pendingChanges[property] = PendingChange(previous, value)
            }
        }
        viewModelScope.launch {
            source.send(CameraCommand.SetProperty(property, value))
            // Show the picked value immediately even when the source never echoes it back.
            _uiState.update { state ->
                if (property in state.available) {
                    state.copy(values = state.values + (property to value))
                } else {
                    state
                }
            }
        }
    }

    fun onShutter() = send(CameraCommand.Shutter)

    fun onRecToggle() {
        if (!controlsAvailable) return
        val active = !_uiState.value.recActive
        _uiState.update { it.copy(recActive = active) }
        send(if (active) CameraCommand.RecordStart else CameraCommand.RecordStop)
    }

    fun onFocusStep(steps: Int) = send(CameraCommand.FocusStep(steps))

    fun onFocusMagnifierToggle() {
        _uiState.update { it.copy(focusMagnifier = !it.focusMagnifier) }
    }

    /** Stops watching camera property announcements (e.g. when switching sources). */
    fun dispose() {
        eventsJob?.cancel()
        eventsJob = null
    }

    private fun send(command: CameraCommand) {
        if (!controlsAvailable) return
        viewModelScope.launch { source.send(command) }
    }
}
