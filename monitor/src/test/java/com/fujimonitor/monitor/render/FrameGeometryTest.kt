package com.fujimonitor.monitor.render

import androidx.compose.ui.geometry.Offset
import com.fujimonitor.core.Size
import org.junit.Assert.assertEquals
import org.junit.Test

class FrameGeometryTest {

    @Test
    fun fits_frame_inside_viewport_with_letterboxing() {
        val rect = FrameGeometry.fit(Size(1920, 1080), Size(1000, 1000))
        assertEquals(Rect(0f, 208.33334f, 1000f, 791.6667f), rect)
    }

    @Test
    fun maps_tap_to_normalized_frame_coordinates() {
        val rect = Rect(0f, 100f, 1000f, 700f)
        assertEquals(Offset(0.5f, 0.5f), FrameGeometry.mapPoint(Offset(500f, 400f), rect))
    }
}
