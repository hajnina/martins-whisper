package com.martins.whisper.ui.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.martins.whisper.R
import com.martins.whisper.dictation.DictationState
import com.martins.whisper.ui.MainUiState
import com.martins.whisper.ui.components.PrimaryButton
import com.martins.whisper.ui.components.QuietButton
import com.martins.whisper.ui.components.SectionCard
import com.martins.whisper.ui.components.SectionTitle
import com.martins.whisper.ui.components.TonalButton
import com.martins.whisper.ui.components.WavyProgress
import com.martins.whisper.ui.components.languageLabel
import com.martins.whisper.ui.components.rememberHapticClick
import com.martins.whisper.ui.theme.Sizes
import com.martins.whisper.ui.theme.Spacing

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalAnimationApi::class)
@Composable
fun HomeScreen(
    state: MainUiState,
    dictation: DictationState,
    lastTranscript: String?,
    onFix: (Fix) -> Unit,
    onHideBubble: () -> Unit,
    onOpenSettings: () -> Unit,
    onPickLanguage: () -> Unit,
    onCopy: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val outcome = OutcomeRules.from(dictation)
    val enterSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val exitSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    Column(
        modifier = modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Spacing.gutter, vertical = Spacing.lg),
        verticalArrangement = Arrangement.spacedBy(Spacing.lg),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.app_name),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.headlineMedium,
            )
            IconButton(onClick = rememberHapticClick(onClick = onOpenSettings), modifier = Modifier.size(Spacing.touchTarget)) {
                Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.cd_settings))
            }
        }

        Hero(state = state, outcome = outcome, onFix = onFix, onHideBubble = onHideBubble)

        AnimatedContent(
            targetState = !state.readiness.isReady,
            transitionSpec = {
                fadeIn(enterSpec) togetherWith
                    fadeOut(exitSpec)
            },
            label = "readiness",
        ) { needsFix ->
            if (needsFix) ReadinessList(state = state, onFix = onFix)
        }

        LastDictationCard(outcome = outcome, transcript = lastTranscript, onCopy = onCopy, onFix = onFix)

        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            AssistChip(
                onClick = rememberHapticClick(onClick = onPickLanguage),
                label = { Text(languageLabel(state.languageCode)) },
            )
            AssistChip(
                onClick = rememberHapticClick(onClick = onOpenSettings),
                label = { Text(state.modelName) },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Hero(
    state: MainUiState,
    outcome: Outcome,
    onFix: (Fix) -> Unit,
    onHideBubble: () -> Unit,
) {
    val readiness = state.readiness
    val ready = readiness.isReady
    val enterSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val exitSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    val error = !ready && readiness.headline == Headline.FIX_NEEDED
    val container = when {
        error -> MaterialTheme.colorScheme.secondaryContainer
        ready -> MaterialTheme.colorScheme.tertiaryContainer
        else -> MaterialTheme.colorScheme.primaryContainer
    }
    val content = when {
        error -> MaterialTheme.colorScheme.onSecondaryContainer
        ready -> MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.onPrimaryContainer
    }
    SectionCard(containerColor = container) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.lg)) {
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = if (ready) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                contentColor = if (ready) MaterialTheme.colorScheme.onTertiary else MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(Sizes.heroIcon),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painterResource(R.drawable.ic_mic_notification),
                        contentDescription = null,
                        modifier = Modifier.size(Sizes.icon),
                    )
                }
            }
            val busy = outcome as? Outcome.Busy
            AnimatedContent(
                targetState = heroKey(readiness.headline, readiness.primaryFix, busy != null),
                transitionSpec = {
                    fadeIn(enterSpec) togetherWith
                        fadeOut(exitSpec)
                },
                label = "hero-text",
                modifier = Modifier.weight(1f),
            ) { _ ->
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    Text(heroTitle(readiness, busy), style = MaterialTheme.typography.titleLarge, color = content)
                    Text(heroBody(readiness, busy), style = MaterialTheme.typography.bodyMedium, color = content)
                }
            }
        }
        if (readiness.headline == Headline.DOWNLOADING) {
            WavyProgress(
                fraction = readiness.modelProgress,
                description = stringResource(R.string.cd_model_progress),
            )
        }
        val fix = readiness.primaryFix
        if (fix != null) {
            PrimaryButton(fix.action(), modifier = Modifier.fillMaxWidth()) { onFix(fix) }
        } else if (ready) {
            TonalButton(stringResource(R.string.hero_hide_bubble), modifier = Modifier.fillMaxWidth(), onClick = onHideBubble)
        }
    }
}

private fun heroKey(headline: Headline, fix: Fix?, busy: Boolean): String = "$headline/$fix/$busy"

@Composable
private fun heroTitle(readiness: Readiness, busy: Outcome.Busy?): String = when {
    readiness.isReady && busy != null -> if (busy.label.isEmpty()) stringResource(R.string.hero_listening) else busy.label
    readiness.isReady -> stringResource(R.string.hero_ready_title)
    readiness.headline == Headline.DOWNLOADING -> stringResource(R.string.hero_downloading_title)
    else -> readiness.primaryFix?.title().orEmpty()
}

@Composable
private fun heroBody(readiness: Readiness, busy: Outcome.Busy?): String = when {
    readiness.isReady && busy != null -> stringResource(R.string.hero_busy_body)
    readiness.isReady -> stringResource(R.string.hero_ready_body)
    readiness.headline == Headline.DOWNLOADING -> stringResource(R.string.hero_downloading_body)
    else -> readiness.primaryFix?.body().orEmpty()
}

@Composable
private fun ReadinessList(state: MainUiState, onFix: (Fix) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        SectionTitle(stringResource(R.string.readiness_title))
        SectionCard {
            state.readiness.checks.forEach { check ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                ) {
                    val okDescription = stringResource(if (check.ok) R.string.cd_check_ok else R.string.cd_check_missing)
                    Icon(
                        if (check.ok) Icons.Filled.Check else Icons.Filled.Warning,
                        contentDescription = null,
                        modifier = Modifier
                            .size(Sizes.icon)
                            .semantics { contentDescription = okDescription },
                        tint = if (check.ok) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
                    )
                    Text(
                        check.item.label(),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    val fix = check.fix
                    if (fix != null) QuietButton(fix.action()) { onFix(fix) }
                }
            }
        }
    }
}

@Composable
private fun LastDictationCard(
    outcome: Outcome,
    transcript: String?,
    onCopy: (String) -> Unit,
    onFix: (Fix) -> Unit,
) {
    val hasOutcome = outcome is Outcome.Copied || outcome is Outcome.NothingHeard || outcome is Outcome.Failed
    if (transcript == null && !hasOutcome) return
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        SectionTitle(stringResource(R.string.last_dictation_title))
        SectionCard {
            when (outcome) {
                is Outcome.Copied -> OutcomeLine(
                    stringResource(R.string.outcome_copied_title),
                    stringResource(R.string.outcome_copied_body),
                    problem = true,
                )
                is Outcome.NothingHeard -> OutcomeLine(stringResource(R.string.outcome_nothing_heard), outcome.message, problem = false)
                is Outcome.Failed -> {
                    OutcomeLine(stringResource(R.string.outcome_failed_title), outcome.message, problem = true)
                    outcome.fix?.let { fix -> TonalButton(fix.action()) { onFix(fix) } }
                }
                else -> Unit
            }
            if (transcript != null) {
                Text(transcript, style = MaterialTheme.typography.bodyLarge)
                QuietButton(stringResource(R.string.action_copy)) { onCopy(transcript) }
            }
        }
    }
}

@Composable
private fun OutcomeLine(title: String, body: String, problem: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            color = if (problem) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
