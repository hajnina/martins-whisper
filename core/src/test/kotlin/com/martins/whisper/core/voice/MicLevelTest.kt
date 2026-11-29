package com.martins.whisper.core.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MicLevelTest {

    @Test fun `dBFS mapping has a floor and a ceiling`() {
        assertEquals(0f, MicLevel.fromRms(0f), 0f)
        assertEquals(0f, MicLevel.fromRms(0.001f), 1e-4f) // -60 dB
        assertEquals(1f, MicLevel.fromRms(0.5f), 0f)
        assertEquals(0.5f, MicLevel.fromRms(0.02371f), 0.01f) // -32.5 dB
        assertTrue("quiet speech (-42 dB) still moves", MicLevel.fromRms(0.008f) > 0.2f)
        assertEquals(0f, MicLevel.fromRms(Float.NaN), 0f)
    }

    @Test fun `follower attacks fast and releases slower then snaps to zero`() {
        val f = LevelFollower()
        repeat(6) { f.update(1f, 1f / 60f) } // 100 ms
        assertTrue("attack ${f.value}", f.value > 0.9f)
        repeat(6) { f.update(0f, 1f / 60f) }
        assertTrue("release ${f.value}", f.value in 0.4f..0.8f)
        repeat(120) { f.update(0f, 1f / 60f) }
        assertEquals(0f, f.value, 0f)
    }
}
