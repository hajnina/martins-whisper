package com.martins.whisper.debug

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.martins.whisper.haptics.HapticEvent
import com.martins.whisper.haptics.VibratorHaptics
import com.martins.whisper.ui.components.QuietButton
import com.martins.whisper.ui.components.SectionCard
import com.martins.whisper.ui.components.TonalButton
import com.martins.whisper.ui.theme.Spacing

/** What each event is for, shown beside its play button. Debug builds only. */
object HapticsLabCopy {
    fun describe(event: HapticEvent): String = when (event) {
        HapticEvent.PRESS -> "Finger down on the bubble."
        HapticEvent.RECORD_START -> "Recording begins."
        HapticEvent.RECORD_STOP -> "Recording ends, transcription starts."
        HapticEvent.SUCCESS -> "Text was inserted, or a grant or install worked."
        HapticEvent.NOTHING_HEARD -> "Recording held no speech."
        HapticEvent.ERROR -> "Something failed or was rejected."
        HapticEvent.DRAG_START -> "Bubble picked up for dragging."
        HapticEvent.MAGNET_ENTER -> "Bubble enters the dismiss target."
        HapticEvent.MAGNET_LEAVE -> "Bubble leaves the dismiss target."
        HapticEvent.DISMISSED -> "Bubble dropped on the dismiss target."
        HapticEvent.RESTORED -> "Bubble brought back."
        HapticEvent.EDGE_SNAP -> "Bubble settled on a screen edge."
        HapticEvent.TOGGLE_ON -> "A switch turned on."
        HapticEvent.TOGGLE_OFF -> "A switch turned off."
        HapticEvent.BUTTON -> "An ordinary button press."
    }
}

@Composable
fun HapticsLab(onBack: () -> Unit) {
    val context = LocalContext.current
    // Always enabled here: the lab exists to feel every pattern, whatever the user setting says.
    val haptics = remember { VibratorHaptics.from(context) { true } }
    Column(
        modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = Spacing.gutter),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Haptics lab", modifier = Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium)
            QuietButton("Back", onClick = onBack)
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            items(HapticEvent.entries, key = { it.name }) { event ->
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(event.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                HapticsLabCopy.describe(event),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TonalButton("Play") { haptics.play(event) }
                    }
                }
            }
        }
    }
}
