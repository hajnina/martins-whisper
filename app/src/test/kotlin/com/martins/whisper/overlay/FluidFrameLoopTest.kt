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

    @Test fun `speech swells the body then it settles back to round and the loop stops`() = runBlocking {
        val ring = FluidRing()
        var recording = true
        var clock = 0L
        var frames = 0
        var swell = 0f
        val loop = FluidFrameLoop(ring, { recording }, { recording }, { 0.5f }, {
            frames++
            swell = maxOf(swell, ring.pressure)
            if (frames == 60) recording = false
        })
        loop.run { clock += 16_000_000; clock }
        assertTrue("swell $swell", swell > 0.03f)
        assertEquals(0f, ring.pressure, 0f)
        assertTrue(ring.isSleeping)
    }
}
