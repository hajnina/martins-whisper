# HANDOFF w1-overlay (branch redesign/w1-overlay, master cfea46d merged)

## Gate (merged tree, --rerun-tasks, counts from result XML)
- :core:test 201 tests, 0 fail. :app:testDebugUnitTest 264 tests, 2 skipped (pre-existing), 0 fail.
- :app:assembleDebug OK. scan-mocks, scan-oracle-copy, scan-weak-tests OK. No manifest changes.

## Built (app/.../overlay/)
FluidRing-driven Compose bubble (BubbleContent, BubbleSpec M3 Expressive shape per state), FluidFrameLoop (stops when idle),
BubbleGestureMachine (tap on UP, hold 275 ms records, drag never starts mic, drag cancels recording but not processing, fling + edge snap),
WindowSpring, DismissGeometry (X in its own non-touchable window, magnet, thud haptic), OverlayVisibilityPolicy (dismiss -> SCREEN_OFF arms -> USER_PRESENT restores; sliver restore),
MotionSensorFeeder (registered only while Recording/Processing), OverlayComposeHost, OverlayController (rewritten). Old MicBubbleView stack and its tests removed.
DictationService: new Listener, screen receiver, relayout on config change, overlay.clearDismissed() in stopEverything, voice feed removed.

## Contracts
- Prefs file `martins_whisper_settings` (SettingsStore.PREFS_NAME), key `overlay_hidden` (same as app BubbleHiddenFlag). Extra key `armed_by_screen_off`.
- Haptics: HapticEvent names via Haptics interface. hapticsEnabled hook in the service is `{ true }`: wire the app lane's haptics toggle there.

## TODO / notes
- Clipboard fallback: no distinct state exists; controller string-matches "clipboard" in Success message and plays NOTHING_HEARD. Recommend a distinct state/flag from DictationService.
- App "Restore" (BubbleHiddenFlag.clear) does not notify a running controller; it takes effect on next show/unlock.
- Edited app-lane tests: FirstDictationLiveTest, TapToDictateReproTest, DictationServiceRobolectricTest, DictationServiceLifecycleRobolectricTest (reduced motion via reflection ValueAnimator.setDurationScale 0, reset to 1).
- Idle-unload tests were phase-sensitive (watchdog tick 15 s, idleFor 301 s) and flaked ~50% with my branch only; now idleFor 330 s, 8/8 and final gate green.

## Verified (JVM/Robolectric) vs NOT verified
Verified: gestures, dismiss/restore/lock cycle/restart persistence, sensor registration, haptic sequences, frame loop idles, content descriptions.
Not verified on device (Wave 2): frame cost while dragging, X above gesture bar, hold-to-record feel, sensor response, magnet and haptic feel, real lock-cycle restore, TalkBack custom actions.
