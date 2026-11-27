package com.fujimonitor.imaging.frame

/**
 * Where the JPEG payload of a Fuji Wi-Fi preview frame lives.
 *
 * [jpegOffset] is relative to the start of the frame packet, so a packet of
 * `18 + jpegLength` bytes carries its JPEG in `packet[jpegOffset until jpegOffset + jpegLength]`.
 */
data class FujiFrameInfo(
    val width: Int,
    val height: Int,
    val jpegOffset: Int,
    val jpegLength: Int,
)

/**
 * Parser for the 18-byte header that prefixes every frame of the Fuji Wi-Fi MJPEG stream.
 *
 * Layout (offsets in bytes, multi-byte fields are big-endian 32-bit integers):
 *
 * ```
 * 0..1   protocol marker (0x01 0x02)
 * 2..3   reserved
 * 4..7   frame width in pixels
 * 8..11  frame height in pixels
 * 12..15 JPEG payload length in bytes
 * 16..17 reserved
 * ```
 *
 * The JPEG payload always starts directly after the header, hence `jpegOffset == 18`.
 */
object FujiFrameHeader {

    /** Size of the Fuji frame header in bytes. */
    const val HEADER_SIZE: Int = 18

    private const val WIDTH_OFFSET = 4
    private const val HEIGHT_OFFSET = 8
    private const val JPEG_LENGTH_OFFSET = 12

    /**
     * Parses [header] into a [FujiFrameInfo].
     *
     * Returns [Result.failure] when [header] is not exactly [HEADER_SIZE] bytes long.
     */
    fun parse(header: ByteArray): Result<FujiFrameInfo> = runCatching {
        require(header.size == HEADER_SIZE) {
            "Fuji frame header must be $HEADER_SIZE bytes, was ${header.size}"
        }
        FujiFrameInfo(
            width = readInt(header, WIDTH_OFFSET),
            height = readInt(header, HEIGHT_OFFSET),
            jpegOffset = HEADER_SIZE,
            jpegLength = readInt(header, JPEG_LENGTH_OFFSET),
        )
    }

    private fun readInt(bytes: ByteArray, offset: Int): Int {
        var value = 0
        for (i in 0 until 4) {
            value = (value shl 8) or (bytes[offset + i].toInt() and 0xFF)
        }
        return value
    }
}
