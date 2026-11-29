package com.martins.whisper.overlay

import com.martins.whisper.core.fluid.FluidRing
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FluidFrameLoopTest {

    @Test fun `idle sleeping ring requests zero frames`() = runBlocking {
        val ring = FluidRing()
        assertTrue(ring.isSleeping)
        val loop = FluidFrameLoop(ring, { false }, { false }, { 0f }, {})
        var clock = 0L
        loop.run { clock += 16_000_000; clock }
        assertEquals(0, loop.framesRequested)
    }

    @Test fun `loop runs while driving then stops once the ring sleeps`() = runBlocking {
        val ring = FluidRing()
        var driving = true
        var clock = 0L
        var frames = 0
        val loop = FluidFrameLoop(ring, { driving }, { driving }, { 0.8f }, { frames++; if (frames == 30) driving = false })
        loop.run { clock += 16_000_000; clock }
        assertTrue(loop.framesRequested >= 30)
        assertTrue("ring must settle and stop the loop", ring.isSleeping)
        val after = loop.framesRequested
        loop.run { clock += 16_000_000; clock }
        assertEquals("a stopped loop stays stopped", after, loop.framesRequested)
    }
}
