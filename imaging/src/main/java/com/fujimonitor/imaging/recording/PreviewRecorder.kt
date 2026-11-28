package com.fujimonitor.imaging.recording

import com.fujimonitor.core.PreviewFrame
import java.io.File
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectIndexed
import kotlinx.coroutines.launch

/**
 * Records phone-side preview frames with no audio track and no camera commands.
 *
 * Frames are clean [PreviewFrame]s as delivered by the source; overlays and timecode are
 * not part of this recording. The recording flag is owned by start/stop rather than by the
 * collection job, so a finite upstream flow does not silently end the recording. A failed
 * collection (for example, an encoder that cannot start) does reset the flag so a retry is
 * possible. One long-lived scope serves all starts; stop() cancels the collection job.
 */
class PreviewRecorder(private val encoder: Encoder = MediaCodecEncoder()) {

    private val lock = Any()
    // Collection failures are surfaced by the returned Job and cleared by invokeOnCompletion;
    // the handler keeps them from being reported as uncaught on a dispatcher thread.
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, _ -> Unit },
    )
    private var recording = false
    private var encoderStarted = false
    private var collection: Job? = null

    val isRecording: Boolean get() = synchronized(lock) { recording }

    /** Starts collecting [frames] on [Dispatchers.Default] and returns the collection job. */
    fun start(frames: Flow<PreviewFrame>, output: File): Job = synchronized(lock) {
        check(!recording) { "Preview recording is already active" }
        recording = true
        val job = scope.launch {
            frames.collectIndexed { index, frame ->
                synchronized(lock) {
                    if (!recording) return@collectIndexed
                    if (index == 0) {
                        encoder.start(frame.size.width, frame.size.height, frame.frameRate, output)
                        encoderStarted = true
                    }
                    encoder.encode(frame)
                }
            }
        }
        job.invokeOnCompletion { cause ->
            if (cause != null) {
                synchronized(lock) {
                    // A stale job must not reset state belonging to a newer recording.
                    if (collection === job) resetState()
                }
            }
        }
        collection = job
        job
    }

    /** Stops collection and finalises the file, or returns null when not recording. */
    fun stop(): File? = synchronized(lock) {
        if (!recording) return null
        // Always clear state and cancel collection, even if the encoder never started.
        recording = false
        collection?.cancel()
        collection = null
        try {
            if (encoderStarted) encoder.stop() else null
        } finally {
            encoderStarted = false
        }
    }

    /** Caller must hold [lock]. */
    private fun resetState() {
        recording = false
        encoderStarted = false
        collection = null
    }
}
