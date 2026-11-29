package com.martins.whisper.overlay

import android.content.Context

/** Persisted "dismissed until the next screen lock" state. Pure interface so policy tests need no Android. */
interface DismissStore {
    var dismissed: Boolean
    var armed: Boolean
}

/**
 * The overlay's own SharedPreferences (not SettingsStore): the dismissed flag and whether a screen-off
 * has been seen since, so a service restart while hidden stays hidden until the lock cycle completes.
 */
class OverlayPrefs(context: Context) : DismissStore {

    private val prefs = context.applicationContext
        .getSharedPreferences(FILE, Context.MODE_PRIVATE)

    override var dismissed: Boolean
        get() = prefs.getBoolean(KEY_DISMISSED, false)
        set(value) { prefs.edit().putBoolean(KEY_DISMISSED, value).apply() }

    override var armed: Boolean
        get() = prefs.getBoolean(KEY_ARMED, false)
        set(value) { prefs.edit().putBoolean(KEY_ARMED, value).apply() }

    companion object {
        const val FILE = "overlay_prefs"
        private const val KEY_DISMISSED = "dismissed_until_lock"
        private const val KEY_ARMED = "armed_by_screen_off"
    }
}
