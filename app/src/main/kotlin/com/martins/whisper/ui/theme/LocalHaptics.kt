package com.martins.whisper.ui.theme

import androidx.compose.runtime.compositionLocalOf
import com.martins.whisper.haptics.Haptics
import com.martins.whisper.haptics.NoHaptics

/** UI haptics; provided by MainActivity from the user's haptics setting, silent in previews and tests. */
val LocalHaptics = compositionLocalOf<Haptics> { NoHaptics }
