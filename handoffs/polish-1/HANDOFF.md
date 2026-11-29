# HANDOFF polish-1 (branch redesign/polish-1, local only, base a9fddd7)

## Findings per screenshot (before; CI emulator run 46233326819, shots in owner/device/ci-shots-a9fddd7)
- ALL screens: colours were wallpaper-derived (slate-blue buttons, pink hero, mauve checkmarks) because MainActivity passed dynamicColor=true. This contradicts the indigo/teal brand tokens (ux-flows 4.1) and the overlay palette. Root cause of "not coherent".
- Type: titleLarge/titleSmall/bodySmall/label*/headlineLarge/Small were undefined, so hero title (07), accessibility sheet title (02d) and section labels fell back to light M3 defaults beside ExtraBold headings.
- 01 welcome / 06 done: large empty middle, fine for a wizard; not changed (human eye).
- 02/03 allow: rows showed only a bare permission name ("Text insertion") with no reason. Added one-line why under each.
- 04b model, 05c try-it: OK.
- 07 home: structure OK; colours per dynamic issue. Language/model chips lack dropdown affordance (not changed).
- 08 settings status: "Speech model: Granted" wrong word. Now Installed / Not installed.
- 09/10 settings models: stale "Model ready" note + Dismiss stuck permanently; per-row Download/Import buttons floated unaligned under rows.
- 10/12: Behaviour, Haptics, Overlay, Advanced cards consistent; OK.
- Overlay bubble present in every shot (expected, real overlay window).

## Stale "Import custom model..." / Dismiss bug
Cause: ModelBrowser.completeInstalled sets message "Model ready" (also after the onboarding download); nothing ever cleared it, and the Dismiss button was shown for any message. Fix (SettingsScreen): clear any leftover message once on entering Settings, auto-dismiss success notes after 4 s, Dismiss button only for errors.

## Changes
- MainActivity: MartinsWhisperTheme() (dynamic colour off, brand indigo/teal everywhere).
- ui/theme/Type.kt: all missing roles defined (headlineLarge/Small, titleLarge/Small, bodySmall, labelMedium/Small).
- SettingsScreen: stale message fix, model status wording, model action row aligned with row text and tighter gap.
- OnboardingScreen + strings.xml: permission reasons (onb_perm_*_why), status_installed / status_not_installed.
testTags and content descriptions untouched.

## Gate (JDK 17, --rerun-tasks, counts from result XML)
:core:test 201 tests, 0 skipped, 0 failed; :app:testDebugUnitTest 272 tests, 2 skipped, 0 failed, 0 errors; scan-mocks/oracle-copy/weak-tests rc=0; :app:assembleDebug BUILD SUCCESSFUL (qemu ld-linux noise on aarch64, non-fatal).

## Needs a human eye
Colour change on a real device (dynamic off), dark mode (no dark screenshots exist), Home chips affordance, empty space on Welcome/Done, whether Martin wants a Material You toggle later (not built, MFVP).
