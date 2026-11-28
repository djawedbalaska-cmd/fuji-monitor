package com.fujimonitor.monitor.timecode

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class TimecodeTest {

    @Test
    fun formats_25_and_50_fps_rollover() {
        assertEquals("00:00:00:24", TimecodeState(25, 24).formatted())
        assertEquals("00:00:01:00", TimecodeState(25, 25).formatted())
        assertEquals("00:00:03:24", TimecodeState(50, 174).formatted())
        assertEquals("01:00:00:00", TimecodeState(25, 90_000).formatted())
        assertEquals("00:00:00:00", TimecodeState(25, 100).reset().formatted())
    }

    @Test
    fun tick_increments_exactly_one_frame() {
        assertEquals("00:00:00:01", TimecodeState(25, 0).tick().formatted())
        assertEquals("00:00:01:00", TimecodeState(25, 24).tick().formatted())
        assertEquals("23:59:59:24", TimecodeState(25, 2_159_998L).tick().formatted())
        assertEquals("00:00:00:00", TimecodeState(25, 2_159_999L).tick().formatted())
    }

    @Test
    fun formats_non_25_50_fps_rollover() {
        assertEquals("00:00:00:29", TimecodeState(30, 29).formatted())
        assertEquals("00:00:01:00", TimecodeState(30, 30).formatted())
        assertEquals("00:00:01:05", TimecodeState(30, 35).formatted())
        assertEquals("00:00:00:23", TimecodeState(24, 23).formatted())
        assertEquals("00:00:01:00", TimecodeState(24, 24).formatted())
        assertEquals("00:00:00:59", TimecodeState(60, 59).formatted())
        assertEquals("00:00:01:00", TimecodeState(60, 60).formatted())
    }

    @Test
    fun wraps_at_24_hours() {
        assertEquals("23:59:59:24", TimecodeState(25, 2_159_999L).formatted())
        assertEquals("00:00:00:00", TimecodeState(25, 2_160_000L).formatted())
        assertEquals("00:00:00:01", TimecodeState(25, 2_160_001L).formatted())
        assertEquals("00:00:00:00", TimecodeState(50, 50L * 86_400).formatted())
    }

    @Test
    fun rejects_non_positive_frame_rate() {
        assertThrows(IllegalArgumentException::class.java) { TimecodeState(0, 0) }
        assertThrows(IllegalArgumentException::class.java) { TimecodeState(-25, 0) }
        assertEquals("00:00:00:00", TimecodeState(25, 0).formatted())
    }
}
