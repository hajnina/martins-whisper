package com.martins.whisper.ui

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.martins.whisper.asr.ModelRepositoryProvider
import com.martins.whisper.core.asr.ModelCatalog
import com.martins.whisper.data.SettingsStore
import com.martins.whisper.onboarding.OnboardingStore
import com.martins.whisper.ui.home.Fix
import com.martins.whisper.ui.home.Headline
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class MainViewModelTest {

    private val app: Application = ApplicationProvider.getApplicationContext()
    private var permissions = PermissionSnapshot(microphone = true, overlay = true, accessibility = true, notifications = true)
    private var hidden = false
    private var starts = 0
    private var stops = 0
    private var shows = 0

    @Before
    fun setUp() {
        ModelRepositoryProvider.resetForTests()
        OnboardingStore(app).reset()
        app.getSharedPreferences(SettingsStore.PREFS_NAME, 0).edit().clear().commit()
    }

    @After
    fun tearDown() {
        ModelRepositoryProvider.resetForTests()
    }

    private fun seedModel() {
        val repo = ModelRepositoryProvider.forContext(app)
        val spec = ModelCatalog.requireById(SettingsStore(app).modelId)
        repo.modelFile(spec).also { it.parentFile?.mkdirs() }.writeBytes(ByteArray(64))
    }

    private fun viewModel() = MainViewModel(
        app = app,
        readPermissions = { permissions },
        readBubbleHidden = { hidden },
        startService = { starts++ },
        stopService = { stops++ },
        showBubble = { shows++ },
        io = Dispatchers.Unconfined,
    )

    @Test
    fun `missing model is the first fix once permissions are granted`() {
        val vm = viewModel()
        assertEquals(Fix.GET_MODEL, vm.state.value.readiness.primaryFix)
        assertFalse(vm.state.value.readiness.isReady)
    }

    @Test
    fun `ready only when everything is real`() {
        seedModel()
        SettingsStore(app).overlayEnabled = true
        val vm = viewModel()
        assertTrue(vm.state.value.readiness.isReady)
        assertEquals(Headline.READY, vm.state.value.readiness.headline)
    }

    @Test
    fun `accessibility turning off flips ready to the guide fix on refresh`() {
        seedModel()
        SettingsStore(app).overlayEnabled = true
        val vm = viewModel()
        assertTrue(vm.state.value.readiness.isReady)

        permissions = permissions.copy(accessibility = false)
        vm.refresh()

        assertFalse(vm.state.value.readiness.isReady)
        assertEquals(Fix.ACCESSIBILITY_GUIDE, vm.state.value.readiness.primaryFix)
    }

    @Test
    fun `a hidden bubble is not ready and showing it clears the flag and starts the service`() {
        seedModel()
        SettingsStore(app).overlayEnabled = true
        hidden = true
        val vm = viewModel()
        assertFalse(vm.state.value.readiness.isReady)
        assertEquals(Fix.SHOW_BUBBLE, vm.state.value.readiness.primaryFix)

        hidden = false
        assertTrue(vm.setBubbleEnabled(true))
        assertEquals(1, starts)
    }

    @Test
    fun `bubble cannot be enabled without the overlay permission`() {
        permissions = permissions.copy(overlay = false)
        val vm = viewModel()

        assertFalse(vm.setBubbleEnabled(true))

        assertFalse(SettingsStore(app).overlayEnabled)
        assertEquals(0, starts)
    }

    @Test
    fun `haptics and language settings persist through the view model`() {
        val vm = viewModel()
        assertTrue(vm.state.value.hapticsEnabled)

        vm.setHaptics(false)
        vm.setLanguage("cs")

        assertFalse(vm.state.value.hapticsEnabled)
        assertFalse(SettingsStore(app).hapticsEnabled)
        assertEquals("cs", vm.state.value.languageCode)
        vm.setLanguage("not-a-language")
        assertEquals("cs", SettingsStore(app).language)
    }

    @Test
    fun `onboarding completion round trips`() {
        val vm = viewModel()
        assertFalse(vm.state.value.onboardingCompleted)
        vm.completeOnboarding()
        assertTrue(vm.state.value.onboardingCompleted)
        vm.restartOnboarding()
        assertFalse(vm.state.value.onboardingCompleted)
    }

    @Test
    fun `disabling the bubble stops the service`() {
        val vm = viewModel()
        assertTrue(vm.setBubbleEnabled(false))
        assertEquals(1, stops)
    }

    @Test
    fun `restoring a hidden bubble notifies the running overlay instead of only clearing the flag`() {
        seedModel()
        hidden = true
        val prefs = app.getSharedPreferences(SettingsStore.PREFS_NAME, 0)
        prefs.edit().putBoolean("overlay_hidden", true).commit()
        val vm = viewModel()
        assertTrue(vm.setBubbleEnabled(true))
        assertEquals(1, shows)
        assertEquals(0, starts)
        assertFalse(prefs.getBoolean("overlay_hidden", true))
    }

    @Test
    fun `a visible bubble just starts the service`() {
        seedModel()
        val vm = viewModel()
        assertTrue(vm.setBubbleEnabled(true))
        assertEquals(1, starts)
        assertEquals(0, shows)
    }

    @Test
    fun `home readiness follows the overlay hidden preference live`() {
        seedModel()
        val prefs = app.getSharedPreferences(SettingsStore.PREFS_NAME, 0)
        SettingsStore(app).overlayEnabled = true
        val vm = MainViewModel(
            app = app,
            readPermissions = { permissions },
            startService = {},
            stopService = {},
            showBubble = {},
            io = Dispatchers.Unconfined,
        )
        assertTrue(vm.state.value.readiness.isReady)
        prefs.edit().putBoolean("overlay_hidden", true).commit()
        assertEquals(Headline.BUBBLE_HIDDEN, vm.state.value.readiness.headline)
        prefs.edit().putBoolean("overlay_hidden", false).commit()
        assertTrue(vm.state.value.readiness.isReady)
    }
}
