package com.fujimonitor.app.session

import android.content.Context
import android.os.PowerManager
import android.util.Log

private const val TAG = "MonitorService"

/**
 * Seam around the platform wake lock so the session flag can be tested on the JVM.
 * Production uses [AndroidScreenOnController]; tests supply a fake.
 */
internal interface ScreenOnController {
    /** Returns true only when the platform wake lock was actually acquired. */
    fun acquire(): Boolean
    fun release()
}

@Suppress("DEPRECATION")
internal class AndroidScreenOnController(
    private val context: Context? = null,
) : ScreenOnController {

    private var wakeLock: PowerManager.WakeLock? = null

    override fun acquire(): Boolean {
        val manager = context?.getSystemService(Context.POWER_SERVICE) as? PowerManager
            ?: return false
        return synchronized(this) {
            if (wakeLock != null) return@synchronized true
            val lock = manager.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                TAG,
            )
            // Reference counting would make repeated toggle calls stack up releases. The service
            // owns the single held/not-held state and always releases on toggle-off, session stop,
            // service destruction or activity finish; the platform releases it on process death.
            lock.setReferenceCounted(false)
            val result = runCatching { lock.acquire() }
            if (result.isFailure) {
                Log.w(TAG, "Could not keep the screen on", result.exceptionOrNull())
                runCatching { lock.release() }
                false
            } else {
                wakeLock = lock
                true
            }
        }
    }

    override fun release() {
        synchronized(this) {
            val active = wakeLock ?: return@synchronized
            wakeLock = null
            runCatching { if (active.isHeld) active.release() }
                .onFailure { Log.w(TAG, "Could not release the screen-on lock", it) }
        }
    }
}

/**
 * Pure-JVM controller for the no-arg test seam: there is no PowerManager to touch, so it models
 * a successful acquire/release and lets [MonitorService.screenOnHeld] be asserted without Android.
 */
private class JvmScreenOnController : ScreenOnController {
    private var held = false

    override fun acquire(): Boolean {
        held = true
        return true
    }

    override fun release() {
        held = false
    }
}

/**
 * Screen-on flag for an active monitoring session.
 *
 * The no-arg constructor is deliberately JVM-safe (no Android context is required), which
 * keeps [screenOnHeld] usable in unit tests. Production obtains a context-bound instance from
 * the application and releases the flag when the session or the app stops.
 */
class MonitorService internal constructor(
    private val controller: ScreenOnController,
) {

    constructor() : this(JvmScreenOnController())

    constructor(context: Context) : this(AndroidScreenOnController(context.applicationContext))

    private val lock = Any()
    private var held = false

    /** True only while the user's "screen stays on" toggle is on. */
    val screenOnHeld: Boolean
        get() = synchronized(lock) { held }

    /** Turns the wake lock on or off; repeated calls with the same value do nothing. */
    fun acquireScreenOn(enabled: Boolean) {
        synchronized(lock) {
            if (!enabled) {
                releaseLocked()
                return
            }
            if (held) return
            // A failed platform acquire must leave the flag false so a later toggle can retry.
            held = runCatching { controller.acquire() }
                .onFailure { Log.w(TAG, "Screen-on acquire failed", it) }
                .getOrDefault(false)
        }
    }

    /** Releases the wake lock, if held. Safe to call more than once. */
    fun releaseScreenOn() {
        synchronized(lock) { releaseLocked() }
    }

    private fun releaseLocked() {
        if (!held) return
        try {
            controller.release()
        } finally {
            // The UI toggle is authoritative even if the platform release reports an error.
            held = false
        }
    }
}
