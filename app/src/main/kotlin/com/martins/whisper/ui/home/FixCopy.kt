package com.martins.whisper.ui.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.martins.whisper.R

@Composable
fun Fix.title(): String = stringResource(
    when (this) {
        Fix.GRANT_MIC -> R.string.fix_mic_title
        Fix.GRANT_OVERLAY -> R.string.fix_overlay_title
        Fix.ACCESSIBILITY_GUIDE -> R.string.fix_accessibility_title
        Fix.GET_MODEL -> R.string.fix_model_title
        Fix.START_BUBBLE -> R.string.fix_bubble_off_title
        Fix.SHOW_BUBBLE -> R.string.fix_bubble_hidden_title
    },
)

@Composable
fun Fix.body(): String = stringResource(
    when (this) {
        Fix.GRANT_MIC -> R.string.fix_mic_body
        Fix.GRANT_OVERLAY -> R.string.fix_overlay_body
        Fix.ACCESSIBILITY_GUIDE -> R.string.fix_accessibility_body
        Fix.GET_MODEL -> R.string.fix_model_body
        Fix.START_BUBBLE -> R.string.fix_bubble_off_body
        Fix.SHOW_BUBBLE -> R.string.fix_bubble_hidden_body
    },
)

@Composable
fun Fix.action(): String = stringResource(
    when (this) {
        Fix.GRANT_MIC -> R.string.fix_mic_action
        Fix.GRANT_OVERLAY -> R.string.fix_overlay_action
        Fix.ACCESSIBILITY_GUIDE -> R.string.fix_accessibility_action
        Fix.GET_MODEL -> R.string.fix_model_action
        Fix.START_BUBBLE -> R.string.fix_bubble_off_action
        Fix.SHOW_BUBBLE -> R.string.fix_bubble_hidden_action
    },
)

@Composable
fun ReadinessItem.label(): String = stringResource(
    when (this) {
        ReadinessItem.MICROPHONE -> R.string.check_mic
        ReadinessItem.OVERLAY -> R.string.check_overlay
        ReadinessItem.ACCESSIBILITY -> R.string.check_accessibility
        ReadinessItem.MODEL -> R.string.check_model
        ReadinessItem.BUBBLE -> R.string.check_bubble
    },
)
