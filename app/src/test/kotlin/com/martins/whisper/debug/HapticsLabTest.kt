package com.martins.whisper.debug

import com.martins.whisper.haptics.HapticEvent
import org.junit.Assert.assertTrue
import org.junit.Test

class HapticsLabTest {
    @Test
    fun `every haptic event has a description for the lab`() {
        HapticEvent.entries.forEach { event ->
            assertTrue("no description for $event", HapticsLabCopy.describe(event).length > 8)
        }
    }
}
