# HANDOFF redesign/w0 (Wave 0)

Branch redesign/w0 from master f085f56. Not pushed.

## Commits (oldest first)
- d999ddd Move app sources src/{main,test}/java -> kotlin (pure git mv)
- c84fc36 Fix hard-coded src/main/java path in OnboardingContractTest
- e4c4f4f Delete dead / MFVP-stopped code
- 8273b89 AGENTS.md source root path
- 85df409 DictationStateHolder + NothingHeard, drop ACTION_TRANSCRIPT broadcast
- ab40f9f Compose BOM / material3 bump, one expressive theme, Material3 DayNight Activity theme
- 288eef5 Haptics API + VIBRATE permission (not wired)

## Gate (final)
`:core:test :app:testDebugUnitTest` (no --offline) + scan-*.sh:
TESTS run=394 skipped=2 failed=0 errors=0; scan-mocks, scan-oracle-copy, scan-weak-tests rc=0.
`:app:assembleDebug`: BUILD SUCCESSFUL. Baseline was 383 tests.
Counts come from build/test-results XML (Gradle UP-TO-DATE hid a failure after 0a once).

## Versions chosen
- Compose BOM 2024.12.01 -> 2025.10.01 (ui 1.9.4, foundation 1.9.4)
- material3 pinned 1.5.0-alpha16 (BOM gives 1.4.0, where MaterialExpressiveTheme/MotionScheme are internal). Newer 1.5.0-alpha20+ and 1.5.0 need compileSdk 37 + AGP 9.1, so alpha16 is the newest usable with AGP 8.7.3 / compileSdk 35.
- androidx.graphics:graphics-shapes 1.1.0 (added, for MaterialShapes)
- activity-compose 1.9.3 -> 1.10.1
- com.google.android.material:material 1.12.0 (only for the XML theme parent Theme.Material3.DayNight.NoActionBar)
- AGP 8.7.3, Kotlin 2.0.21, Gradle 8.9 unchanged. Run Gradle with JDK 17.

## Skipped / notes
- Stray `audioAttrs` line: not present in the code (it existed only in the audit's proposed snippet); nothing to remove.
- EnergyVad kept (now used only by its own test).
- Haptics not wired to any call site, per brief. Settings switch `hapticsEnabled` not added (Wave 1).
- graphics-shapes added as dependency only; no MaterialShapes usage yet.
- Material3 Expressive API is @ExperimentalMaterial3ExpressiveApi (alpha); opt in where used.
- OnboardingLaunchTest failed once mid-0c and passed after the test fixes with no targeted change; watch for flakiness. DictationStateHolder is a global object: call DictationStateHolder.reset() in test setUp.
- Env: aapt2 from SDK build-tools 35.0.1 via -Pandroid.aapt2FromMavenOverride is required on this host.

## API surface for Wave 1
State: `com.martins.whisper.dictation.DictationStateHolder` (object)
- `state: StateFlow<DictationState>`, `lastTranscript: StateFlow<String?>`, `publish(state)`, `publishTranscript(text)`, `reset()`.
- `DictationState` now includes `NothingHeard(message = "Didn't catch that")`. `isBusy` is false for Idle/Success/NothingHeard/Error. Silent mic stays Error. The ACTION_TRANSCRIPT broadcast no longer exists.

Theme: `com.martins.whisper.ui.theme.MartinsWhisperTheme { }` is the single theme (MaterialExpressiveTheme, MotionScheme.expressive(), WhisperLight/DarkColorScheme, WhisperShapes, WhisperTypography, `WhisperPillShape`). `MartinsOnboardingTheme` wraps it and adds `LocalMotionDurations`. Activity XML theme `Theme.MartinsWhisper` = Material3 DayNight NoActionBar.

Haptics: package `com.martins.whisper.haptics`
- `interface Haptics { fun play(e: HapticEvent) }`, `NoHaptics`, `HapticEvent` (PRESS, RECORD_START, RECORD_STOP, SUCCESS, NOTHING_HEARD, ERROR, DRAG_START, MAGNET_ENTER, MAGNET_LEAVE, DISMISSED, RESTORED, EDGE_SNAP, TOGGLE_ON, TOGGLE_OFF, BUTTON).
- Real: `VibratorHaptics.from(context) { settingEnabled }` (40 ms per-event debounce, honours system touch feedback; ladder composition -> waveform -> predefined, one-shot on exception).
- Test: `RecordingHaptics` (src/test, `.events`).
- VIBRATE permission is in the manifest. Call-site table: owner/audits/2026-11-29/haptics.md section 4.
