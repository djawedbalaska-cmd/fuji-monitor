package com.fujimonitor.core.demo

import com.fujimonitor.core.CameraCommand
import com.fujimonitor.core.CameraProperty
import com.fujimonitor.core.PropertyValue
import com.fujimonitor.core.Size
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DemoSourceTest {

    @Test
    fun demo_source_emits_frames_and_fake_properties() = runTest {
        val source = DemoSource(fps = 25)
        source.connect()
        val frames = source.frames.take(3).toList()
        assertEquals(25f, frames.first().frameRate)
        assertEquals(Size(640, 360), frames.first().size)
        assertEquals(PropertyValue("F8", "f/8"), source.readProperties()[CameraProperty.APERTURE])
        assertTrue(source.send(CameraCommand.Shutter).isSuccess)
        source.disconnect()
    }

    @Test
    fun demo_source_exposes_controls_and_records_commands() = runTest {
        val source = DemoSource(fps = 30)
        assertTrue(source.capabilities.controlsAvailable)

        source.connect()
        source.send(CameraCommand.RecordStart)
        source.send(CameraCommand.FocusStep(steps = 2))

        assertEquals(
            listOf<CameraCommand>(CameraCommand.RecordStart, CameraCommand.FocusStep(steps = 2)),
            source.commands.toList(),
        )
        source.disconnect()
    }
}
