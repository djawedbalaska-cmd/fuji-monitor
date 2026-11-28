package com.fujimonitor.imaging.frame

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FujiFrameHeaderTest {

    @Test
    fun parses_18_byte_header() {
        val header = ByteArray(18).apply {
            this[0] = 0x01; this[1] = 0x02                     // protocol marker
            (4..7).forEach { this[it] = 0 }; this[6] = 0x05    // width 1280
            (8..11).forEach { this[it] = 0 }; this[10] = 0x04  // height 1024
            (12..15).forEach { this[it] = 0 }; this[14] = 0x10 // jpeg length 4096
        }
        val info = FujiFrameHeader.parse(header).getOrThrow()
        assertEquals(FujiFrameInfo(1280, 1024, 18, 4096), info)
    }

    @Test
    fun parses_maximum_field_values() {
        val info = FujiFrameHeader.parse(header(0x7FFF_FFFF, 0x0100_0000, 0x00FF_FFFF)).getOrThrow()
        assertEquals(FujiFrameInfo(0x7FFF_FFFF, 0x0100_0000, 18, 0x00FF_FFFF), info)
    }

    @Test
    fun reports_jpeg_payload_offset_as_18() {
        val info = FujiFrameHeader.parse(header(640, 480, 1)).getOrThrow()
        assertEquals(FujiFrameHeader.HEADER_SIZE, info.jpegOffset)
    }

    @Test
    fun accepts_marker_bytes_other_than_the_sample_values() {
        val info = FujiFrameHeader.parse(
            header(640, 480, 1).apply {
                this[0] = 0xAA.toByte()
                this[1] = 0xBB.toByte()
            },
        ).getOrThrow()
        assertEquals(FujiFrameInfo(640, 480, 18, 1), info)
    }

    @Test
    fun rejects_negative_jpeg_length_with_high_bit_set() {
        // 0x8000_0000 read as a signed big-endian Int is Int.MIN_VALUE; a negative payload
        // length must never reach downstream packet slicing.
        assertTrue(FujiFrameHeader.parse(header(640, 480, 0x8000_0000.toInt())).isFailure)
        assertTrue(FujiFrameHeader.parse(header(640, 480, -1)).isFailure)
    }

    @Test
    fun rejects_non_positive_dimensions() {
        listOf(0 to 480, -1 to 480, 640 to 0, 640 to -1).forEach { (width, height) ->
            assertTrue(
                "expected failure for ${width}x$height",
                FujiFrameHeader.parse(header(width, height, 1)).isFailure,
            )
        }
    }

    @Test
    fun rejects_header_that_is_too_short() {
        assertTrue(FujiFrameHeader.parse(ByteArray(17)).isFailure)
    }

    @Test
    fun rejects_header_that_is_too_long() {
        assertTrue(FujiFrameHeader.parse(ByteArray(19)).isFailure)
    }

    @Test
    fun rejects_empty_header() {
        assertTrue(FujiFrameHeader.parse(ByteArray(0)).isFailure)
    }

    private fun header(width: Int, height: Int, jpegLength: Int): ByteArray =
        ByteArray(FujiFrameHeader.HEADER_SIZE).apply {
            this[0] = 0x01
            this[1] = 0x02
            putInt(4, width)
            putInt(8, height)
            putInt(12, jpegLength)
        }

    /** Writes [value] as a big-endian 32-bit integer at [offset]. */
    private fun ByteArray.putInt(offset: Int, value: Int) {
        for (i in 0 until 4) {
            this[offset + i] = (value ushr (24 - 8 * i)).toByte()
        }
    }
}
