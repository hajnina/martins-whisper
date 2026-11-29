package com.martins.whisper.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.martins.whisper.R
import com.martins.whisper.ui.SystemPermissions
import com.martins.whisper.ui.theme.Spacing

/**
 * Numbered guide for turning on text insertion. Android 13+ blocks the accessibility switch for
 * sideloaded apps until "Allow restricted settings" is chosen in App info, so that step comes first.
 */
@Composable
fun AccessibilityGuide(
    onOpenAppInfo: () -> Unit,
    onOpenAccessibility: () -> Unit,
    modifier: Modifier = Modifier,
    restricted: Boolean = SystemPermissions.needsRestrictedSettingsGuide(),
) {
    val steps = buildList {
        if (restricted) {
            add(stringResource(R.string.guide_step_restricted_open))
            add(stringResource(R.string.guide_step_restricted_allow))
        }
        add(stringResource(R.string.guide_step_open_accessibility))
        add(stringResource(R.string.guide_step_pick_service, stringResource(R.string.accessibility_service_label)))
        add(stringResource(R.string.guide_step_turn_on))
    }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        steps.forEachIndexed { index, text ->
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                Text(
                    "${index + 1}.",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(text, style = MaterialTheme.typography.bodyLarge)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            if (restricted) {
                TonalButton(stringResource(R.string.guide_open_app_info), onClick = onOpenAppInfo)
            }
            PrimaryButton(stringResource(R.string.guide_open_accessibility), onClick = onOpenAccessibility)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccessibilityGuideSheet(
    onOpenAppInfo: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = Spacing.gutter, vertical = Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(Spacing.lg),
        ) {
            Text(stringResource(R.string.guide_title), style = MaterialTheme.typography.titleLarge)
            Text(
                stringResource(R.string.guide_why),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            AccessibilityGuide(onOpenAppInfo = onOpenAppInfo, onOpenAccessibility = onOpenAccessibility)
        }
    }
}
