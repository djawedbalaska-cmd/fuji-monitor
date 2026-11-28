package com.fujimonitor.monitor.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class OverlayLayoutStoreTest {

    @Before
    fun resetProcessWideStore() {
        InMemoryOverlayLayoutDelegate.ProcessWide.clear()
    }

    @Test
    fun overlay_layout_survives_reload() {
        val store = OverlayLayoutStore()
        val state = ToolWindowState(ToolId.WAVEFORM, true, 0.1f, 0.2f, 0.3f, 0.4f)
        store.save(mapOf(ToolId.WAVEFORM to state))
        assertEquals(state, OverlayLayoutStore().load()[ToolId.WAVEFORM])
    }

    @Test
    fun saves_and_loads_multiple_tool_windows() {
        val states = mapOf(
            ToolId.WAVEFORM to ToolWindowState(ToolId.WAVEFORM, true, 0.1f, 0.2f, 0.3f, 0.4f),
            ToolId.HISTOGRAM to ToolWindowState(
                ToolId.HISTOGRAM, false, 0.5f, 0.6f, 0.2f, 0.25f, 0.75f,
            ),
            ToolId.TIMECODE to ToolWindowState(ToolId.TIMECODE, true, 0f, 0.9f, 0.2f, 0.05f),
        )
        val store = OverlayLayoutStore()
        store.save(states)
        assertEquals(states, OverlayLayoutStore().load())
    }

    @Test
    fun a_fresh_delegate_starts_empty() {
        assertTrue(OverlayLayoutStore(InMemoryOverlayLayoutDelegate()).load().isEmpty())
    }

    @Test
    fun corrupt_payload_is_ignored() {
        val delegate = InMemoryOverlayLayoutDelegate()
        delegate.write("not json")
        assertTrue(OverlayLayoutStore(delegate).load().isEmpty())
    }
}
