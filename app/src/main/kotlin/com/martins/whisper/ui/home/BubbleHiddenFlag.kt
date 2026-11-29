package com.martins.whisper.ui.home

import android.content.Context
import com.martins.whisper.data.SettingsStore

/**
 * Whether the bubble was dismissed and stays hidden until the next screen lock. The overlay lane
 * owns writing this flag; the home screen only reads it, so "Ready" is never shown while the
 * bubble is actually hidden. Kept as its own tiny reader so the two lanes do not edit the same
 * SettingsStore lines; if the overlay lane exposes a typed property, point [read] at it.
 */
object BubbleHiddenFlag {
    const val KEY = "overlay_hidden"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(SettingsStore.PREFS_NAME, Context.MODE_PRIVATE)

    fun read(context: Context): Boolean = prefs(context).getBoolean(KEY, false)

    fun clear(context: Context) {
        prefs(context).edit().putBoolean(KEY, false).apply()
    }
}
