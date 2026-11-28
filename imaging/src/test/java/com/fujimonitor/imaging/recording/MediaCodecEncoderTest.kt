package com.fujimonitor.imaging.recording

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaCodecEncoderTest {

    @Test
    fun suggested_bit_rate_for_1080p30_is_a_sensible_mobile_bitrate() {
        val bitRate = suggestedBitRate(1920, 1080, 30f)

        assertTrue(
            "Expected roughly 9 Mbps for 1080p30, got $bitRate",
            bitRate in 8_000_000..11_000_000,
        )
    }

    @Test
    fun suggested_bit_rate_clamps_small_frames_to_the_minimum() {
        assertEquals(1_000_000, suggestedBitRate(16, 16, 1f))
    }

    @Test
    fun suggested_bit_rate_clamps_large_frames_to_the_maximum() {
        assertEquals(20_000_000, suggestedBitRate(7680, 4320, 60f))
    }
}
