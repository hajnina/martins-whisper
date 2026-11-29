package com.martins.whisper.data

import android.app.Application
import com.martins.whisper.core.asr.LanguagePrefs
import com.martins.whisper.core.asr.ModelCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
class LanguageSettingsTest {

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = RuntimeEnvironment.getApplication()
        app.deleteSharedPreferences(SettingsStore.PREFS_NAME)
    }

    @Test
    fun `default language is English and auto detection is opt-in`() {
        val settings = SettingsStore(app)

        assertEquals("en", SettingsStore.DEFAULT_LANGUAGE)
        assertEquals("en", settings.language)
        assertEquals("en", settings.effectiveLanguage())
        assertTrue(SettingsStore.isSupportedLanguage(SettingsStore.LANGUAGE_AUTO))
    }

    @Test
    fun `selected Czech is persisted and passed to the engine`() {
        SettingsStore(app).language = SettingsStore.LANGUAGE_CZECH

        val reloaded = SettingsStore(app)
        assertEquals("cs", reloaded.language)
        assertEquals("cs", reloaded.effectiveLanguage())
    }

    @Test
    fun `auto language leaves whisper to detect`() {
        SettingsStore(app).language = SettingsStore.LANGUAGE_AUTO

        assertNull(SettingsStore(app).languageOrNull())
        assertNull(SettingsStore(app).effectiveLanguage())
    }

    @Test
    fun `an unsupported stored language falls back to English`() {
        app.getSharedPreferences(SettingsStore.PREFS_NAME, Application.MODE_PRIVATE)
            .edit()
            .putString(SettingsStore.KEY_LANGUAGE, "xx")
            .commit()

        assertEquals("en", SettingsStore(app).language)
        assertEquals("en", SettingsStore(app).effectiveLanguage())
    }

    @Test
    fun `every whisper language can be stored, the same list as onboarding offers`() {
        val settings = SettingsStore(app)
        com.martins.whisper.core.asr.WhisperLanguages.all.forEach { language ->
            settings.language = language.code
            assertEquals(language.code, SettingsStore(app).language)
        }
    }

    @Test
    fun `onboarding language prefs take precedence over the legacy language key`() {
        val settings = SettingsStore(app)
        settings.language = SettingsStore.LANGUAGE_ENGLISH
        settings.languagePrefs = LanguagePrefs("cs", listOf("de", "sk"), stickyAuto = false)

        val reloaded = SettingsStore(app)
        assertEquals("cs", reloaded.effectiveLanguage())
        assertEquals(listOf("de", "sk"), reloaded.languagePrefs!!.secondaryLanguages)
        assertFalse(reloaded.languagePrefs!!.stickyAuto)
        assertEquals("cs", reloaded.language)
    }

    @Test
    fun `language prefs keep every whisper primary code, not just en and cs`() {
        val settings = SettingsStore(app)
        settings.languagePrefs = LanguagePrefs("ja", listOf("ko"))

        assertEquals("ja", SettingsStore(app).effectiveLanguage())
        assertEquals(listOf("ja", "ko"), SettingsStore(app).languagePrefs!!.allowedLanguages())
    }

    @Test
    fun `corrupt language prefs fall back to the legacy language key`() {
        SettingsStore(app).language = SettingsStore.LANGUAGE_CZECH
        app.getSharedPreferences(SettingsStore.PREFS_NAME, Application.MODE_PRIVATE)
            .edit()
            .putString(SettingsStore.KEY_LANGUAGE_PREFS, "v9|nonsense")
            .commit()

        val settings = SettingsStore(app)
        assertNull(settings.languagePrefs)
        assertEquals("cs", settings.effectiveLanguage())
    }

    @Test
    fun `clearing language prefs restores the legacy auto behaviour`() {
        val settings = SettingsStore(app)
        settings.language = SettingsStore.LANGUAGE_AUTO
        settings.languagePrefs = LanguagePrefs("de")
        assertEquals("de", settings.effectiveLanguage())

        settings.language = SettingsStore.LANGUAGE_AUTO
        settings.languagePrefs = null
        assertNull(SettingsStore(app).effectiveLanguage())
    }

    @Test
    fun `changing the legacy language updates existing onboarding prefs`() {
        val settings = SettingsStore(app)
        settings.languagePrefs = LanguagePrefs("cs", listOf("sk"))

        settings.language = SettingsStore.LANGUAGE_ENGLISH
        assertEquals("en", SettingsStore(app).effectiveLanguage())
        assertEquals(listOf("sk"), SettingsStore(app).languagePrefs!!.secondaryLanguages)

        settings.language = SettingsStore.LANGUAGE_AUTO
        assertNull(SettingsStore(app).languagePrefs)
        assertNull(SettingsStore(app).effectiveLanguage())
    }

    @Test
    fun `default model stays the multilingual base model`() {
        assertEquals("base", SettingsStore.DEFAULT_MODEL_ID)
        val base = ModelCatalog.byId(SettingsStore.DEFAULT_MODEL_ID)
        assertEquals("base", base?.id)
        assertTrue(base!!.multilingual)
        assertFalse(ModelCatalog.byId("base.en")!!.multilingual)
    }
}
