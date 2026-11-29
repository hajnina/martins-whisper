package com.martins.whisper.overlay

import com.martins.whisper.dictation.DictationState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BubbleSpecsTest {
    private val all = listOf(
        DictationState.Idle, DictationState.Loading(), DictationState.Recording(0, 0f, false),
        DictationState.Processing(), DictationState.Success("Inserted"), DictationState.NothingHeard(),
        DictationState.Error("boom"),
    )

    @Test fun `every state has a description and the working states spin`() {
        all.forEach { assertTrue(BubbleSpecs.of(it).contentDescription.isNotBlank()) }
        assertTrue(BubbleSpecs.of(DictationState.Loading()).spins)
        assertTrue(BubbleSpecs.of(DictationState.Processing()).spins)
        assertFalse(BubbleSpecs.of(DictationState.Idle).spins)
    }

    @Test fun `result states have distinct shapes from idle`() {
        val idle = BubbleSpecs.of(DictationState.Idle).shape
        assertEquals(BubbleShape.Circle, idle)
        listOf(DictationState.Success("x"), DictationState.NothingHeard(), DictationState.Error("e"), DictationState.Processing())
            .forEach { assertNotEquals(idle, BubbleSpecs.of(it).shape) }
    }

    @Test fun `only fluid circle states draw the ring`() {
        all.forEach { s -> if (BubbleSpecs.of(s).fluid) assertEquals(BubbleShape.Circle, BubbleSpecs.of(s).shape) }
    }

    @Test fun `sensors run only from recording to the result`() {
        assertTrue(BubbleSpecs.isDictating(DictationState.Recording(0, 0f, false)))
        assertTrue(BubbleSpecs.isDictating(DictationState.Processing()))
        listOf(DictationState.Idle, DictationState.Loading(), DictationState.Success("x"),
            DictationState.NothingHeard(), DictationState.Error("e")).forEach { assertFalse(BubbleSpecs.isDictating(it)) }
    }
}
