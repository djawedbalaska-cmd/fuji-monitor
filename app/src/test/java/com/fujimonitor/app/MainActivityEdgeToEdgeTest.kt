package com.fujimonitor.app

import android.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MainActivityEdgeToEdgeTest {

    @Test
    fun activity_window_draws_preview_under_system_bars() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val window = activity.window

        assertEquals(Color.TRANSPARENT, window.statusBarColor)
        assertEquals(Color.TRANSPARENT, window.navigationBarColor)
    }
}
