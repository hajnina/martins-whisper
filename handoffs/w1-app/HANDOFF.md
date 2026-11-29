# HANDOFF: Wave 1 APP lane (branch redesign/w1-app, base 2a7b419)

## Commits (local, not pushed)
1. Add theme tokens, haptics setting, 5-step onboarding rules and readiness logic (intermediate tree does not compile by design)
2. Add Compose home, settings, onboarding screens, thin MainActivity and debug haptics lab
3. Rewrite onboarding, device-fix and launch tests for the Compose UI; add view model, token scan and picker tests
4. This handoff

## Gate (final run, --rerun-tasks, counts from test-result XML)
- :core:test: 201 tests, 0 failed, 0 skipped
- :app:testDebugUnitTest: 253 tests, 0 failed, 2 skipped
- Total 454 tests, 2 skipped, 0 failed (master baseline 432 / 2 / 0)
- :app:assembleDebug: OK (app-debug.apk built)
- scan-mocks, scan-oracle-copy, scan-weak-tests: PASS

## Screens
- Home (ui/home): hero status, readiness list with one-tap fixes, last-dictation card, language and model chips, settings gear.
- Onboarding (onboarding/OnboardingScreen): 5 steps WELCOME, ALLOW, MODEL, TRY_IT, DONE. Required permissions block Continue. Model download starts in the ViewModel on leaving WELCOME, with real progress on MODEL. TRY_IT starts the bubble and has a live practice field.
- Settings (ui/settings): status with fixes, language, model manager (download/import/delete/custom), boot start and idle unload, haptics switch, bubble show and reset position, Advanced (backend, diagnostics, haptics lab in debug, run setup again, version).
- Accessibility guide sheet: numbered steps, Android 13+ restricted-settings steps and an "Open App info" shortcut.
- Language picker sheet: one list (auto + all WhisperLanguages) shared by onboarding, home and settings.
- Debug only: Haptics lab (app/src/debug), every HapticEvent with a description and a play button, reached from Advanced, hooked via DebugHooks from GateE2EInit.

## What changed
- MainActivity is a thin Compose host (dynamic colour theme, LocalHaptics from VibratorHaptics gated by the hapticsEnabled setting, accessibility ContentObserver, onNewIntent). The legacy programmatic-View screen is deleted. EXTRA_OPEN_SETTINGS kept; new EXTRA_FIX ("mic", "overlay", "accessibility", "model", "bubble", "show_bubble").
- MainViewModel owns state and the model download (survives rotation and navigation, not process death; the downloader is resumable).
- SettingsStore: hapticsEnabled, resetBubblePosition(), isSupportedLanguage. Onboarding key onboarding_completed_v1 unchanged.
- Theme: Spacing and Sizes tokens, one MartinsWhisperTheme; UiTokenScanTest enforces no literal colours, dp/sp or tween outside ui/theme.
- Legacy strings removed, new strings in resources, content descriptions on icons and progress.

## Verified (JVM and Robolectric)
Readiness rules and priority order, never "Ready" with a missing check, deep-link ids, clipboard fallback shown as a problem (not success), onboarding step rules, ViewModel state and settings persistence, live accessibility refresh, overlay-permission gate, language picker search, live TRY_IT flow with the real service and bubble, own-package flag clearing, token scan, haptics-lab descriptions.

## Not verified (needs a device, Wave 2)
- Real feel of TOGGLE_ON/OFF, BUTTON, SUCCESS, ERROR on UI; Haptics lab playback of all events.
- Dynamic colour and dark mode look; wavy progress and spring motion.
- Accessibility guide on Android 13+ (restricted settings), "Open App info", return to the app flips the check live.
- Mic permanent-denial path opening App info.
- Real model download progress and resume after process death.
- Bubble start from Home and Settings; hidden-until-lock state.
- Language sheet and accessibility sheet were not rendered in Robolectric (dialog windows); only their content composable is tested.

## Cross-lane items for integration
- BubbleHiddenFlag (ui/home) reads SharedPreferences key overlay_hidden in SettingsStore.PREFS_NAME. The key is an assumption: point it at the overlay lane's real flag at integration, otherwise "bubble hidden" never shows.
- Clipboard fallback: DictationService publishes Success with a message containing "clipboard"; the UI maps that to Copied (a problem). The overlay lane should publish a distinct state so the UI need not match text.
- resetBubblePosition() clears the stored position; a running bubble re-reads it on next start.
- Flags.onboardingV2 in core is no longer read by the app.
