# HANDOFF ci-walkthrough (local branch ci/walkthrough-1; CI branches ci/walkthrough-1..6 pushed)

## Status: NOT GREEN yet (6 CI iterations used). One tiny fix is committed locally, unpushed.
Last run 46232422133 (ci/walkthrough-6, contains master c4afa43) passed every step up to and including
the bubble off/on round trip (shots 01 .. 11b), then failed at step `diagnostics`:
"timeout 15s waiting for text 'Native whisper.cpp'". Cause: tapping Diagnostics "Show" expands the section
but its lines sit below the fold (FAIL-diagnostics.xml ends at "Compute backend"). Fix (committed, unpushed):
`scroll_to text "Native whisper.cpp"` instead of `wait_for`. Step 13 (second dictation, clipboard fallback)
was not yet exercised in CI. Next action: push as ci/walkthrough-7 and watch.

## What changed
- scripts/ci/emulator-walkthrough.sh rewritten for the new UI; ui_find gained `id` (resource-id) selector and
  an `enabled` filter; `wait_enabled` helper.
- OnboardingScreen.kt: root `semantics { testTagsAsResourceId = true }` + testTags onb_next, onb_back,
  onb_practice, onb_model_start, onb_fix_<fix name lowercase> (onb_fix_grant_mic, onb_fix_grant_overlay, onb_fix_accessibility_guide).
- pr-gate.yml: push trigger also for `ci/walkthrough-*` branches (needed to run from a branch; may be reverted).

## What each step proves (passed in run 46232422133 unless noted)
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
- 12 diagnostics (fix pending), 13 second dictation on Home: asserts log `insert result=Copied` (clipboard fallback; not yet run).

## Findings (app, not fixed)
- Accessibility guide sheet does not auto-close when the service becomes enabled; the script presses Back.
- Settings model section showed an "Import custom model…" line with a Dismiss button after the walk (stale model message); unexplained, not blocking.
- Home and Settings have no testTags (outside ui/**/onboarding); the walkthrough uses copy text there.
