package com.fujimonitor.imaging.frame

import com.fujimonitor.core.PreviewFrame
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow

/**
 * Holds the newest [capacity] preview frames and fans them out to consumers.
 *
 * Publishing never suspends and never blocks the producer: when the buffer is full the oldest
 * frame is dropped. [asFlow] replays the buffered frames (oldest first) to every new collector
 * and then delivers frames published afterwards, so a late subscriber still gets a picture
 * immediately instead of waiting for the next one.
 */
class FrameRingBuffer(capacity: Int) {

    init {
        require(capacity > 0) { "capacity must be positive, was $capacity" }
    }

    private val frames = MutableSharedFlow<PreviewFrame>(
        replay = capacity,
        extraBufferCapacity = capacity,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    /** Publishes [frame] as the newest frame, dropping the oldest frame when full. */
    fun publish(frame: PreviewFrame) {
        frames.tryEmit(frame)
    }

    /** The newest published frame, or `null` when nothing has been published yet. */
    fun latest(): PreviewFrame? = frames.replayCache.lastOrNull()

    /** Replays the buffered frames, then every frame published from now on. */
    fun asFlow(): Flow<PreviewFrame> = frames
}
