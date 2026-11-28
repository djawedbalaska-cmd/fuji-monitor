package com.fujimonitor.app.control

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fujimonitor.core.CameraCommand
import com.fujimonitor.core.CameraProperty
import com.fujimonitor.core.CameraSource
import com.fujimonitor.core.PropertyValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Current camera settings and the toggle state of the control panel. */
data class ControlUiState(
    val values: Map<CameraProperty, PropertyValue>,
    val available: Set<CameraProperty>,
    val recActive: Boolean,
    val focusMagnifier: Boolean,
    /** False when the source has no verified opcode for manual-focus stepping. */
    val focusStepAvailable: Boolean = false,
)

/**
 * Owns the camera controls for one source. Camera announcements refresh the pickers, and every
 * user action becomes a [CameraCommand] sent through that source — never a phone-side action.
 */
class ControlViewModel(private val source: CameraSource) : ViewModel() {

    /** Video-only sources have no control channel, so the whole panel must be hidden. */
    val controlsAvailable: Boolean = source.capabilities.controlsAvailable

    private val focusStepAvailable =
        controlsAvailable && source.supports(CameraCommand.FocusStep(0))

    private val _uiState = MutableStateFlow(
        ControlUiState(emptyMap(), emptySet(), false, false, focusStepAvailable),
    )
    val uiState: StateFlow<ControlUiState> = _uiState.asStateFlow()

    private var eventsJob: Job? = null

    /**
     * Optimistic selections that have not yet been confirmed by a changed reading from the
     * camera. A source may answer a SetProperty with a property event before the command
     * reaches the camera; without this, that stale reading would immediately undo the pick.
     */
    internal data class PendingChange(val previous: PropertyValue?, val picked: PropertyValue)

    /** Visible to unit tests so a failed send can be checked for leftover optimistic state. */
    internal val pendingChanges: MutableMap<CameraProperty, PendingChange> = mutableMapOf()

    init {
        eventsJob = viewModelScope.launch {
            source.propertyEvents.collect { load() }
        }
    }

    /** Reads every property the source reports; absent properties are not offered in the UI. */
    suspend fun load(): Result<Unit> = runCatching {
        // A Wi-Fi read can touch the transport; keep it off Main even for event-driven refreshes.
        val properties = withContext(Dispatchers.IO) { source.readProperties().toMap() }
        val resolved = synchronized(pendingChanges) {
            val values = properties.mapValues { (property, value) ->
                val pending = pendingChanges[property]
                when {
                    pending == null -> value
                    pending.previous == null || value == pending.previous -> pending.picked
                    else -> value
                }
            }
            pendingChanges.entries.removeAll { (property, pending) ->
                if (pending.previous == null) {
                    // A pick made before the first load has now been applied once; from here on
                    // the camera's own reading is authoritative for that property.
                    property in properties
                } else {
                    // A different reading is the camera's answer (or an outside change).
                    properties[property] != pending.previous
                }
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
        // Queue even with no previous reading: load() may still be in flight or not started.
        synchronized(pendingChanges) {
            pendingChanges[property] = PendingChange(previous, value)
        }
        viewModelScope.launch {
            val result = source.send(CameraCommand.SetProperty(property, value))
            if (result.isFailure) {
                synchronized(pendingChanges) {
                    if (pendingChanges[property]?.picked == value) pendingChanges.remove(property)
                }
                _uiState.update { state ->
                    if (state.values[property] != value) return@update state
                    if (previous == null) {
                        state.copy(values = state.values - property)
                    } else {
                        state.copy(values = state.values + (property to previous))
                    }
                }
                return@launch
            }
            // Show the picked value immediately even when the source never echoes it back.
            _uiState.update { state -> state.copy(values = state.values + (property to value)) }
        }
    }

    fun onShutter() = send(CameraCommand.Shutter)

    fun onRecToggle() {
        if (!controlsAvailable) return
        val active = !_uiState.value.recActive
        viewModelScope.launch {
            val command = if (active) CameraCommand.RecordStart else CameraCommand.RecordStop
            // Commit the toggle only after the camera accepts it; a rejection keeps the old state.
            if (source.send(command).isSuccess) {
                _uiState.update { it.copy(recActive = active) }
            }
        }
    }

    /**
     * Manual-focus stepping is only sent when the source has a verified opcode. Otherwise the
     * control is disabled in the panel and this guard prevents an invented wire command.
     */
    fun onFocusStep(steps: Int) {
        if (!focusStepAvailable) return
        send(CameraCommand.FocusStep(steps))
    }

    fun onFocusMagnifierToggle() {
        if (!controlsAvailable) return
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
