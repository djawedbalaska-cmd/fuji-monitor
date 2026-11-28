package com.fujimonitor.monitor.timecode

import java.lang.Math.floorMod
import java.util.Locale

/**
 * App-generated, frame-based, non-drop timecode.
 *
 * [frame] counts frames since the monitoring session started, so it is independent of camera REC.
 * [formatted] converts it to `HH:MM:SS:FF` at the camera's frame rate and wraps after 24 hours.
 */
data class TimecodeState(val fps: Int, val frame: Long) {

    init {
        require(fps > 0) { "fps must be positive, was $fps" }
    }

    /** Advances by exactly one frame. */
    fun tick(): TimecodeState = copy(frame = if (frame == Long.MAX_VALUE) 0L else frame + 1L)

    /** Restarts the free-running counter at `00:00:00:00`. */
    fun reset(): TimecodeState = copy(frame = 0L)

    fun formatted(): String {
        val framesPerMinute = fps * 60L
        val framesPerHour = framesPerMinute * 60L
        val framesPerDay = framesPerHour * 24L
        val inDay = floorMod(frame, framesPerDay)

        val hours = inDay / framesPerHour
        val minutes = inDay / framesPerMinute % 60L
        val seconds = inDay / fps % 60L
        val frames = inDay % fps

        return "%02d:%02d:%02d:%02d".format(
            Locale.US,
            hours,
            minutes,
            seconds,
            frames,
        )
    }
}
