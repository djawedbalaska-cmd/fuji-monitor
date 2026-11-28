package com.fujimonitor.monitor.overlay

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class SharedPreferencesOverlayLayoutDelegateTest {

    @Test
    fun production_delegate_round_trips_json_through_shared_preferences() {
        val preferences = RuntimeEnvironment.getApplication()
            .getSharedPreferences("task7_overlay_layout_test", Context.MODE_PRIVATE)
        val state = ToolWindowState(ToolId.LUT, true, 0.2f, 0.3f, 0.4f, 0.5f, 0.6f)

        OverlayLayoutStore(preferences).save(mapOf(ToolId.LUT to state))

        assertEquals(state, OverlayLayoutStore(preferences).load()[ToolId.LUT])
    }
}
