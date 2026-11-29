package com.martins.whisper.overlay

import android.content.Context

/** Persisted "dismissed until the next screen lock" state. Pure interface so policy tests need no Android. */
interface DismissStore {
    var dismissed: Boolean
    var armed: Boolean
}

/**
 * The overlay's own accessors over the app preferences file (not via SettingsStore): the dismissed flag and whether a screen-off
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
        /** Same file as SettingsStore: the app Home reads KEY_DISMISSED ("overlay_hidden") from it. */
        const val FILE = com.martins.whisper.data.SettingsStore.PREFS_NAME
        const val KEY_DISMISSED = "overlay_hidden"
        private const val KEY_ARMED = "armed_by_screen_off"
    }
}
