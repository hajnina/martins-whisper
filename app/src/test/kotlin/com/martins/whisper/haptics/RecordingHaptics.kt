package com.martins.whisper.haptics

/** Test double: remembers every event call sites asked for. */
class RecordingHaptics : Haptics {
    val events = mutableListOf<HapticEvent>()
    override fun play(e: HapticEvent) {
        events += e
    }
}
