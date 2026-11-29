package com.martins.whisper.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import com.martins.whisper.R
import com.martins.whisper.core.asr.WhisperLanguages
import com.martins.whisper.data.SettingsStore
import com.martins.whisper.haptics.HapticEvent
import com.martins.whisper.ui.theme.LocalHaptics
import com.martins.whisper.ui.theme.Spacing

/** A tonal card; the one container used for every group of content. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    containerColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.surfaceContainer,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = containerColor),
    ) {
        Column(
            modifier = Modifier.padding(Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
            content = content,
        )
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier.padding(horizontal = Spacing.xs),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
    )
}

/** Plays [event] on press, then runs [onClick]. All buttons go through this so haptics are uniform. */
@Composable
fun rememberHapticClick(event: HapticEvent = HapticEvent.BUTTON, onClick: () -> Unit): () -> Unit {
    val haptics = LocalHaptics.current
    return {
        haptics.play(event)
        onClick()
    }
}

@Composable
fun PrimaryButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = rememberHapticClick(onClick = onClick),
        modifier = modifier.heightIn(min = Spacing.touchTarget),
        enabled = enabled,
    ) { Text(text) }
}

@Composable
fun TonalButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    FilledTonalButton(
        onClick = rememberHapticClick(onClick = onClick),
        modifier = modifier.heightIn(min = Spacing.touchTarget),
        enabled = enabled,
    ) { Text(text) }
}

@Composable
fun QuietButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    TextButton(
        onClick = rememberHapticClick(onClick = onClick),
        modifier = modifier.heightIn(min = Spacing.touchTarget),
        enabled = enabled,
    ) { Text(text) }
}

/** A labelled switch row; toggling plays the on/off haptic. */
@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
) {
    val haptics = LocalHaptics.current
    val toggle: (Boolean) -> Unit = { on ->
        haptics.play(if (on) HapticEvent.TOGGLE_ON else HapticEvent.TOGGLE_OFF)
        onCheckedChange(on)
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = Spacing.touchTarget)
            .clickable(role = Role.Switch) { toggle(!checked) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (summary != null) {
                Text(
                    summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(checked = checked, onCheckedChange = toggle)
    }
}

/** Real progress when [fraction] is known, an indeterminate wave otherwise. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun WavyProgress(fraction: Float?, description: String, modifier: Modifier = Modifier) {
    val semanticsModifier = modifier
        .fillMaxWidth()
        .semantics { contentDescription = description }
    if (fraction == null) {
        LinearWavyProgressIndicator(modifier = semanticsModifier)
    } else {
        LinearWavyProgressIndicator(progress = { fraction }, modifier = semanticsModifier)
    }
}

/** Display name of a language code: native name and code, or the auto-detect label. */
@Composable
fun languageLabel(code: String): String {
    if (code == SettingsStore.LANGUAGE_AUTO) return stringResource(R.string.language_auto)
    val language = WhisperLanguages.byCode(code) ?: return code
    return language.nativeLabel()
}

/**
 * The one language picker, used by onboarding and settings: auto-detect plus every whisper
 * language, searchable.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LanguagePickerSheet(
    selected: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        LanguagePickerContent(selected = selected, onSelect = onSelect)
    }
}

/** The searchable list inside the sheet, separate so it can be tested without a window. */
@Composable
fun LanguagePickerContent(selected: String, onSelect: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    val auto = stringResource(R.string.language_auto)
    val entries = remember(query, auto) {
        val all = listOf(SettingsStore.LANGUAGE_AUTO to auto) +
            WhisperLanguages.all.map { it.code to it.nativeLabel() + " \u00b7 " + it.englishName }
        val q = query.trim()
        if (q.isEmpty()) all else all.filter { it.second.contains(q, ignoreCase = true) || it.first.equals(q, true) }
    }
    val haptics = LocalHaptics.current
    Column(modifier = Modifier.padding(horizontal = Spacing.gutter)) {
        Text(stringResource(R.string.language_title), style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = Spacing.md),
            singleLine = true,
            label = { Text(stringResource(R.string.language_search)) },
        )
        LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
            items(entries, key = { it.first }) { (code, label) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = Spacing.touchTarget)
                        .clickable(role = Role.RadioButton) {
                            haptics.play(HapticEvent.BUTTON)
                            onSelect(code)
                        }
                        .padding(vertical = Spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        label,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = if (code == selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}
