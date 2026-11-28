package com.fujimonitor.core.wifi

/**
 * Thin JNI boundary over the pinned libfuji/libpict PTP/IP implementation.
 *
 * [open] throws on connection/handshake/liveview failures so callers can surface the
 * underlying message; the other methods are non-throwing where the transport allows it.
 */
interface FujiNative {
    fun open(host: String, controlPort: Int, eventPort: Int, streamPort: Int): Long
    fun readFrame(handle: Long): ByteArray?
    fun readEvent(handle: Long): String?
    fun sendCommand(handle: Long, opcode: Int, payload: ByteArray): Result<Unit>
    fun close(handle: Long)
}

/** Production implementation backed by `libfujimonitor_jni.so`. */
class JniFujiNative : FujiNative {
    external override fun open(host: String, controlPort: Int, eventPort: Int, streamPort: Int): Long
    external override fun readFrame(handle: Long): ByteArray?
    external override fun readEvent(handle: Long): String?

    private external fun nativeSendCommand(handle: Long, opcode: Int, payload: ByteArray)

    override fun sendCommand(handle: Long, opcode: Int, payload: ByteArray): Result<Unit> =
        runCatching {
            nativeSendCommand(handle, opcode, payload)
            Unit
        }

    external override fun close(handle: Long)

    companion object {
        init {
            System.loadLibrary("fujimonitor_jni")
        }
    }
}
