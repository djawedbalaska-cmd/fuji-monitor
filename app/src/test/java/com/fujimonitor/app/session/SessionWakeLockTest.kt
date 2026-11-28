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

    private class FakeScreenOnController : ScreenOnController {
        var acquireCount: Int = 0
            private set
        var releaseCount: Int = 0
            private set

        override fun acquire() {
            acquireCount++
        }

        override fun release() {
            releaseCount++
        }
    }
}
