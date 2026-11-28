package com.fujimonitor.monitor.overlay

import android.content.SharedPreferences
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Storage contract so the store can run in a JVM unit test without an Android context. */
interface OverlayLayoutDelegate {
    fun read(): String?
    fun write(value: String)
}

/**
 * In-memory delegate instance. [ProcessWide] backs the no-arg [OverlayLayoutStore] constructor,
 * so two stores created without arguments observe the same layout.
 */
class InMemoryOverlayLayoutDelegate : OverlayLayoutDelegate {

    @Volatile
    private var stored: String? = null

    override fun read(): String? = stored

    @Synchronized
    override fun write(value: String) {
        stored = value
    }

    @Synchronized
    fun clear() {
        stored = null
    }

    companion object {
        val ProcessWide = InMemoryOverlayLayoutDelegate()
    }
}

/** Production delegate: persists the layout as JSON in SharedPreferences. */
class SharedPreferencesOverlayLayoutDelegate(
    private val preferences: SharedPreferences,
) : OverlayLayoutDelegate {

    override fun read(): String? = preferences.getString(PREFERENCES_KEY, null)

    override fun write(value: String) {
        preferences.edit().putString(PREFERENCES_KEY, value).apply()
    }

    companion object {
        const val PREFERENCES_KEY = "overlay_layout_json"
    }
}

@Serializable
private data class OverlayLayoutSnapshot(val windows: List<ToolWindowState> = emptyList())

/**
 * Persists the floating-window layout. Pass a [SharedPreferences]-backed delegate in production;
 * the no-arg constructor uses a process-wide in-memory delegate for tests and dependency-free use.
 */
class OverlayLayoutStore(
    private val delegate: OverlayLayoutDelegate = InMemoryOverlayLayoutDelegate.ProcessWide,
) {

    constructor(preferences: SharedPreferences) : this(SharedPreferencesOverlayLayoutDelegate(preferences))

    fun load(): Map<ToolId, ToolWindowState> {
        val raw = delegate.read() ?: return emptyMap()
        return try {
            json.decodeFromString<OverlayLayoutSnapshot>(raw).windows.associateBy { it.id }
        } catch (_: SerializationException) {
            emptyMap()
        } catch (_: IllegalArgumentException) {
            emptyMap()
        }
    }

    fun save(states: Map<ToolId, ToolWindowState>) {
        delegate.write(json.encodeToString(OverlayLayoutSnapshot(states.values.toList())))
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
    }
}
