package com.martins.whisper.ui.home

import com.martins.whisper.dictation.DictationState
import com.martins.whisper.ui.PermissionSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadinessTest {

    private fun input(
        mic: Boolean = true,
        overlay: Boolean = true,
        accessibility: Boolean = true,
        modelInstalled: Boolean = true,
        modelBusy: Boolean = false,
        progress: Float? = null,
        bubbleEnabled: Boolean = true,
        hidden: Boolean = false,
    ) = ReadinessInput(
        permissions = PermissionSnapshot(mic, overlay, accessibility, notifications = false),
        modelInstalled = modelInstalled,
        modelProgress = progress,
        modelBusy = modelBusy,
        bubbleEnabled = bubbleEnabled,
        bubbleHidden = hidden,
    )

    @Test
    fun `ready only when every check is green`() {
        val result = ReadinessRules.evaluate(input())
        assertEquals(Headline.READY, result.headline)
        assertTrue(result.isReady)
        assertNull(result.primaryFix)
        assertTrue(result.checks.all { it.ok })
    }

    @Test
    fun `missing microphone is fixed first`() {
        val result = ReadinessRules.evaluate(input(mic = false, overlay = false, accessibility = false))
        assertEquals(Headline.FIX_NEEDED, result.headline)
        assertEquals(Fix.GRANT_MIC, result.primaryFix)
        assertFalse(result.isReady)
    }

    @Test
    fun `fixes follow the order microphone, overlay, accessibility`() {
        assertEquals(Fix.GRANT_OVERLAY, ReadinessRules.evaluate(input(overlay = false, accessibility = false)).primaryFix)
        assertEquals(Fix.ACCESSIBILITY_GUIDE, ReadinessRules.evaluate(input(accessibility = false)).primaryFix)
    }

    @Test
    fun `accessibility off is never reported as ready`() {
        val result = ReadinessRules.evaluate(input(accessibility = false))
        assertFalse(result.isReady)
        assertFalse(result.check(ReadinessItem.ACCESSIBILITY).ok)
    }

    @Test
    fun `missing model offers the download`() {
        val result = ReadinessRules.evaluate(input(modelInstalled = false))
        assertEquals(Headline.FIX_NEEDED, result.headline)
        assertEquals(Fix.GET_MODEL, result.primaryFix)
    }

    @Test
    fun `a running download shows progress instead of a fix`() {
        val result = ReadinessRules.evaluate(input(modelInstalled = false, modelBusy = true, progress = 0.4f))
        assertEquals(Headline.DOWNLOADING, result.headline)
        assertNull(result.primaryFix)
        assertEquals(0.4f, result.modelProgress)
        assertFalse(result.isReady)
    }

    @Test
    fun `permissions outrank the model download`() {
        val result = ReadinessRules.evaluate(input(mic = false, modelInstalled = false, modelBusy = true))
        assertEquals(Fix.GRANT_MIC, result.primaryFix)
    }

    @Test
    fun `bubble off and bubble hidden are not ready`() {
        val off = ReadinessRules.evaluate(input(bubbleEnabled = false))
        assertEquals(Headline.BUBBLE_OFF, off.headline)
        assertEquals(Fix.START_BUBBLE, off.primaryFix)

        val hidden = ReadinessRules.evaluate(input(hidden = true))
        assertEquals(Headline.BUBBLE_HIDDEN, hidden.headline)
        assertEquals(Fix.SHOW_BUBBLE, hidden.primaryFix)
    }

    @Test
    fun `deep link ids round trip`() {
        Fix.entries.forEach { assertEquals(it, Fix.fromLink(it.linkId)) }
        assertNull(Fix.fromLink("nope"))
        assertNull(Fix.fromLink(null))
    }

    @Test
    fun `a clipboard fallback is not reported as success`() {
        assertEquals(Outcome.Copied, OutcomeRules.from(DictationState.Copied()))
        assertEquals(Outcome.Inserted, OutcomeRules.from(DictationState.Success("Inserted")))
        // Wording no longer decides: a Success that mentions the clipboard is still a Success.
        assertEquals(Outcome.Inserted, OutcomeRules.from(DictationState.Success("clipboard")))
    }

    @Test
    fun `errors deep link to the fix`() {
        assertEquals(Fix.GET_MODEL, OutcomeRules.fixFor("Model file is missing"))
        assertEquals(Fix.GRANT_MIC, OutcomeRules.fixFor("Microphone permission required"))
        assertEquals(Fix.ACCESSIBILITY_GUIDE, OutcomeRules.fixFor("Accessibility service is off"))
        assertEquals(Fix.GRANT_OVERLAY, OutcomeRules.fixFor("Enable display over other apps (overlay)"))
        assertNull(OutcomeRules.fixFor("something odd"))
        val failed = OutcomeRules.from(DictationState.Error("Model not installed")) as Outcome.Failed
        assertEquals(Fix.GET_MODEL, failed.fix)
    }
}
