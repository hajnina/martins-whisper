package com.martins.whisper.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DismissZoneTest {
    // 1 px per dp, 2000 px tall screen, target at (500, 1800).
    private fun zone() = DismissZone({ it }, 2000f, 500f, 1800f)

    @Test fun `not revealed while high on the screen`() {
        val z = zone()
        assertTrue(z.update(500f, 400f, 300f, 0f).isEmpty())
        assertFalse(z.revealed)
    }

    @Test fun `reveals when dragged into the lower part`() {
        val z = zone()
        assertEquals(listOf(DismissZone.Change.Revealed), z.update(100f, 1200f, 100f, 0f))
    }

    @Test fun `reveals on a fast downward drag`() {
        val z = zone()
        assertEquals(listOf(DismissZone.Change.Revealed), z.update(100f, 500f, 100f, 900f))
    }

    @Test fun `needs minimum travel to reveal`() {
        val z = zone()
        assertTrue(z.update(100f, 1500f, 5f, 0f).isEmpty())
    }

    @Test fun `captures inside radius and releases only past hysteresis`() {
        val z = zone()
        z.update(100f, 1300f, 100f, 0f)
        assertEquals(listOf(DismissZone.Change.Captured), z.update(500f, 1720f, 100f, 0f))
        assertTrue(z.dismissesOnRelease())
        assertTrue("inside release radius stays captured", z.update(500f, 1690f, 100f, 0f).isEmpty())
        assertEquals(listOf(DismissZone.Change.Released), z.update(500f, 1600f, 100f, 0f))
        assertFalse(z.dismissesOnRelease())
    }

    @Test fun `just outside capture radius does not capture`() {
        val z = zone()
        z.update(100f, 1300f, 100f, 0f)
        assertTrue(z.update(500f, 1800f - 97f, 100f, 0f).isEmpty())
    }

    @Test fun `a stray release at the bottom without the target revealed does not dismiss`() {
        assertFalse(zone().dismissesOnRelease())
    }

    @Test fun `hides again when dragged back up`() {
        val z = zone()
        z.update(100f, 1300f, 100f, 0f)
        assertEquals(listOf(DismissZone.Change.Hidden), z.update(100f, 600f, 100f, 0f))
    }

    @Test fun `scale grows toward the target`() {
        val z = zone()
        assertEquals(1f, z.targetScale(500f, 1000f), 0.001f)
        val mid = z.targetScale(500f, 1800f - 130f)
        assertTrue(mid > 1f && mid < DismissZone.MAX_SCALE)
        assertEquals(DismissZone.MAX_SCALE, z.targetScale(500f, 1800f), 0.001f)
    }
}
