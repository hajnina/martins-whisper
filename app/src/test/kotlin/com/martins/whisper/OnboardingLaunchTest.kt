package com.martins.whisper

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.martins.whisper.onboarding.OnboardingStore
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class OnboardingLaunchTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val store: OnboardingStore = OnboardingStore(context)

    @Before
    fun freshInstall() {
        store.reset()
    }

    @After
    fun cleanUp() {
        store.reset()
    }

    @Test
    fun `fresh install lands on onboarding and survives resume`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            compose.waitForIdle()
            compose.onNodeWithText("Speak, and it types").assertIsDisplayed()
            compose.onNodeWithText("1/5").assertIsDisplayed()
            scenario.moveToState(Lifecycle.State.STARTED)
            scenario.moveToState(Lifecycle.State.RESUMED)
            compose.waitForIdle()
            scenario.onActivity { assertFalse(it.isFinishing) }
            compose.onNodeWithText("Speak, and it types").assertIsDisplayed()
        }
    }

    @Test
    fun `completed onboarding opens home and never claims ready without permissions`() {
        store.markCompleted()

        ActivityScenario.launch(MainActivity::class.java).use {
            compose.waitForIdle()
            compose.onNodeWithText("Allow the microphone").assertIsDisplayed()
            compose.onNodeWithText("Speak, and it types").assertDoesNotExistCompat()
            compose.onNodeWithText("Ready to dictate").assertDoesNotExistCompat()
        }
    }

    @Test
    fun `gear opens settings and system back returns home`() {
        store.markCompleted()

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            compose.waitForIdle()
            compose.onNodeWithContentDescription("Settings").performClick()
            compose.waitForIdle()
            compose.onNodeWithText("Settings").assertIsDisplayed()

            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.waitForIdle()
            compose.onNodeWithContentDescription("Settings").assertIsDisplayed()
        }
    }

    @Test
    fun `restart onboarding clears completion and returns to onboarding`() {
        store.markCompleted()

        ActivityScenario.launch(MainActivity::class.java).use {
            compose.waitForIdle()
            compose.onNodeWithContentDescription("Settings").performClick()
            compose.waitForIdle()
            compose.onNode(hasScrollAction()).performScrollToNode(hasText("Diagnostics"))
            compose.onNodeWithText("Diagnostics").performClick()
            compose.waitForIdle()
            compose.onNode(hasScrollAction()).performScrollToNode(hasText("Run setup again"))
            compose.onNodeWithText("Run setup again").performClick()
            compose.waitForIdle()

            assertFalse(store.isCompleted())
            compose.onNodeWithText("Speak, and it types").assertIsDisplayed()
        }
    }
}

private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertDoesNotExistCompat() = assertDoesNotExist()
