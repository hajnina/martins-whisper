# HANDOFF w1-wire (branch redesign/w1-wire, base master 3b61764)

## Gate (--rerun-tasks, counts from result XML)
- :core:test 201 tests, 0 fail. :app:testDebugUnitTest 272 tests, 2 skipped (pre-existing), 0 fail (was 264).
- :app:assembleDebug OK. scan-mocks, scan-oracle-copy, scan-weak-tests OK.

## Changes
1. Haptics toggle live: DictationService builds VibratorHaptics with `{ settings.hapticsEnabled }` (SharedPreferences read per event, no restart).
2. Restore bubble: new `DictationService.ACTION_SHOW_BUBBLE` / `DictationService.showBubble(ctx)` -> `OverlayController.showAgain()` (clears overlay_hidden + armed_by_screen_off, restores a hidden sliver now; if the overlay is not up yet the next show starts visible).
   MainViewModel.setBubbleEnabled(true) uses it when the bubble was hidden (else plain start). MainViewModel observes the overlay_hidden pref (`BubbleHiddenFlag.observe`) and refreshes, so the Home readiness card follows dismiss/restore live.
3. Clipboard fallback: new `DictationState.Copied(message = "Copied — paste it")`, published by the service for InsertResult.Copied (not Success, not busy). Overlay plays HapticEvent.NOTHING_HEARD (soft, not SUCCESS) and shows Scallop/TertiaryContainer/Mic glyph with the honest label. App: `OutcomeRules` maps Copied -> Outcome.Copied; string matching and CLIPBOARD_MESSAGE removed. Onboarding TRY_IT treats Copied as an end state and still fills the practice field.
4. Other handoff items: BubbleHiddenFlag key equals the overlay's ("overlay_hidden", same prefs file; verified). resetBubblePosition on a running bubble and Flags.onboardingV2 are not must-fix; left alone.

## Tests added/changed
DictationServiceRobolectricTest (Copied never Success; haptics live toggle via ShadowVibrator; ACTION_SHOW_BUBBLE clears flags), OverlayControllerRobolectricTest (Copied haptic+label; showAgain), MainViewModelTest (show vs start; Home follows pref live), ReadinessTest, DictationStateTest, FirstDictationLiveTest (now expects Copied).

## Notes
- No scripts/ci edits; no testTag/contentDescription renames.
- Needs device (Wave 2): feel of NOTHING_HEARD for clipboard; sliver -> bubble when tapping Restore in app while the overlay runs.
