package com.fujimonitor.monitor.render

import androidx.compose.ui.geometry.Offset
import com.fujimonitor.core.Size
import org.junit.Assert.assertEquals
import org.junit.Test

class FrameGeometryTest {

    @Test
    fun fits_frame_inside_viewport_with_letterboxing() {
        val rect = FrameGeometry.fit(Size(1920, 1080), Size(1000, 1000))
        assertEquals(Rect(0f, 218.75f, 1000f, 781.25f), rect)
    }

    @Test
    fun fit_preserves_the_source_aspect_ratio() {
        val rect = FrameGeometry.fit(Size(1920, 1080), Size(1000, 1000))
        val displayedAspect = (rect.right - rect.left) / (rect.bottom - rect.top)
        assertEquals(1920f / 1080f, displayedAspect, 0.0001f)
    }

    @Test
    fun fits_portrait_frame_in_landscape_viewport_with_pillarboxing() {
        val rect = FrameGeometry.fit(Size(1080, 1920), Size(1000, 500))
        assertEquals(Rect(359.375f, 0f, 640.625f, 500f), rect)
    }

    @Test
    fun maps_tap_to_normalized_frame_coordinates() {
        val rect = Rect(0f, 100f, 1000f, 700f)
        assertEquals(Offset(0.5f, 0.5f), FrameGeometry.mapPoint(Offset(500f, 400f), rect))
    }

    @Test
    fun maps_tap_to_non_symmetric_frame_coordinates() {
        val rect = Rect(0f, 100f, 100f, 1000f)
        assertEquals(
            Offset(0.25f, 0.5f - 100f / 900f),
            FrameGeometry.mapPoint(Offset(25f, 450f), rect),
        )
    }
}
