package com.martins.whisper.ui.home

import com.martins.whisper.dictation.DictationState
import com.martins.whisper.ui.PermissionSnapshot

/** The thing a one-tap fix does. Also the deep-link vocabulary of [com.martins.whisper.MainActivity.EXTRA_FIX]. */
enum class Fix(val linkId: String) {
    GRANT_MIC("mic"),
    GRANT_OVERLAY("overlay"),
    ACCESSIBILITY_GUIDE("accessibility"),
    GET_MODEL("model"),
    START_BUBBLE("bubble"),
    SHOW_BUBBLE("show_bubble"),
    ;

    companion object {
        fun fromLink(id: String?): Fix? = entries.firstOrNull { it.linkId == id }
    }
}

enum class ReadinessItem { MICROPHONE, OVERLAY, ACCESSIBILITY, MODEL, BUBBLE }

/** What the real world looks like right now. Nothing here is assumed; every field is read live. */
data class ReadinessInput(
    val permissions: PermissionSnapshot,
    val modelInstalled: Boolean,
    /** 0..1 while the selected model downloads or imports, null when idle or indeterminate. */
    val modelProgress: Float? = null,
    val modelBusy: Boolean = false,
    /** The user wants the floating bubble (SettingsStore.overlayEnabled). */
    val bubbleEnabled: Boolean,
    /** The bubble was dismissed and stays hidden until the next screen lock. */
    val bubbleHidden: Boolean = false,
)

data class ReadinessCheck(val item: ReadinessItem, val ok: Boolean, val fix: Fix?)

enum class Headline { FIX_NEEDED, DOWNLOADING, BUBBLE_OFF, BUBBLE_HIDDEN, READY }

data class Readiness(
    val checks: List<ReadinessCheck>,
    val headline: Headline,
    /** The next fix to offer on the hero; null when nothing can be fixed by a tap (downloading, ready). */
    val primaryFix: Fix?,
    val modelProgress: Float?,
) {
    val isReady: Boolean get() = headline == Headline.READY
    fun check(item: ReadinessItem): ReadinessCheck = checks.first { it.item == item }
}

/**
 * The home screen never says "Ready" unless every check is green. Order matters: the first failing
 * check is the one the hero offers to fix.
 */
object ReadinessRules {

    fun evaluate(input: ReadinessInput): Readiness {
        val perm = input.permissions
        val checks = listOf(
            ReadinessCheck(ReadinessItem.MICROPHONE, perm.microphone, Fix.GRANT_MIC.takeUnless { perm.microphone }),
            ReadinessCheck(ReadinessItem.OVERLAY, perm.overlay, Fix.GRANT_OVERLAY.takeUnless { perm.overlay }),
            ReadinessCheck(
                ReadinessItem.ACCESSIBILITY,
                perm.accessibility,
                Fix.ACCESSIBILITY_GUIDE.takeUnless { perm.accessibility },
            ),
            ReadinessCheck(
                ReadinessItem.MODEL,
                input.modelInstalled,
                Fix.GET_MODEL.takeUnless { input.modelInstalled || input.modelBusy },
            ),
            ReadinessCheck(
                ReadinessItem.BUBBLE,
                input.bubbleEnabled && !input.bubbleHidden,
                when {
                    !input.bubbleEnabled -> Fix.START_BUBBLE
                    input.bubbleHidden -> Fix.SHOW_BUBBLE
                    else -> null
                },
            ),
        )
        val firstPermissionFix = checks.firstOrNull { !it.ok && it.item != ReadinessItem.MODEL && it.item != ReadinessItem.BUBBLE }
        val modelCheck = checks.first { it.item == ReadinessItem.MODEL }
        val bubble = checks.first { it.item == ReadinessItem.BUBBLE }
        return when {
            firstPermissionFix != null -> Readiness(checks, Headline.FIX_NEEDED, firstPermissionFix.fix, input.modelProgress)
            !modelCheck.ok && input.modelBusy -> Readiness(checks, Headline.DOWNLOADING, null, input.modelProgress)
            !modelCheck.ok -> Readiness(checks, Headline.FIX_NEEDED, modelCheck.fix, null)
            !input.bubbleEnabled -> Readiness(checks, Headline.BUBBLE_OFF, bubble.fix, null)
            input.bubbleHidden -> Readiness(checks, Headline.BUBBLE_HIDDEN, bubble.fix, null)
            else -> Readiness(checks, Headline.READY, null, null)
        }
    }
}

/** How the last dictation outcome is shown. A clipboard fallback is never presented as success. */
sealed interface Outcome {
    data object Idle : Outcome
    data class Busy(val label: String) : Outcome
    data object Inserted : Outcome
    data object Copied : Outcome
    data class NothingHeard(val message: String) : Outcome
    data class Failed(val message: String, val fix: Fix?) : Outcome
}

object OutcomeRules {

    /** The service publishes this exact message when text went to the clipboard instead of the field. */
    const val CLIPBOARD_MESSAGE = "Transcript copied to clipboard"

    fun from(state: DictationState): Outcome = when (state) {
        DictationState.Idle -> Outcome.Idle
        is DictationState.Loading -> Outcome.Busy(state.label)
        is DictationState.Recording -> Outcome.Busy("")
        is DictationState.Processing -> Outcome.Busy(state.label)
        is DictationState.Success ->
            if (state.message.contains("clipboard", ignoreCase = true)) Outcome.Copied else Outcome.Inserted
        is DictationState.NothingHeard -> Outcome.NothingHeard(state.message)
        is DictationState.Error -> Outcome.Failed(state.message, fixFor(state.message))
    }

    /** Deep link for an error message from the service, so the error button goes to the fix. */
    fun fixFor(message: String): Fix? {
        val text = message.lowercase()
        return when {
            "model" in text -> Fix.GET_MODEL
            "microphone" in text || "mic " in text || text.endsWith("mic") || "audio" in text || "record" in text -> Fix.GRANT_MIC
            "accessib" in text -> Fix.ACCESSIBILITY_GUIDE
            "overlay" in text || "draw over" in text -> Fix.GRANT_OVERLAY
            else -> null
        }
    }
}
