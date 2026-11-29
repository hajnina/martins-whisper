# HANDOFF ci-walkthrough (local branch ci/walkthrough-1; CI branches ci/walkthrough-1..6 pushed)

## Status: GREEN
PR Gate - Emulator Walkthrough run 46233326819 on branch ci/walkthrough-7 (contains master c4afa43):
https://github.com/hajnina/martins-whisper/actions/runs/46233326819 : "walkthrough OK", all steps 01..13b.
History: runs on walkthrough-1..6 fixed selectors step by step (see git log); 7 added the diagnostics scroll
and the guide-sheet auto-close ("guide sheet closed itself after the grant" in the log).
JVM gate on the final head (--rerun-tasks): :app:testDebugUnitTest 272 tests, 2 skipped, 0 failed;
:core:test 201 tests, 0 failed (counts from result XML).

## What changed
- scripts/ci/emulator-walkthrough.sh rewritten for the new UI; ui_find gained `id` (resource-id) selector and
  an `enabled` filter; `wait_enabled` helper.
- OnboardingScreen.kt: root `semantics { testTagsAsResourceId = true }` + testTags onb_next, onb_back,
  onb_practice, onb_model_start, onb_fix_<fix name lowercase> (onb_fix_grant_mic, onb_fix_grant_overlay, onb_fix_accessibility_guide).
- pr-gate.yml: push trigger also for `ci/walkthrough-*` branches (needed to run from a branch; may be reverted).

## What each step proves (all passed in run 46233326819)
- 01 welcome: onboarding 1/5 renders (id onb_next + title), Continue enabled.
- 02 allow: Continue disabled while mic missing (asserted), mic fix button present.
- 02b/02c: real RECORD_AUDIO system dialog, row flips to Done. Overlay recognised after appops grant (asserted).
- 02d accessibility: guide sheet, system Accessibility settings via UI, switch on, back, sheet dismissed.
- 03: all three rows Done, Continue enabled. 04/04b: model step, real ggml-tiny download (prefs seed model_id=tiny), "is ready.".
- 05: TRY_IT shows practice field + bubble window (dumpsys); geometric bubble tap -> capture-start log; second tap -> tap-stop;
  service log `insert result=Inserted inserted=true` (asserted from the log, because the on-screen status returns to Idle
  after a short dwell and polling misses it) plus 'fellow' in the practice field (JFK WAV inject).
- 06 done, 07 home ("Ready to dictate", bubble window, last-dictation card), 08-10 settings (status, model manager,
  Tiny row, behaviour/haptics), 11/11b bubble switch off -> window gone, on -> window back.
- 12 diagnostics lines (scrolled to) show native whisper.cpp; 13 second dictation on Home asserts log `insert result=Copied` (clipboard fallback).

## App change
- AppRoot closes the accessibility guide sheet when the accessibility permission turns on (script keeps Back as fallback).

## Findings (app, not fixed)
- Settings model section showed an "Import custom model…" line with a Dismiss button after the walk (stale model message); unexplained, not blocking.
- Home and Settings have no testTags (outside ui/**/onboarding); the walkthrough uses copy text there.
