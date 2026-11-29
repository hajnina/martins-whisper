package com.martins.whisper.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.martins.whisper.R
import com.martins.whisper.ui.MainUiState
import com.martins.whisper.ui.ModelBrowserState
import com.martins.whisper.ui.ModelPresentation
import com.martins.whisper.ui.ModelTransfer
import com.martins.whisper.ui.components.PrimaryButton
import com.martins.whisper.ui.components.QuietButton
import com.martins.whisper.ui.components.SectionCard
import com.martins.whisper.ui.components.TonalButton
import com.martins.whisper.ui.components.WavyProgress
import com.martins.whisper.ui.components.languageLabel
import com.martins.whisper.ui.components.rememberHapticClick
import com.martins.whisper.ui.home.Fix
import com.martins.whisper.ui.home.ReadinessItem
import com.martins.whisper.ui.home.action
import com.martins.whisper.ui.home.label
import com.martins.whisper.ui.theme.Sizes
import com.martins.whisper.ui.theme.Spacing

class OnboardingActions(
    val onPickLanguage: () -> Unit,
    val onFix: (Fix) -> Unit,
    /** Starts the background model download; safe to call repeatedly. */
    val onStartModel: () -> Unit,
    val onStartBubble: () -> Unit,
    val onFinish: () -> Unit,
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun OnboardingScreen(
    state: MainUiState,
    models: ModelBrowserState,
    actions: OnboardingActions,
    modifier: Modifier = Modifier,
) {
    var step by rememberSaveable { mutableStateOf(OnboardingStep.WELCOME) }
    val enterSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val exitSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    val canAdvance = OnboardingRules.canAdvance(step, state.permissions, state.modelInstalled)
    BackHandler(enabled = OnboardingRules.stepBefore(step) != null) {
        OnboardingRules.stepBefore(step)?.let { step = it }
    }
    Column(
        modifier = modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = Spacing.gutter, vertical = Spacing.lg),
        verticalArrangement = Arrangement.spacedBy(Spacing.lg),
    ) {
        Text(
            OnboardingRules.progressLabel(step),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.semantics {
                contentDescription = "${step.index + 1} / ${OnboardingStep.total}"
            },
        )
        AnimatedContent(
            targetState = step,
            modifier = Modifier.weight(1f),
            transitionSpec = {
                fadeIn(enterSpec) togetherWith
                    fadeOut(exitSpec)
            },
            label = "onboarding-step",
        ) { current ->
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Spacing.lg),
            ) {
                when (current) {
                    OnboardingStep.WELCOME -> WelcomeStep(state, actions)
                    OnboardingStep.ALLOW -> AllowStep(state, actions)
                    OnboardingStep.MODEL -> ModelStep(state, models, actions)
                    OnboardingStep.TRY_IT -> TryItStep()
                    OnboardingStep.DONE -> DoneStep()
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            OnboardingRules.stepBefore(step)?.let { previous ->
                QuietButton(stringResource(R.string.onb_back)) { step = previous }
            }
            val next = OnboardingRules.stepAfter(step)
            PrimaryButton(
                text = stringResource(if (next == null) R.string.onb_finish else R.string.onb_next),
                modifier = Modifier.weight(1f),
                enabled = canAdvance,
            ) {
                when {
                    next == null -> actions.onFinish()
                    step == OnboardingStep.WELCOME -> {
                        // The download runs while the user grants permissions.
                        actions.onStartModel()
                        step = next
                    }
                    next == OnboardingStep.TRY_IT -> {
                        actions.onStartBubble()
                        step = next
                    }
                    else -> step = next
                }
            }
        }
    }
}

@Composable
private fun StepTitle(title: String, body: String) {
    Text(title, style = MaterialTheme.typography.displaySmall)
    Text(body, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun WelcomeStep(state: MainUiState, actions: OnboardingActions) {
    StepTitle(stringResource(R.string.onb_welcome_title), stringResource(R.string.privacy_note))
    Text(stringResource(R.string.onb_language_prompt), style = MaterialTheme.typography.titleMedium)
    AssistChip(
        onClick = rememberHapticClick(onClick = actions.onPickLanguage),
        label = { Text(languageLabel(state.languageCode)) },
    )
}

@Composable
private fun AllowStep(state: MainUiState, actions: OnboardingActions) {
    StepTitle(stringResource(R.string.onb_allow_title), stringResource(R.string.onb_allow_body))
    SectionCard {
        state.readiness.checks
            .filter { it.item != ReadinessItem.MODEL && it.item != ReadinessItem.BUBBLE }
            .forEach { check ->
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = Spacing.touchTarget),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                ) {
                    Icon(
                        if (check.ok) Icons.Filled.Check else Icons.Filled.Warning,
                        contentDescription = stringResource(if (check.ok) R.string.cd_check_ok else R.string.cd_check_missing),
                        modifier = Modifier.size(Sizes.icon),
                        tint = if (check.ok) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
                    )
                    Text(check.item.label(), modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    val fix = check.fix
                    if (fix != null) TonalButton(fix.action()) { actions.onFix(fix) }
                }
            }
    }
}

@Composable
private fun ModelStep(state: MainUiState, models: ModelBrowserState, actions: OnboardingActions) {
    StepTitle(stringResource(R.string.onb_model_title), stringResource(R.string.onb_model_body))
    SectionCard {
        val transfer = models.transfer
        when {
            state.modelInstalled -> Text(
                stringResource(R.string.onb_model_ready, state.modelName),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.tertiary,
            )
            transfer is ModelTransfer.Download -> {
                Text(ModelPresentation.transferLabel(transfer, state.modelName), style = MaterialTheme.typography.bodyMedium)
                WavyProgress(transfer.fraction, stringResource(R.string.cd_model_progress))
            }
            else -> {
                Text(
                    models.error?.let { stringResource(R.string.model_failed, it) } ?: stringResource(R.string.fix_model_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (models.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                )
                PrimaryButton(stringResource(R.string.onb_model_start)) { actions.onStartModel() }
            }
        }
    }
}

@Composable
private fun TryItStep() {
    StepTitle(stringResource(R.string.onb_try_title), stringResource(R.string.onb_try_body))
    var text by rememberSaveable { mutableStateOf("") }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.onb_try_field)) },
        minLines = 3,
    )
}

@Composable
private fun DoneStep() {
    StepTitle(stringResource(R.string.onb_done_title), stringResource(R.string.onb_done_body))
}
