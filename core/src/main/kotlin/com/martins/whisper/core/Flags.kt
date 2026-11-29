package com.martins.whisper.core

/**
 * Cross-lane feature flags (trunk-based development, owner/ROADMAP.md).
 *
 * Trunk is always releasable: unfinished work ships behind a flag that is **default OFF**, and
 * the user-visible default path never changes until the lane's acceptance passes. A lane may set
 * a flag in tests or a debug-only path; nothing here reads Android APIs, so every module can use
 * it. Wiring a flag to BuildConfig/DataStore is per-lane and must preserve the OFF default.
 *
 * Naming: one flag per user-visible capability, not per implementation detail.
 */
object Flags {

    /** Lane 3 (UX): new onboarding flow (Compose), replaces the current settings-first screen. */
    @Volatile
    var onboardingV2: Boolean = false

    /** Diagnostics view listing every flag and its value (release captain keeps this honest). */
    fun snapshot(): Map<String, Boolean> = linkedMapOf(
        "onboardingV2" to onboardingV2,
    )

    /** Restores every flag to its default-OFF state (tests; never called on the default path). */
    fun reset() {
        onboardingV2 = false
    }
}
