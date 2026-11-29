package com.martins.whisper.onboarding

import com.martins.whisper.dictation.DictationStateHolder

import android.Manifest
import android.content.Context
import android.os.Looper
import android.provider.Settings
import android.view.MotionEvent
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.martins.whisper.MainActivity
import com.martins.whisper.accessibility.InsertionPolicy
import com.martins.whisper.asr.ModelRepositoryProvider
import com.martins.whisper.audio.AudioSource
import com.martins.whisper.core.SpeechEngine
import com.martins.whisper.core.Transcript
import com.martins.whisper.core.asr.FakeSpeechEngine
import com.martins.whisper.core.asr.ModelCatalog
import com.martins.whisper.core.asr.ModelRepository
import com.martins.whisper.data.SettingsStore
import com.martins.whisper.overlay.OverlayController
import com.martins.whisper.service.DictationService
import com.martins.whisper.service.DictationTelemetry
import com.martins.whisper.dictation.DictationState
import com.martins.whisper.service.EngineFactory
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowSettings

/**
 * End-to-end over the onboarding step: the TRY_IT step starts the real service, the
 * real overlay bubble in the window manager is tapped down/up, the fake engine answers
 * "hello whisper" and the transcript must land in the practice field through the product
 * broadcast while the service reports insert success and the own-package policy never leaks.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h851dp")
@ConscryptMode(ConscryptMode.Mode.OFF)
class FirstDictationLiveTest {

    @get:Rule
    val rule = createEmptyComposeRule()

    private var app = ApplicationProvider.getApplicationContext<android.app.Application>()
    private lateinit var engine: FakeSpeechEngine
    private lateinit var originalEngine: (Context, SettingsStore) -> SpeechEngine
    private lateinit var originalAudio: (Context) -> AudioSource
    private lateinit var originalTelemetry: (Context) -> DictationTelemetry?

    @Before
    fun setUp() {
        DictationStateHolder.reset()
        OnboardingStore(app).reset()
        InsertionPolicy.allowOwnPackageForOnboardingTest = false
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        ModelRepositoryProvider.resetForTests()
        seedModel(SettingsStore(app).modelId)

        engine = FakeSpeechEngine(
            backend = "fake-jvm",
            respond = { _, language ->
                Transcript(text = "hello whisper", language = language ?: "en")
            },
        )
        originalEngine = EngineFactory.factory
        originalAudio = DictationService.audioSourceFactory
        originalTelemetry = DictationService.telemetryFactory
        EngineFactory.factory = { _, _ -> engine }
        DictationService.audioSourceFactory = { FakeAudioSource() }
        DictationService.telemetryFactory = { null }
    }

    @After
    fun tearDown() {
        android.animation.ValueAnimator::class.java.getDeclaredMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, 1f)
        EngineFactory.factory = originalEngine
        DictationService.audioSourceFactory = originalAudio
        DictationService.telemetryFactory = originalTelemetry
        InsertionPolicy.allowOwnPackageForOnboardingTest = false
        InsertionPolicy.allowOwnPackageForE2E = false
        ModelRepositoryProvider.resetForTests()
        OnboardingStore(app).reset()
    }

    private fun grantOverlayPermission() {
        ShadowSettings.setCanDrawOverlays(true)
        // Reduced motion stops the bubble's frame loop; paused Robolectric would otherwise spin its frames inside idle().
        android.animation.ValueAnimator::class.java.getDeclaredMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, 0f)
        assertTrue(Settings.canDrawOverlays(app))
    }

    private fun refreshSnapshot(scenario: ActivityScenario<MainActivity>) {
        scenario.moveToState(Lifecycle.State.STARTED)
        scenario.moveToState(Lifecycle.State.RESUMED)
    }

    private fun seedModel(modelId: String) {
        val repo = ModelRepositoryProvider.forContext(app)
        val spec = ModelCatalog.requireById(modelId)
        val file = repo.modelFile(spec)
        file.parentFile?.mkdirs()
        file.writeBytes(ByteArray(64))
        assertTrue(repo.isInstalled(spec))
    }

    @Test
    fun `bubble tap records the transcript into the practice field and the flag never leaks`() {
        allowEverything()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            launchAndThawClock()
            rule.onNodeWithText("Speak, and it types").assertIsDisplayed()

            walkToTryIt(scenario)
            rule.onNodeWithText("Practice field").assertIsDisplayed()
            assertTrue("step allows the own-package insert while visible", InsertionPolicy.allowOwnPackageForOnboardingTest)

            val startIntent = shadowOf(app).getNextStartedService()
            assertNotNull("step must start the dictation service", startIntent)
            assertEquals(DictationService.ACTION_START, startIntent!!.action)
            val controller = Robolectric
                .buildService(DictationService::class.java, startIntent)
                .create()
                .startCommand(0, 0)
            val bubble = bubbleOf(controller.get())
            assertNotNull("overlay bubble must be added to the window manager", bubble)

            bubble!!.dispatchTouchEvent(
                MotionEvent.obtain(1_000, 1_000, MotionEvent.ACTION_DOWN, 36f, 36f, 0),
            )
            bubble.dispatchTouchEvent(
                MotionEvent.obtain(1_000, 1_100, MotionEvent.ACTION_UP, 36f, 36f, 0),
            )
            await("recording after the first tap") {
                DictationStateHolder.state.value is DictationState.Recording
            }
            assertEquals(0, engine.received.size)

            bubble.dispatchTouchEvent(
                MotionEvent.obtain(1_000, 1_600, MotionEvent.ACTION_DOWN, 36f, 36f, 0),
            )
            bubble.dispatchTouchEvent(
                MotionEvent.obtain(1_000, 1_700, MotionEvent.ACTION_UP, 36f, 36f, 0),
            )
            await("transcript published") { DictationStateHolder.lastTranscript.value != null }
            assertEquals("hello whisper", DictationStateHolder.lastTranscript.value)
            assertTrue(
                "dictated text must not leave the app as a broadcast",
                shadowOf(app).broadcastIntents.none { it.getStringExtra("transcript") != null },
            )
            await("service success") { DictationStateHolder.state.value is DictationState.Success }

            rule.waitForIdle()
            rule.onNodeWithText("hello whisper").assertIsDisplayed()
            // Robolectric has no focused editable field, so the service falls back to the
            // clipboard. The step must say so instead of reporting success.
            await("copied fallback surfaced as a problem") {
                rule.onAllNodesWithText("Copied, not inserted").fetchSemanticsNodes().isNotEmpty()
            }
            rule.onAllNodesWithText("Inserted.").assertCountEquals(0)
            await("own-package flag cleared after success") {
                !InsertionPolicy.allowOwnPackageForOnboardingTest
            }

            controller.destroy()
            assertEquals(DictationState.Idle, DictationStateHolder.state.value)
            assertFalse(InsertionPolicy.allowOwnPackageForOnboardingTest)
        }
    }

    @Test
    fun `leaving the step clears the own-package flag`() {
        allowEverything()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            launchAndThawClock()
            walkToTryIt(scenario)
            assertTrue(InsertionPolicy.allowOwnPackageForOnboardingTest)

            tap("Back")
            await("flag cleared by leaving") { !InsertionPolicy.allowOwnPackageForOnboardingTest }
        }
    }

    @Test
    fun `required permissions cannot be skipped`() {
        // Overlay and accessibility are missing: the allow step offers fixes but no way past.
        ShadowSettings.setCanDrawOverlays(false)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            launchAndThawClock()
            refreshSnapshot(scenario)
            tap("Continue")
            rule.onNodeWithText("Allow three things").assertIsDisplayed()
            rule.onNodeWithText("Continue").assertIsNotEnabled()
            rule.onNode(hasText("Skip", substring = true)).assertDoesNotExist()
            assertFalse(InsertionPolicy.allowOwnPackageForOnboardingTest)
            assertNull(shadowOf(app).getNextStartedService())
        }
    }

    @Test
    fun `finishing from the last step completes onboarding and opens home`() {
        allowEverything()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            launchAndThawClock()
            walkToTryIt(scenario)
            tap("Continue")
            rule.onNodeWithText("You are set").assertIsDisplayed()
            tap("Start dictating")
            assertTrue(OnboardingStore(app).isCompleted())
            awaitCompose("home") {
                rule.onAllNodesWithText("Last dictation", substring = true).fetchSemanticsNodes().isNotEmpty() ||
                    rule.onAllNodesWithText("Ready to dictate").fetchSemanticsNodes().isNotEmpty() ||
                    rule.onAllNodesWithText("The bubble is off").fetchSemanticsNodes().isNotEmpty()
            }
            assertFalse(InsertionPolicy.allowOwnPackageForOnboardingTest)
        }
    }

    private fun allowEverything() {
        ShadowSettings.setCanDrawOverlays(true)
        assertTrue(Settings.canDrawOverlays(app))
        Settings.Secure.putString(
            app.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            "com.martins.whisper/com.martins.whisper.accessibility.DictationAccessibilityService",
        )
    }

    private fun launchAndThawClock() {
        rule.mainClock.autoAdvance = false
        rule.waitForIdle()
        rule.mainClock.autoAdvance = true
    }

    private fun walkToTryIt(scenario: ActivityScenario<MainActivity>) {
        refreshSnapshot(scenario)
        tap("Continue")
        awaitCompose("allow step") {
            rule.onAllNodesWithText("Allow three things").fetchSemanticsNodes().isNotEmpty()
        }
        tap("Continue")
        awaitCompose("model ready") {
            rule.onAllNodesWithText("is ready.", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        tap("Continue")
        awaitCompose("try it step") {
            rule.onAllNodesWithText("Practice field").fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun tap(label: String) {
        awaitCompose("step showing '$label'") {
            rule.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText(label).performClick()
        rule.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
        rule.waitForIdle()
    }

    private fun awaitCompose(what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < deadline) {
            rule.waitForIdle()
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) {
                rule.waitForIdle()
                return
            }
            Thread.sleep(20)
        }
        throw AssertionError("timed out waiting for $what")
    }


    private fun await(what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) {
                shadowOf(Looper.getMainLooper()).idle()
                return
            }
            Thread.sleep(20)
        }
        throw AssertionError(
            "timed out waiting for $what; state=${DictationStateHolder.state.value}",
        )
    }

    private fun bubbleOf(service: DictationService): android.view.View? {
        val field = DictationService::class.java.getDeclaredField("overlay")
        field.isAccessible = true
        return (field.get(service) as OverlayController).bubbleForTest()
    }

    private class FakeAudioSource : AudioSource {
        override fun start(onFrame: (ShortArray, Long) -> Unit, onError: (Throwable) -> Unit) {
            var time = 1_000L
            repeat(FRAMES) {
                onFrame(TONE, time)
                time += 20
            }
        }

        override fun stop() = Unit
        override fun release() = Unit

        companion object {
            const val FRAMES = 60
            val TONE = ShortArray(320) { 6_000.toShort() }
        }
    }
}
