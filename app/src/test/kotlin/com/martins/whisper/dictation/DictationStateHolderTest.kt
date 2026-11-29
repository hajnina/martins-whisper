package com.martins.whisper.dictation

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DictationStateHolderTest {

    @After
    fun tearDown() {
        DictationStateHolder.reset()
    }

    @Test
    fun `starts idle with no transcript`() {
        DictationStateHolder.reset()
        assertEquals(DictationState.Idle, DictationStateHolder.state.value)
        assertNull(DictationStateHolder.lastTranscript.value)
    }

    @Test
    fun `publish replaces the current state`() {
        DictationStateHolder.publish(DictationState.NothingHeard())
        assertEquals(DictationState.NothingHeard(), DictationStateHolder.state.value)
        DictationStateHolder.publish(DictationState.Success("Inserted"))
        assertEquals(DictationState.Success("Inserted"), DictationStateHolder.state.value)
    }

    @Test
    fun `transcript survives going idle and is cleared by reset`() {
        DictationStateHolder.publishTranscript("hello")
        DictationStateHolder.publish(DictationState.Idle)
        assertEquals("hello", DictationStateHolder.lastTranscript.value)
        DictationStateHolder.reset()
        assertNull(DictationStateHolder.lastTranscript.value)
    }
}
