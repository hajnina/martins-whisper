package com.martins.whisper.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import com.martins.whisper.BuildConfig
import com.martins.whisper.R
import com.martins.whisper.core.ComputeBackend
import com.martins.whisper.ui.MainUiState
import com.martins.whisper.ui.ModelBrowserState
import com.martins.whisper.ui.ModelPresentation
import com.martins.whisper.ui.ModelRow
import com.martins.whisper.ui.ModelTransfer
import com.martins.whisper.ui.components.QuietButton
import com.martins.whisper.ui.components.SectionCard
import com.martins.whisper.ui.components.SectionTitle
import com.martins.whisper.ui.components.SwitchRow
import com.martins.whisper.ui.components.TonalButton
import com.martins.whisper.ui.components.WavyProgress
import com.martins.whisper.ui.components.languageLabel
import com.martins.whisper.ui.components.rememberHapticClick
import com.martins.whisper.ui.home.ReadinessItem
import com.martins.whisper.ui.home.action
import com.martins.whisper.ui.home.Fix
import com.martins.whisper.ui.home.label
import com.martins.whisper.ui.theme.LocalHaptics
import com.martins.whisper.ui.theme.Spacing
import com.martins.whisper.haptics.HapticEvent

/** Everything the settings screen can ask for; MainActivity wires these to the ViewModel. */
class SettingsActions(
    val onBack: () -> Unit,
    val onFix: (Fix) -> Unit,
    val onPickLanguage: () -> Unit,
    val onSelectModel: (String) -> Unit,
    val onDownloadModel: (String) -> Unit,
    val onImportModel: (id: String, uri: android.net.Uri) -> Unit,
    val onImportCustomModel: (android.net.Uri) -> Unit,
    val onDeleteModel: (String) -> Unit,
    val onDismissModelMessage: () -> Unit,
    val onSetBootStart: (Boolean) -> Unit,
    val onSetIdleUnload: (Int) -> Unit,
    val onSetHaptics: (Boolean) -> Unit,
    val onSetBubble: (Boolean) -> Unit,
    val onResetBubblePosition: () -> Unit,
    val onSetBackend: (ComputeBackend) -> Unit,
    val onOpenHapticsLab: () -> Unit,
    val onRestartOnboarding: () -> Unit,
)

private enum class Section { STATUS, LANGUAGE, MODEL, BEHAVIOUR, HAPTICS, OVERLAY, ADVANCED }

private const val MESSAGE_VISIBLE_MS = 4_000L

private val IDLE_OPTIONS = listOf(60, 300, 600, 900)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsScreen(
    state: MainUiState,
    models: ModelBrowserState,
    actions: SettingsActions,
    scrollToModel: Boolean,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    // A "Model ready"/"Model deleted" note left over from onboarding or an earlier visit is stale
    // the moment Settings opens; clear it once on entry.
    LaunchedEffect(Unit) { if (models.message != null) actions.onDismissModelMessage() }
    // Success notes fade on their own; errors stay until dismissed.
    LaunchedEffect(models.message) {
        if (models.message != null) {
            kotlinx.coroutines.delay(MESSAGE_VISIBLE_MS)
            actions.onDismissModelMessage()
        }
    }
    LaunchedEffect(scrollToModel) {
        if (scrollToModel) listState.animateScrollToItem(Section.MODEL.ordinal + 1)
    }
    Column(modifier = modifier.fillMaxSize().safeDrawingPadding()) {
        Row(
            modifier = Modifier.padding(horizontal = Spacing.sm, vertical = Spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = rememberHapticClick(onClick = actions.onBack), modifier = Modifier.size(Spacing.touchTarget)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
            }
            Text(stringResource(R.string.settings_title), style = MaterialTheme.typography.headlineMedium)
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                horizontal = Spacing.gutter,
                vertical = Spacing.lg,
            ),
            verticalArrangement = Arrangement.spacedBy(Spacing.xl),
        ) {
            item(key = "head") { Text(stringResource(R.string.privacy_note), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            item(key = Section.STATUS.name) { StatusSection(state, actions) }
            item(key = Section.LANGUAGE.name) { LanguageSection(state, actions) }
            item(key = Section.MODEL.name) { ModelSection(models, actions) }
            item(key = Section.BEHAVIOUR.name) { BehaviourSection(state, actions) }
            item(key = Section.HAPTICS.name) { HapticsSection(state, actions) }
            item(key = Section.OVERLAY.name) { OverlaySection(state, actions) }
            item(key = Section.ADVANCED.name) { AdvancedSection(state, actions) }
        }
    }
}

@Composable
private fun StatusSection(state: MainUiState, actions: SettingsActions) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        SectionTitle(stringResource(R.string.settings_status))
        SectionCard {
            state.readiness.checks
                .filter { it.item != ReadinessItem.BUBBLE }
                .forEach { check ->
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = Spacing.touchTarget),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(check.item.label(), style = MaterialTheme.typography.bodyLarge)
                            Text(
                                stringResource(
                                    when {
                                        check.item == ReadinessItem.MODEL && check.ok -> R.string.status_installed
                                        check.item == ReadinessItem.MODEL -> R.string.status_not_installed
                                        check.ok -> R.string.status_granted
                                        else -> R.string.status_denied
                                    },
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (check.ok) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
                            )
                        }
                        check.fix?.let { fix -> QuietButton(fix.action()) { actions.onFix(fix) } }
                    }
                }
        }
    }
}

@Composable
private fun LanguageSection(state: MainUiState, actions: SettingsActions) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        SectionTitle(stringResource(R.string.language_label))
        SectionCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = Spacing.touchTarget)
                    .clickable(onClick = rememberHapticClick(onClick = actions.onPickLanguage)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    languageLabel(state.languageCode),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    stringResource(R.string.action_change),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModelSection(models: ModelBrowserState, actions: SettingsActions) {
    var pendingImport by rememberSaveable { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val target = pendingImport
        pendingImport = null
        if (uri != null && target != null) {
            if (target == CUSTOM_IMPORT) actions.onImportCustomModel(uri) else actions.onImportModel(target, uri)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        SectionTitle(stringResource(R.string.model_label))
        SectionCard {
            Text(
                stringResource(R.string.model_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            models.rows.forEach { row ->
                ModelRowItem(
                    row = row,
                    busy = models.isBusy,
                    onSelect = { actions.onSelectModel(row.spec.id) },
                    onDownload = { actions.onDownloadModel(row.spec.id) },
                    onImport = {
                        pendingImport = row.spec.id
                        picker.launch(arrayOf("*/*"))
                    },
                    onDelete = { actions.onDeleteModel(row.spec.id) },
                )
            }
            models.transfer?.let { transfer ->
                val name = models.row(transfer.modelId)?.spec?.displayName ?: transfer.modelId
                val fraction = when (transfer) {
                    is ModelTransfer.Download -> transfer.fraction
                    is ModelTransfer.Import -> transfer.fraction
                    is ModelTransfer.Delete -> null
                }
                Text(ModelPresentation.transferLabel(transfer, name), style = MaterialTheme.typography.bodyMedium)
                WavyProgress(fraction, stringResource(R.string.cd_model_progress))
            }
            models.error?.let {
                Text(
                    stringResource(R.string.model_failed, it),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            models.message?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.tertiary)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                TonalButton(stringResource(R.string.model_import_custom), enabled = !models.isBusy) {
                    pendingImport = CUSTOM_IMPORT
                    picker.launch(arrayOf("*/*"))
                }
                if (models.error != null) {
                    QuietButton(stringResource(R.string.action_dismiss), onClick = actions.onDismissModelMessage)
                }
            }
        }
    }
}

private const val CUSTOM_IMPORT = "__custom__"

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModelRowItem(
    row: ModelRow,
    busy: Boolean,
    onSelect: () -> Unit,
    onDownload: () -> Unit,
    onImport: () -> Unit,
    onDelete: () -> Unit,
) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = Spacing.touchTarget)
                .clickable(role = Role.RadioButton, onClick = rememberHapticClick(onClick = onSelect)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = row.selected, onClick = null)
            Column(modifier = Modifier.weight(1f).padding(start = Spacing.md)) {
                Text(row.spec.displayName, style = MaterialTheme.typography.bodyLarge)
                Text(
                    ModelPresentation.statusLabel(row.installed, row.selected) + " · " +
                        ModelPresentation.sizeLabel(row.spec.sizeBytes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        FlowRow(
            modifier = Modifier.padding(start = Spacing.huge + Spacing.xs),
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            if (!row.installed && row.spec.url != null) {
                QuietButton(stringResource(R.string.model_download), enabled = !busy, onClick = onDownload)
            }
            if (!row.installed) {
                QuietButton(stringResource(R.string.model_import), enabled = !busy, onClick = onImport)
            } else {
                QuietButton(stringResource(R.string.model_delete), enabled = !busy, onClick = onDelete)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BehaviourSection(state: MainUiState, actions: SettingsActions) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        SectionTitle(stringResource(R.string.settings_behaviour))
        SectionCard {
            SwitchRow(
                title = stringResource(R.string.permission_boot),
                summary = stringResource(R.string.boot_start_summary),
                checked = state.bootStart,
                onCheckedChange = actions.onSetBootStart,
            )
            Text(stringResource(R.string.idle_unload_label), style = MaterialTheme.typography.bodyLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                val haptics = LocalHaptics.current
                IDLE_OPTIONS.forEach { seconds ->
                    FilterChip(
                        selected = state.idleUnloadSeconds == seconds,
                        onClick = {
                            haptics.play(HapticEvent.BUTTON)
                            actions.onSetIdleUnload(seconds)
                        },
                        label = { Text(stringResource(R.string.idle_minutes, seconds / 60)) },
                    )
                }
            }
        }
    }
}

@Composable
private fun HapticsSection(state: MainUiState, actions: SettingsActions) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        SectionTitle(stringResource(R.string.settings_haptics))
        SectionCard {
            SwitchRow(
                title = stringResource(R.string.haptics_toggle),
                summary = stringResource(R.string.haptics_summary),
                checked = state.hapticsEnabled,
                onCheckedChange = actions.onSetHaptics,
            )
        }
    }
}

@Composable
private fun OverlaySection(state: MainUiState, actions: SettingsActions) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        SectionTitle(stringResource(R.string.section_overlay))
        SectionCard {
            SwitchRow(
                title = stringResource(R.string.overlay_show),
                summary = stringResource(R.string.overlay_show_summary),
                checked = state.bubbleEnabled,
                onCheckedChange = actions.onSetBubble,
            )
            TonalButton(stringResource(R.string.overlay_reset_position), onClick = actions.onResetBubblePosition)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AdvancedSection(state: MainUiState, actions: SettingsActions) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        SectionTitle(stringResource(R.string.settings_advanced))
        SectionCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = Spacing.touchTarget)
                    .clickable(onClick = rememberHapticClick { expanded = !expanded }),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.advanced_diagnostics),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    stringResource(if (expanded) R.string.action_hide else R.string.action_show),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    Text(stringResource(R.string.backend_label), style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        val haptics = LocalHaptics.current
                        ComputeBackend.entries.forEach { backend ->
                            FilterChip(
                                selected = state.backend == backend,
                                onClick = {
                                    haptics.play(HapticEvent.BUTTON)
                                    actions.onSetBackend(backend)
                                },
                                label = { Text(stringResource(backendLabel(backend))) },
                            )
                        }
                    }
                    Text(diagnosticsText(state), style = MaterialTheme.typography.bodySmall)
                    if (DebugHooks.hapticsLab != null) {
                        TonalButton(stringResource(R.string.haptics_lab_open), onClick = actions.onOpenHapticsLab)
                    }
                    QuietButton(stringResource(R.string.restart_onboarding), onClick = actions.onRestartOnboarding)
                    Text(
                        stringResource(R.string.about_version, BuildConfig.VERSION_NAME),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private fun backendLabel(backend: ComputeBackend): Int = when (backend) {
    ComputeBackend.AUTO -> R.string.backend_auto
    ComputeBackend.GPU -> R.string.backend_gpu
    ComputeBackend.CPU -> R.string.backend_cpu
}

@Composable
private fun diagnosticsText(state: MainUiState): String {
    val d = state.diagnostics
    val engine = d.engine
    val lines = buildList {
        add(
            stringResource(
                R.string.diag_native,
                stringResource(if (d.nativeAvailable) R.string.diag_native_available else R.string.diag_native_missing),
            ),
        )
        if (!d.nativeAvailable) d.nativeError?.let { add(stringResource(R.string.diag_native_error, it)) }
        add(stringResource(R.string.diag_backend, engine.activeBackend ?: stringResource(R.string.diag_backend_unloaded)))
        add(stringResource(R.string.diag_fallback, ModelPresentation.fallbackLabel(engine.fallbackReason)))
        add(stringResource(R.string.diag_gpu_failures, engine.gpuFailureCount))
        engine.lastError?.let { add(stringResource(R.string.diag_last_error, it)) }
        if (engine.activeBackend == null && engine.lastError == null) add(stringResource(R.string.diag_idle))
    }
    return lines.joinToString("\n")
}
