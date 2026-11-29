package com.martins.whisper.onboarding

import android.content.Context
import com.martins.whisper.data.SettingsStore
import com.martins.whisper.ui.PermissionSnapshot

/**
 * Onboarding is five beats. Pure data so the rules can be tested without Compose.
 *
 * 1. WELCOME: what the app does, pick the language (this also starts the model download).
 * 2. ALLOW: one checklist for microphone, overlay and accessibility (plus optional notifications).
 * 3. MODEL: the download that began in the background, with real progress.
 * 4. TRY_IT: a practice field.
 * 5. DONE.
 */
enum class OnboardingStep {
    WELCOME,
    ALLOW,
    MODEL,
    TRY_IT,
    DONE,
    ;

    val index: Int get() = ordinal

    companion object {
        val total: Int = entries.size
    }
}

object OnboardingRules {
    fun stepAfter(step: OnboardingStep): OnboardingStep? =
        OnboardingStep.entries.getOrNull(step.ordinal + 1)

    fun stepBefore(step: OnboardingStep): OnboardingStep? =
        OnboardingStep.entries.getOrNull(step.ordinal - 1)

    fun progressLabel(step: OnboardingStep): String =
        "${step.index + 1}/${OnboardingStep.total}"

    /** Required permissions can never be skipped; notifications are the only optional one. */
    fun requiredPermissionsGranted(snapshot: PermissionSnapshot): Boolean =
        snapshot.microphone && snapshot.overlay && snapshot.accessibility

    fun canAdvance(step: OnboardingStep, snapshot: PermissionSnapshot, modelInstalled: Boolean): Boolean =
        when (step) {
            OnboardingStep.WELCOME -> true
            OnboardingStep.ALLOW -> requiredPermissionsGranted(snapshot)
            OnboardingStep.MODEL -> modelInstalled
            OnboardingStep.TRY_IT -> true
            OnboardingStep.DONE -> true
        }
}

class OnboardingStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(SettingsStore.PREFS_NAME, Context.MODE_PRIVATE)

    fun isCompleted(): Boolean = prefs.getBoolean(KEY_COMPLETED, false)

    fun markCompleted() = prefs.edit().putBoolean(KEY_COMPLETED, true).apply()

    fun reset() = prefs.edit().remove(KEY_COMPLETED).apply()

    companion object {
        const val KEY_COMPLETED = "onboarding_completed_v1"
    }
}
