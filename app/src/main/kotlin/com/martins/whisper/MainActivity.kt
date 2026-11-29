package com.martins.whisper

import android.content.Intent
import android.database.ContentObserver
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import com.martins.whisper.data.SettingsStore
import com.martins.whisper.haptics.VibratorHaptics
import com.martins.whisper.ui.AppRoot
import com.martins.whisper.ui.LaunchRequest
import com.martins.whisper.ui.MainViewModel
import com.martins.whisper.ui.home.Fix
import com.martins.whisper.ui.theme.LocalHaptics
import com.martins.whisper.ui.theme.MartinsWhisperTheme

/** Thin Compose host: theme, haptics, system observers and deep links. Screens live in ui/. */
class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels { MainViewModel.Factory }
    private val launchRequest = mutableStateOf<LaunchRequest?>(null)
    private var observerRegistered = false

    private val accessibilityObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean, uri: Uri?) = viewModel.refresh()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) launchRequest.value = requestFrom(intent)
        val settings = SettingsStore(this)
        setContent {
            val haptics = remember { VibratorHaptics.from(this) { settings.hapticsEnabled } }
            MartinsWhisperTheme(dynamicColor = true) {
                CompositionLocalProvider(LocalHaptics provides haptics) {
                    AppRoot(
                        vm = viewModel,
                        request = launchRequest.value,
                        onRequestConsumed = { launchRequest.value = null },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        launchRequest.value = requestFrom(intent)
    }

    override fun onResume() {
        super.onResume()
        registerAccessibilityObserver()
        viewModel.refresh()
    }

    override fun onPause() {
        unregisterAccessibilityObserver()
        super.onPause()
    }

    private fun requestFrom(intent: Intent?): LaunchRequest? {
        val openSettings = intent?.getBooleanExtra(EXTRA_OPEN_SETTINGS, false) == true
        val fix = Fix.fromLink(intent?.getStringExtra(EXTRA_FIX))
        intent?.removeExtra(EXTRA_OPEN_SETTINGS)
        intent?.removeExtra(EXTRA_FIX)
        return if (openSettings || fix != null) LaunchRequest(openSettings, fix) else null
    }

    private fun registerAccessibilityObserver() {
        if (observerRegistered) return
        contentResolver.registerContentObserver(
            Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES),
            false,
            accessibilityObserver,
        )
        contentResolver.registerContentObserver(
            Settings.Secure.getUriFor(Settings.Secure.ACCESSIBILITY_ENABLED),
            false,
            accessibilityObserver,
        )
        observerRegistered = true
    }

    private fun unregisterAccessibilityObserver() {
        if (!observerRegistered) return
        runCatching { contentResolver.unregisterContentObserver(accessibilityObserver) }
        observerRegistered = false
    }

    companion object {
        /** Used by DictationService to open the settings screen. Do not rename. */
        const val EXTRA_OPEN_SETTINGS = "open_settings"

        /** A [Fix.linkId]: open the app and run that fix, e.g. "model" or "mic". */
        const val EXTRA_FIX = "fix"
    }
}
