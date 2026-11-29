package com.martins.whisper.onboarding

import com.martins.whisper.ui.PermissionSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingContractTest {

    private fun snapshot(
        mic: Boolean = false,
        overlay: Boolean = false,
        accessibility: Boolean = false,
        notifications: Boolean = false,
    ) = PermissionSnapshot(mic, overlay, accessibility, notifications)

    @Test
    fun `welcome and the try step never block`() {
        assertTrue(OnboardingRules.canAdvance(OnboardingStep.WELCOME, snapshot(), modelInstalled = false))
        assertTrue(OnboardingRules.canAdvance(OnboardingStep.TRY_IT, snapshot(), modelInstalled = false))
    }

    @Test
    fun `required permissions cannot be skipped`() {
        val none = snapshot()
        assertFalse(OnboardingRules.canAdvance(OnboardingStep.ALLOW, none, modelInstalled = true))
        assertFalse(OnboardingRules.canAdvance(OnboardingStep.ALLOW, snapshot(mic = true), true))
        assertFalse(OnboardingRules.canAdvance(OnboardingStep.ALLOW, snapshot(mic = true, overlay = true), true))
        assertFalse(
            OnboardingRules.canAdvance(OnboardingStep.ALLOW, snapshot(mic = true, accessibility = true), true),
        )
    }

    @Test
    fun `notifications are the only optional permission`() {
        val required = snapshot(mic = true, overlay = true, accessibility = true, notifications = false)
        assertTrue(OnboardingRules.requiredPermissionsGranted(required))
        assertTrue(OnboardingRules.canAdvance(OnboardingStep.ALLOW, required, modelInstalled = false))
    }

    @Test
    fun `the model step waits for a real installed model`() {
        val all = snapshot(mic = true, overlay = true, accessibility = true, notifications = true)
        assertFalse(OnboardingRules.canAdvance(OnboardingStep.MODEL, all, modelInstalled = false))
        assertTrue(OnboardingRules.canAdvance(OnboardingStep.MODEL, all, modelInstalled = true))
    }

    @Test
    fun `the restricted settings guide is shown on Android 13 and newer only`() {
        assertFalse(com.martins.whisper.ui.SystemPermissions.needsRestrictedSettingsGuide(32))
        assertTrue(com.martins.whisper.ui.SystemPermissions.needsRestrictedSettingsGuide(33))
        assertEquals(5, OnboardingStep.total)
    }
}
