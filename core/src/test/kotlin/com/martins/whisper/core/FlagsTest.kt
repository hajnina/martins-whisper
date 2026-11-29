package com.martins.whisper.core

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FlagsTest {

    @After
    fun tearDown() {
        Flags.reset()
    }

    @Test
    fun `every feature flag is OFF by default so trunk stays releasable`() {
        Flags.reset()
        val values = Flags.snapshot()
        assertEquals(mapOf("onboardingV2" to false), values)
        assertFalse(Flags.onboardingV2)
    }

    @Test
    fun `reset restores the default-OFF contract`() {
        Flags.onboardingV2 = true
        assertTrue(Flags.snapshot().getValue("onboardingV2"))

        Flags.reset()

        assertTrue(Flags.snapshot().values.none { it })
    }
}
