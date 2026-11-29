package com.martins.whisper.ui.settings

import androidx.compose.runtime.Composable

/**
 * Seams filled only by the debug source set. In release builds [hapticsLab] stays null, so the
 * Advanced section shows no Haptics lab entry.
 */
object DebugHooks {
    @Volatile
    var hapticsLab: (@Composable (onBack: () -> Unit) -> Unit)? = null
}
