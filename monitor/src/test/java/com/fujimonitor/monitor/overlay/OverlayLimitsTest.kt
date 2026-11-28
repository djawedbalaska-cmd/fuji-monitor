package com.fujimonitor.monitor.overlay

import org.junit.Assert.assertEquals
import org.junit.Test

/** The ViewModel and the Compose window must clamp to the same shared limits. */
class OverlayLimitsTest {

    @Test
    fun shared_minimums_match_existing_window_behaviour() {
        assertEquals(0.08f, OverlayLimits.MIN_WIDTH)
        assertEquals(0.06f, OverlayLimits.MIN_HEIGHT)
        assertEquals(0.2f, OverlayLimits.MIN_OPACITY)
    }
}
