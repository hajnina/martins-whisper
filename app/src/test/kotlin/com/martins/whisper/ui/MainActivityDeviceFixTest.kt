package com.martins.whisper.ui

import android.Manifest
import android.content.Intent
import android.os.Looper
import android.provider.Settings
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.martins.whisper.MainActivity
import com.martins.whisper.asr.ModelRepositoryProvider
import com.martins.whisper.core.asr.ModelCatalog
import com.martins.whisper.data.SettingsStore
import com.martins.whisper.onboarding.OnboardingStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowSettings

/** Device-facing behaviour of the Compose host: live permission state, deep links, overlay gate. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class MainActivityDeviceFixTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<android.app.Application>()

    @Before
    fun setUp() {
        OnboardingStore(app).markCompleted()
        ModelRepositoryProvider.resetForTests()
        val repo = ModelRepositoryProvider.forContext(app)
        val spec = ModelCatalog.requireById(SettingsStore(app).modelId)
        repo.modelFile(spec).also { it.parentFile?.mkdirs() }.writeBytes(ByteArray(64))
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        ShadowSettings.setCanDrawOverlays(true)
    }

    @After
    fun tearDown() {
        ModelRepositoryProvider.resetForTests()
        OnboardingStore(app).reset()
    }

    private fun launch(vararg extras: Pair<String, Any>): ActivityScenario<MainActivity> {
        val intent = Intent(app, MainActivity::class.java)
        extras.forEach { (k, v) ->
            when (v) {
                is Boolean -> intent.putExtra(k, v)
                is String -> intent.putExtra(k, v)
            }
        }
        return ActivityScenario.launch(intent)
    }

    @Test
    fun `accessibility state refreshes when the setting changes while visible`() {
        launch().use {
            compose.waitForIdle()
            compose.onNodeWithText("Turn on text insertion").assertIsDisplayed()

            Settings.Secure.putString(
                app.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                "com.martins.whisper/com.martins.whisper.accessibility.DictationAccessibilityService",
            )
            app.contentResolver.notifyChange(
                Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES),
                null,
            )
            shadowOf(Looper.getMainLooper()).idle()
            compose.waitForIdle()

            // Everything else is granted, so the next real gap is the bubble: never a fake "Ready".
            compose.onNodeWithText("The bubble is off").assertIsDisplayed()
        }
    }

    @Test
    fun `bubble start without the overlay permission opens the grant screen and stays off`() {
        ShadowSettings.setCanDrawOverlays(false)
        launch(MainActivity.EXTRA_FIX to "bubble").use {
            compose.waitForIdle()
            assertFalse(SettingsStore(app).overlayEnabled)
            val started = shadowOf(app).nextStartedActivity
            assertEquals(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, started?.action)
        }
    }

    @Test
    fun `a model deep link opens settings`() {
        shadowOf(app).denyPermissions(Manifest.permission.RECORD_AUDIO)
        launch(MainActivity.EXTRA_OPEN_SETTINGS to true).use {
            compose.waitForIdle()
            compose.onNodeWithText("Settings").assertIsDisplayed()
        }
    }
}
