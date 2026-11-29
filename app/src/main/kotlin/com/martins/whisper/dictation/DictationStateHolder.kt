package com.martins.whisper.dictation

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Single source of truth for what dictation is doing. Written by DictationService only;
 * overlay, notification and every Compose screen collect it. The dictated text never leaves
 * the process: [lastTranscript] replaces the old implicit ACTION_TRANSCRIPT broadcast.
 */
object DictationStateHolder {
    private val _state = MutableStateFlow<DictationState>(DictationState.Idle)
    val state: StateFlow<DictationState> = _state.asStateFlow()

    private val _lastTranscript = MutableStateFlow<String?>(null)
    val lastTranscript: StateFlow<String?> = _lastTranscript.asStateFlow()

    fun publish(state: DictationState) {
        _state.value = state
    }

    fun publishTranscript(text: String) {
        _lastTranscript.value = text
    }

    /** Back to Idle and forget the last transcript (service destroyed, tests). */
    fun reset() {
        _state.value = DictationState.Idle
        _lastTranscript.value = null
    }
}
