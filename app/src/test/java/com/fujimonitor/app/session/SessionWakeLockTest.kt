package com.fujimonitor.app.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionWakeLockTest {

    @Test
    fun screen_on_flag_is_toggleable() {
        val service = MonitorService()
        service.acquireScreenOn(true)
        assertTrue(service.screenOnHeld)
        service.releaseScreenOn()
        assertFalse(service.screenOnHeld)
    }

    @Test
    fun repeated_acquire_is_idempotent_and_release_reaches_the_controller_once() {
        val controller = FakeScreenOnController()
        val service = MonitorService(controller)

        service.acquireScreenOn(true)
        service.acquireScreenOn(true)
        assertEquals(1, controller.acquireCount)
        assertTrue(service.screenOnHeld)

        service.releaseScreenOn()
        assertEquals(1, controller.releaseCount)
        assertFalse(service.screenOnHeld)
    }

    @Test
    fun disabling_screen_on_releases_the_lock() {
        val controller = FakeScreenOnController()
        val service = MonitorService(controller)

        service.acquireScreenOn(true)
        service.acquireScreenOn(false)

        assertFalse(service.screenOnHeld)
        assertEquals(1, controller.releaseCount)
    }

    @Test
    fun release_without_an_active_lock_is_a_no_op() {
        val controller = FakeScreenOnController()
        val service = MonitorService(controller)

        service.releaseScreenOn()
        service.acquireScreenOn(false)

        assertEquals(0, controller.acquireCount)
        assertEquals(0, controller.releaseCount)
        assertFalse(service.screenOnHeld)
    }

    @Test
    fun failed_acquire_does_not_mark_flag_held_and_can_be_retried() {
        val controller = FakeScreenOnController(failAcquire = true)
        val service = MonitorService(controller)

        service.acquireScreenOn(true)

        assertFalse(service.screenOnHeld)
        assertEquals(1, controller.acquireCount)

        service.acquireScreenOn(true)

        assertTrue(service.screenOnHeld)
        assertEquals(2, controller.acquireCount)
    }

    @Test
    fun session_start_respects_the_screen_on_preference_until_it_is_reenabled() {
        val controller = FakeScreenOnController()
        val service = MonitorService(controller)
        val preference = ScreenOnSessionController(service)

        preference.onSessionStarted()
        assertTrue(service.screenOnHeld)

        preference.setEnabled(false)
        assertFalse(service.screenOnHeld)
        preference.onSessionStopped()
        preference.onSessionStarted()
        assertFalse(service.screenOnHeld)

        preference.setEnabled(true)
        assertTrue(service.screenOnHeld)
        assertEquals(2, controller.acquireCount)
    }

    private class FakeScreenOnController(
        private var failAcquire: Boolean = false,
    ) : ScreenOnController {
        var acquireCount: Int = 0
            private set
        var releaseCount: Int = 0
            private set

        override fun acquire(): Boolean {
            acquireCount++
            if (failAcquire) {
                failAcquire = false
                return false
            }
            return true
        }

        override fun release() {
            releaseCount++
        }
    }
}
