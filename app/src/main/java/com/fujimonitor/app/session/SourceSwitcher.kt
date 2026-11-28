package com.fujimonitor.app.session

import com.fujimonitor.core.CameraSource
import com.fujimonitor.core.demo.DemoSource
import com.fujimonitor.monitor.overlay.OverlayLayoutStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Owns the active [CameraSource] for one monitoring session.
 *
 * The [store] is the single source of truth for tool placement: switching transports only
 * replaces the source and releases the previous one. It never resets or duplicates the saved
 * layout, so a new monitor ViewModel keyed by the new source restores exactly the same windows.
 */
class SourceSwitcher internal constructor(
    @Suppress("UNUSED_PARAMETER") store: OverlayLayoutStore,
    dispatcher: CoroutineDispatcher,
) {
    constructor(store: OverlayLayoutStore) : this(store, Dispatchers.IO)

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val _source = MutableStateFlow<CameraSource>(DemoSource(25))

    /** Currently active source. Starts on the hardware-free demo source. */
    val source: StateFlow<CameraSource> = _source.asStateFlow()

    /**
     * Publishes [source] synchronously, then releases the previous transport off Main.
     * Disconnect can do blocking Wi-Fi/USB work, so the caller is never held up by it.
     */
    @Synchronized
    fun switch(source: CameraSource) {
        val previous = _source.value
        _source.value = source
        if (previous === source) return
        scope.launch { previous.disconnect() }
    }

    /**
     * Cancels all deferred disconnects. Call from the owning Activity's `onDestroy()` so a
     * long-lived switcher never keeps a coroutine scope alive after its session is gone.
     * Publishing a new source is still allowed; no further background work is scheduled.
     */
    fun close() {
        scope.cancel()
    }
}
