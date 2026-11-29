package com.martins.whisper.dictation

sealed interface DictationState {
    data object Idle : DictationState
    data class Loading(val label: String = "Loading model…") : DictationState
    data class Recording(
        val elapsedMs: Long,
        val level: Float,
        val speechDetected: Boolean,
    ) : DictationState
    data class Processing(val label: String = "Transcribing…") : DictationState
    data class Success(val message: String) : DictationState

    /** Silence, no speech energy, or an empty / hallucinated transcript. Not a failure. */
    data class NothingHeard(val message: String = "Didn't catch that") : DictationState
    data class Error(val message: String) : DictationState

    val isBusy: Boolean
        get() = this !is Idle && this !is Success && this !is NothingHeard && this !is Error

    val overlayExpanded: Boolean
        get() = this !is Idle
}
