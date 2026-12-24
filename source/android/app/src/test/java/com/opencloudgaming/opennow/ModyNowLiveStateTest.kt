package com.opencloudgaming.opennow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The live-settings chain that broke twice on device (v0.6/v0.7): a panel
 * write must be the exact value the renderer reads, immediately, and
 * listeners (display refresh rate) must fire on change.
 */
class ModyNowLiveStateTest {
    @Test
    fun panelWriteIsWhatRendererReads() {
        val state = ModyNowLiveState()
        state.load(factor = 1, stats = true)
        // Panel chip click:
        state.setFrameGenerationFactor(2)
        // Renderer read on next frame:
        assertEquals(2, state.frameGenerationFactor)
        // Interpolation branch condition used by the render loop:
        assertTrue(state.frameGenerationFactor.coerceIn(1, 3) >= 2)
    }

    @Test
    fun valuesAreCoerced() {
        val state = ModyNowLiveState()
        state.setFrameGenerationFactor(99)
        assertEquals(3, state.frameGenerationFactor)
        state.setFrameGenerationFactor(0)
        assertEquals(1, state.frameGenerationFactor)
    }

    @Test
    fun listenersFireOnChangeOnly() {
        val state = ModyNowLiveState()
        var notifications = 0
        val listener: () -> Unit = { notifications++ }
        state.addListener(listener)
        state.setFrameGenerationFactor(2) // default is 2: no change
        assertEquals(0, notifications)
        state.setFrameGenerationFactor(3)
        assertEquals(1, notifications)
        state.setFgEngine(0)
        assertEquals(2, notifications)
        state.removeListener(listener)
        state.setFrameGenerationFactor(1)
        assertEquals(2, notifications)
    }

    @Test
    fun loadDoesNotNotify() {
        val state = ModyNowLiveState()
        var notifications = 0
        state.addListener { notifications++ }
        state.load(factor = 3, stats = false)
        assertEquals(0, notifications)
        assertEquals(3, state.frameGenerationFactor)
    }
}
