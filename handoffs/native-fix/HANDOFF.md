# native-fix handoff

## Root cause
`native-apk-check: FAIL: missing lib/arm64-v8a/libmartins_whisper.so` was a false negative.
scripts/native-apk-check.sh (set -euo pipefail) tested entries with
`printf '%s\n' "$entries" | grep -qx "lib/$abi/$lib"`. `grep -q` exits at the first match, the
still-writing `printf` gets SIGPIPE, pipefail makes the pipeline fail, so a present lib is reported
missing (CI log shows `printf: write error: Broken pipe` right before the FAIL). It only bites when
the APK entry list exceeds the pipe buffer, which the Compose BOM 2025.10.01 / material3 1.5.0-alpha16 /
material 1.12 bump pushed it past. The lib was in the APK; not an NDK/CMake/abiFilters problem.
Reproduced: 30k-line list, pipe form fails 200/200, here-string 0/200. Locally the OLD script on a freshly
built APK also failed falsely (`missing lib/arm64-v8a/libwhisper.so`).

## Fix (scripts only, no Kotlin)
- scripts/native-apk-check.sh: here-string instead of pipe for the required-lib check; bash substring match for the ABI filter in the report.
- scripts/fetch-latest-apk.sh: same two `printf | grep -q` patterns.

## Evidence
Built on aarch64 host: `-Pmartins.native=true -Pmartins.ndkVersion=30.0.16248370 -Pmartins.cmakeVersion=3.31.5 -PwhisperAbis=arm64-v8a,x86_64 :app:assembleDebug` OK
(x86_64 NDK r27 cannot run on this host; community r30 used). Run with ZIPALIGN=sdk/build-tools/35.0.1/zipalign.
`scripts/native-apk-check.sh app-debug.apk` -> exit 0 in 3 runs: ABIs arm64-v8a + x86_64, 6 libs each incl. libmartins_whisper.so,
JNI exports 14/14 per ABI, zip alignment 16 KB, no bundled model.
`:app:testDebugUnitTest :core:test` BUILD SUCCESSFUL.
Note: new libandroidx.graphics.path.so (from graphics-shapes) is in the APK; the check accepts it.
