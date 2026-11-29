package com.martins.whisper.onboarding

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class OnboardingFlowTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `flow starts incomplete and completion persists`() {
        val store = OnboardingStore(context)
        store.reset()
        assertFalse(OnboardingStore(context).isCompleted())
        store.markCompleted()
        assertTrue(OnboardingStore(context).isCompleted())
        store.reset()
        assertFalse(OnboardingStore(context).isCompleted())
    }
}
