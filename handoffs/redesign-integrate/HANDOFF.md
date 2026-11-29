# HANDOFF redesign/integrate

Branch redesign/integrate = master (68ea379, Wave 0) + origin/master (c8355d6) + redesign/fluid (28d6fcc). Real merges, no rebase, origin history untouched. Not pushed.

## Merge commits
1. `Merge origin/master into redesign/integrate` (parents 68ea379, c8355d6)
2. `Merge redesign/fluid` (clean, adds core/.../core/fluid/FluidRing.kt + test)
3. Fix-up commit: NothingHeard handling in MicBubbleView, import fix in DictationServiceVoiceFeedTest.

## Conflicts and resolution
- Remote files added under src/*/java in a dir Wave 0 moved: ExpressiveIcon, ExpressiveShape, SpringSolver, DictationServiceVoiceFeedTest, ExpressiveShapeTest, InstrumentRenderTest, OverlayVoiceFeedTest, SpringSolverTest. Git placed them in kotlin/ (UA); accepted. No src/*/java tree exists.
- BubblePresentation.kt, MicBubbleView.kt, BubblePresentationTest.kt (content): took remote (Precision Instrument + WhisperOverlayPalette), switched import to com.martins.whisper.dictation.DictationState, added the NothingHeard state (Wave 0) to BubblePresentation.of (NOTHING_HEARD_ACCENT, MIC icon) and MicBubbleView.onDraw (muted mic, default plate). Wave 0's old orb code (OrbDynamics usage) dropped with the remote bubble rewrite.
- OverlayController.kt: kept both imports (dictation.DictationState + remote AnimationPolicy/VoiceFeatures).
- DictationServiceLifecycleRobolectricTest.kt: kept remote tests (31 s sweep tolerant of Idle, 600 ms success dwell), replaced DictationService.state with DictationStateHolder.state.
- DictationServiceVoiceFeedTest / InstrumentRenderTest / OverlayVoiceFeedTest: service.DictationState -> dictation.DictationState; DictationService.state -> DictationStateHolder.state; InsertResult/TextInserter now from accessibility package.
- Auto-merged cleanly (verified by compile/tests): DictationService.kt (hold-to-record, remembered-target insert b18e3e3), MainActivity.kt, app/build.gradle.kts, OverlayStateMachine/MicBubbleView tests. No ACTION_TRANSCRIPT reintroduced.
- Kept from remote: CI gate/release workflows, grant routing, debug activity. Workflows reference no src/*/java path (only app/src/main/cpp/..., unchanged; scripts/native-apk-check.sh already uses kotlin/).

## Gate (--rerun-tasks, counts from build/test-results XML)
`:core:test :app:testDebugUnitTest`: tests=432 skipped=2 failed=0 errors=0 (Wave 0 was 394). scan-mocks, scan-oracle-copy, scan-weak-tests rc=0. `:app:assembleDebug` BUILD SUCCESSFUL.
Env note: needs ANDROID_HOME=<repo>/android-toolchain/sdk, a local.properties (git-ignored) and -Pandroid.aapt2FromMavenOverride=.../sdk/build-tools/35.0.1/aapt2 (aarch64 host).

## Check
`git merge-base --is-ancestor origin/master HEAD` = true (so a push is a fast-forward of origin/master).

## Notes for Wave 1
Remote bubble still draws its own palette (WhisperOverlayPalette in ui/theme/Color.kt); the fluid lane replaces visuals. Haptics package is still not wired into the new bubble.
