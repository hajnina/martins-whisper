package com.martins.whisper.data

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class SettingsHapticsTest {

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = RuntimeEnvironment.getApplication()
        app.deleteSharedPreferences(SettingsStore.PREFS_NAME)
    }

    @Test
    fun `haptics are on by default`() {
        assertTrue(SettingsStore(app).hapticsEnabled)
    }

    @Test
    fun `haptics switch persists across store instances`() {
        SettingsStore(app).hapticsEnabled = false
        assertFalse(SettingsStore(app).hapticsEnabled)
        SettingsStore(app).hapticsEnabled = true
        assertTrue(SettingsStore(app).hapticsEnabled)
    }

    @Test
    fun `bubble position reset forgets the saved spot`() {
        val settings = SettingsStore(app)
        settings.saveBubblePosition(10, 20)
        assertTrue(settings.hasSavedBubblePosition())
        settings.resetBubblePosition()
        assertFalse(SettingsStore(app).hasSavedBubblePosition())
        assertEquals(SettingsStore.UNSET_POSITION, SettingsStore(app).bubbleX)
    }
}
