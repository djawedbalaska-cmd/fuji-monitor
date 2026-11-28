package com.fujimonitor.app.session

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The single user preference for the "screen stays on" flag, shared by the session lifecycle
 * and the toolbar toggle.
 *
 * The preference defaults to ON and is remembered across stop/start: turning it off during a
 * session means the next session also starts without the wake lock, until the user opts back in.
 * It is deliberately free of Android/Compose dependencies so the lifecycle can be unit tested.
 */
class ScreenOnSessionController(
    private val service: MonitorService,
) {

    private val _enabled = MutableStateFlow(true)

    /** Current user preference; true means the wake lock should be held during a session. */
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    /** The user toggle: persist the choice and apply it immediately. */
    fun setEnabled(value: Boolean) {
        _enabled.value = value
        service.acquireScreenOn(value)
    }

    /** Session start: acquire only if the user has not opted out. */
    fun onSessionStarted() {
        service.acquireScreenOn(_enabled.value)
    }

    /** Session stop: always release, without changing the preference. */
    fun onSessionStopped() {
        service.releaseScreenOn()
    }
}
