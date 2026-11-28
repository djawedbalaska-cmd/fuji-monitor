package com.fujimonitor.monitor.render

import java.lang.reflect.Modifier
import org.junit.Assert.assertTrue
import org.junit.Test

class GlFrameRendererVolatileTest {

    @Test
    fun surface_is_volatile_between_collector_and_gl_threads() {
        val field = GlFrameRenderer::class.java.getDeclaredField("surface")
        assertTrue(
            "surface is read from the GL thread and written by the collector",
            Modifier.isVolatile(field.modifiers),
        )
    }
}
