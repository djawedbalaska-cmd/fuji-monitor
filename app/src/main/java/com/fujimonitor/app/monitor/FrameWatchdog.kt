package com.fujimonitor.app.monitor

import com.fujimonitor.imaging.pipeline.ProcessedFrame
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Detects live-view loss after monitor entry.
 *
 * A single collector watches the shared processed-frame flow. Every frame cancels the previous
 * timer and starts a fresh one, so `stale` only becomes true after [timeoutMs] of silence. The
 * initial timer starts at construction, which also covers a camera that never sends a frame.
 */
class FrameWatchdog(
    frames: Flow<ProcessedFrame>,
    scope: CoroutineScope,
    timeoutMs: Long = DEFAULT_TIMEOUT_MS,
) {
    private val _stale = MutableStateFlow(false)

    /** True when no processed frame has arrived within the timeout window. */
    val stale: StateFlow<Boolean> = _stale.asStateFlow()

    init {
        require(timeoutMs > 0L) { "timeoutMs must be positive" }
        scope.launch {
            var timer: Job = launch {
                delay(timeoutMs)
                _stale.value = true
            }
            frames.collect {
                timer.cancel()
                _stale.value = false
                timer = launch {
                    delay(timeoutMs)
                    _stale.value = true
                }
            }
        }
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 3_000L
    }
}
