package com.fujimonitor.imaging.recording

import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.view.Surface
import com.fujimonitor.core.PreviewFrame
import java.io.File
import kotlin.math.roundToInt

/**
 * Quality heuristic for phone-side H.264 recording: roughly 0.15 bits per pixel per frame,
 * bounded to a range that is sensible for mobile encoding and MP4 files.
 */
internal fun suggestedBitRate(width: Int, height: Int, fps: Float): Int =
    (width.toDouble() * height * fps * BITS_PER_PIXEL_PER_FRAME)
        .roundToInt()
        .coerceIn(MIN_BIT_RATE, MAX_BIT_RATE)

private const val BITS_PER_PIXEL_PER_FRAME = 0.15
private const val MIN_BIT_RATE = 1_000_000
private const val MAX_BIT_RATE = 20_000_000

/**
 * H.264/MP4 encoder for phone-side preview recording.
 *
 * There is exactly one video track and no audio or timecode track. Frames are drawn from
 * their ARGB pixels onto the codec's input surface; timecode stays app-generated and
 * independent of this file.
 */
class MediaCodecEncoder : Encoder {

    private var codec: MediaCodec? = null
    private var inputSurface: Surface? = null
    private var muxer: MediaMuxer? = null
    private var output: File? = null
    private var videoTrack = -1
    private var muxerStarted = false
    private var width = 0
    private var height = 0

    override fun start(width: Int, height: Int, fps: Float, output: File) {
        check(codec == null) { "Encoder is already started" }
        require(width > 0 && height > 0) { "Invalid frame size: ${width}x$height" }
        require(fps > 0f) { "Invalid frame rate: $fps" }

        val bitRate = suggestedBitRate(width, height, fps)
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height)
        format.setInteger(
            MediaFormat.KEY_COLOR_FORMAT,
            MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface,
        )
        format.setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
        format.setInteger(MediaFormat.KEY_FRAME_RATE, fps.roundToInt().coerceAtLeast(1))
        format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, I_FRAME_INTERVAL_SECONDS)

        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        var surface: Surface? = null
        try {
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            surface = encoder.createInputSurface()
            encoder.start()
            val writer = MediaMuxer(output.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            this.codec = encoder
            this.inputSurface = surface
            this.muxer = writer
            this.output = output
            this.width = width
            this.height = height
        } catch (t: Throwable) {
            surface?.release()
            try {
                encoder.release()
            } catch (_: RuntimeException) {
                // Keep the original failure.
            }
            throw t
        }
    }

    override fun encode(frame: PreviewFrame) {
        val surface = requireNotNull(inputSurface) { "Encoder is not started" }
        require(frame.size.width == width && frame.size.height == height) {
            "Frame size changed during recording: ${frame.size.width}x${frame.size.height}"
        }
        require(frame.pixels.size == width * height) { "Unexpected ARGB pixel count" }

        val bitmap = Bitmap.createBitmap(frame.pixels, width, height, Bitmap.Config.ARGB_8888)
        val canvas = surface.lockCanvas(null) ?: error("Could not lock encoder input surface")
        try {
            canvas.drawBitmap(bitmap, 0f, 0f, null)
        } finally {
            surface.unlockCanvasAndPost(canvas)
            bitmap.recycle()
        }
        drain(endOfStream = false)
    }

    override fun stop(): File {
        val destination = output ?: error("Encoder is not started")
        try {
            codec?.signalEndOfInputStream()
            drain(endOfStream = true)
        } finally {
            release()
        }
        return destination
    }

    @Suppress("DEPRECATION") // INFO_OUTPUT_BUFFERS_CHANGED is still returned by some devices.
    private fun drain(endOfStream: Boolean) {
        val encoder = requireNotNull(codec) { "Encoder is not started" }
        val writer = requireNotNull(muxer) { "Muxer is not started" }
        val info = MediaCodec.BufferInfo()
        var emptyDrains = 0

        while (true) {
            when (val index = encoder.dequeueOutputBuffer(info, DRAIN_TIMEOUT_US)) {
                MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    emptyDrains++
                    // After EOS the codec may never produce another buffer; do not spin forever.
                    if (!endOfStream || emptyDrains >= MAX_EMPTY_DRAINS) return
                }
                MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    emptyDrains = 0
                    check(videoTrack < 0) { "Unexpected second video format" }
                    videoTrack = writer.addTrack(encoder.outputFormat)
                    writer.start()
                    muxerStarted = true
                }
                MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED -> emptyDrains = 0
                else -> {
                    emptyDrains = 0
                    if (index < 0) error("Unexpected encoder result: $index")
                    val buffer = encoder.getOutputBuffer(index)
                        ?: error("Encoder returned no output buffer")
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                        info.size = 0
                    }
                    if (info.size > 0 && videoTrack >= 0) {
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        writer.writeSampleData(videoTrack, buffer, info)
                    }
                    val reachedEnd = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    encoder.releaseOutputBuffer(index, false)
                    if (reachedEnd) return
                }
            }
        }
    }

    private fun release() {
        try {
            codec?.stop()
        } catch (_: IllegalStateException) {
            // Codec may already have been stopped by the platform.
        }
        codec?.release()
        inputSurface?.release()
        if (muxerStarted) {
            try {
                muxer?.stop()
            } catch (_: IllegalStateException) {
                // No track was written, so the muxer was never started.
            }
        }
        muxer?.release()
        codec = null
        inputSurface = null
        muxer = null
        output = null
        videoTrack = -1
        muxerStarted = false
    }

    private companion object {
        const val I_FRAME_INTERVAL_SECONDS = 1
        const val DRAIN_TIMEOUT_US = 0L
        const val MAX_EMPTY_DRAINS = 3
    }
}
