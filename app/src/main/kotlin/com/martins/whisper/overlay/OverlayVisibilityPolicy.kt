package com.martins.whisper.overlay

/**
 * Dismiss -> screen off (arms) -> unlock (restores). SCREEN_ON alone never restores (it would show on
 * the lock screen) and an unlock without a prior screen off does not either.
 */
class OverlayVisibilityPolicy(private val store: DismissStore) {

    val hidden: Boolean get() = store.dismissed

    fun dismiss() {
        store.dismissed = true
        store.armed = false
    }

    fun onScreenOff() {
        if (store.dismissed) store.armed = true
    }

    /** True when the bubble must come back now. */
    fun onUserPresent(): Boolean {
        if (!store.dismissed || !store.armed) return false
        clear()
        return true
    }

    /** Explicit restore (sliver tap) or service stop. */
    fun clear() {
        store.dismissed = false
        store.armed = false
    }
}
