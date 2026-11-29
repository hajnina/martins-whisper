package com.martins.whisper.ui

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.martins.whisper.dictation.DictationStateHolder
import com.martins.whisper.haptics.HapticEvent
import com.martins.whisper.onboarding.OnboardingActions
import com.martins.whisper.onboarding.OnboardingScreen
import com.martins.whisper.ui.components.AccessibilityGuideSheet
import com.martins.whisper.ui.components.LanguagePickerSheet
import com.martins.whisper.ui.home.Fix
import com.martins.whisper.ui.home.HomeScreen
import com.martins.whisper.ui.settings.DebugHooks
import com.martins.whisper.ui.settings.SettingsActions
import com.martins.whisper.ui.settings.SettingsScreen
import com.martins.whisper.ui.theme.LocalHaptics

/** A deep link from outside the app: open settings and/or run a fix. Consumed once. */
data class LaunchRequest(val openSettings: Boolean, val fix: Fix?)

private enum class Route { HOME, SETTINGS, HAPTICS_LAB }

/** Navigation, permission launchers and the one fix handler; the screens stay stateless. */
@Composable
fun AppRoot(vm: MainViewModel, request: LaunchRequest?, onRequestConsumed: () -> Unit) {
    val context = LocalContext.current
    val haptics = LocalHaptics.current
    val state by vm.state.collectAsState()
    val models by vm.models.collectAsState()
    val dictation by DictationStateHolder.state.collectAsState()
    val lastTranscript by DictationStateHolder.lastTranscript.collectAsState()

    var route by rememberSaveable { mutableStateOf(Route.HOME) }
    var scrollToModel by rememberSaveable { mutableStateOf(false) }
    var showGuide by rememberSaveable { mutableStateOf(false) }
    var showLanguage by rememberSaveable { mutableStateOf(false) }

    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        vm.refresh()
        if (!granted) {
            haptics.play(HapticEvent.ERROR)
            val activity = context as? Activity
            // Denied for good: the system will not ask again, so send the user to App info.
            if (activity != null && !activity.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
                context.startActivity(SystemPermissions.appInfoIntent(context))
            }
        }
    }

    // A grant or install that just landed gets the success tick.
    val okCount = state.readiness.checks.count { it.ok }
    var lastOkCount by remember { mutableIntStateOf(okCount) }
    LaunchedEffect(okCount) {
        if (okCount > lastOkCount) haptics.play(HapticEvent.SUCCESS)
        lastOkCount = okCount
    }

    val onFix: (Fix) -> Unit = { fix ->
        when (fix) {
            Fix.GRANT_MIC -> micLauncher.launch(Manifest.permission.RECORD_AUDIO)
            Fix.GRANT_OVERLAY -> context.startActivity(SystemPermissions.overlaySettingsIntent(context))
            Fix.ACCESSIBILITY_GUIDE -> showGuide = true
            Fix.GET_MODEL -> {
                vm.ensureSelectedModel()
                if (state.onboardingCompleted) {
                    scrollToModel = true
                    route = Route.SETTINGS
                }
            }
            Fix.START_BUBBLE, Fix.SHOW_BUBBLE -> {
                if (!vm.setBubbleEnabled(true)) {
                    haptics.play(HapticEvent.ERROR)
                    context.startActivity(SystemPermissions.overlaySettingsIntent(context))
                }
            }
        }
    }

    LaunchedEffect(request, state.onboardingCompleted) {
        val r = request ?: return@LaunchedEffect
        if (state.onboardingCompleted) {
            if (r.openSettings) route = Route.SETTINGS
            r.fix?.let(onFix)
        }
        onRequestConsumed()
    }

    BackHandler(enabled = state.onboardingCompleted && route != Route.HOME) { route = Route.HOME }

    if (!state.onboardingCompleted) {
        OnboardingScreen(
            state = state,
            models = models,
            actions = OnboardingActions(
                onPickLanguage = { showLanguage = true },
                onFix = onFix,
                onStartModel = vm::ensureSelectedModel,
                onStartBubble = { vm.setBubbleEnabled(true) },
                onFinish = vm::completeOnboarding,
            ),
        )
    } else {
        when (route) {
            Route.HOME -> HomeScreen(
                state = state,
                dictation = dictation,
                lastTranscript = lastTranscript,
                onFix = onFix,
                onHideBubble = { vm.setBubbleEnabled(false) },
                onOpenSettings = { route = Route.SETTINGS },
                onPickLanguage = { showLanguage = true },
                onCopy = { text -> copyToClipboard(context, text) },
            )
            Route.SETTINGS -> SettingsScreen(
                state = state,
                models = models,
                scrollToModel = scrollToModel,
                actions = SettingsActions(
                    onBack = { route = Route.HOME; scrollToModel = false },
                    onFix = onFix,
                    onPickLanguage = { showLanguage = true },
                    onSelectModel = vm::selectModel,
                    onDownloadModel = vm::downloadModel,
                    onImportModel = vm::importModel,
                    onImportCustomModel = vm::importCustomModel,
                    onDeleteModel = vm::deleteModel,
                    onDismissModelMessage = vm::dismissModelMessage,
                    onSetBootStart = vm::setBootStart,
                    onSetIdleUnload = vm::setIdleUnloadSeconds,
                    onSetHaptics = vm::setHaptics,
                    onSetBubble = { enabled ->
                        if (!vm.setBubbleEnabled(enabled)) {
                            haptics.play(HapticEvent.ERROR)
                            context.startActivity(SystemPermissions.overlaySettingsIntent(context))
                        }
                    },
                    onResetBubblePosition = vm::resetBubblePosition,
                    onSetBackend = vm::setBackend,
                    onOpenHapticsLab = { route = Route.HAPTICS_LAB },
                    onRestartOnboarding = vm::restartOnboarding,
                ),
            )
            Route.HAPTICS_LAB -> {
                val lab = DebugHooks.hapticsLab
                if (lab != null) lab { route = Route.SETTINGS } else route = Route.SETTINGS
            }
        }
    }

    if (showLanguage) {
        LanguagePickerSheet(
            selected = state.languageCode,
            onSelect = {
                vm.setLanguage(it)
                showLanguage = false
            },
            onDismiss = { showLanguage = false },
        )
    }
    // The guide has done its job once the service is on; close it so the screen behind is usable.
    LaunchedEffect(state.permissions.accessibility) {
        if (state.permissions.accessibility) showGuide = false
    }
    if (showGuide) {
        AccessibilityGuideSheet(
            onOpenAppInfo = { context.startActivity(SystemPermissions.appInfoIntent(context)) },
            onOpenAccessibility = { context.startActivity(SystemPermissions.accessibilitySettingsIntent()) },
            onDismiss = { showGuide = false },
        )
    }
}

private fun copyToClipboard(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("transcript", text))
}
