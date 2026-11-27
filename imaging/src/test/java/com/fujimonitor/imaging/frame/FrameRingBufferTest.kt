package com.fujimonitor.imaging.frame

import com.fujimonitor.core.PreviewFrame
import com.fujimonitor.core.Size
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class FrameRingBufferTest {

    @Test
    fun latest_is_null_before_any_frame_is_published() {
        assertNull(FrameRingBuffer(capacity = 2).latest())
    }

    @Test
    fun latest_is_the_most_recently_published_frame() {
        val buffer = FrameRingBuffer(capacity = 2)
        val third = frame(3)
        buffer.publish(frame(1))
        buffer.publish(frame(2))
        buffer.publish(third)
        assertSame(third, buffer.latest())
    }

    @Test
    fun keeps_only_the_newest_frames_and_replays_them_oldest_first() = runTest {
        val buffer = FrameRingBuffer(capacity = 2)
        buffer.publish(frame(1))
        buffer.publish(frame(2))
        buffer.publish(frame(3))

        val replayed = mutableListOf<PreviewFrame>()
        val collection = launch { buffer.asFlow().take(2).toList(replayed) }
        collection.join()

        assertEquals(listOf(frame(2), frame(3)), replayed)
    }

    @Test
    fun replays_nothing_when_no_frame_has_been_published() = runTest {
        val buffer = FrameRingBuffer(capacity = 2)
        val replayed = mutableListOf<PreviewFrame>()
        val collection = launch { buffer.asFlow().take(1).toList(replayed) }

        collection.cancel()
        assertEquals(emptyList<PreviewFrame>(), replayed)
    }

    @Test
    fun emits_frames_published_after_collection_starts() = runTest {
        val buffer = FrameRingBuffer(capacity = 2)
        val received = mutableListOf<PreviewFrame>()
        val collection = launch { buffer.asFlow().take(2).toList(received) }
        testScheduler.runCurrent()

        buffer.publish(frame(7))
        buffer.publish(frame(8))
        collection.join()

        assertEquals(listOf(frame(7), frame(8)), received)
    }

    @Test
    fun rejects_non_positive_capacity() {
        assertThrows(IllegalArgumentException::class.java) { FrameRingBuffer(capacity = 0) }
    }

    private fun frame(index: Int): PreviewFrame =
        PreviewFrame(
            size = Size(2, 2),
            pixels = IntArray(4) { index },
            timestampUs = index.toLong(),
            frameRate = 30f,
        )
}
