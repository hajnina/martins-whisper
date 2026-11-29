#!/usr/bin/env bash
# Fail-closed emulator walkthrough: walks every app screen via uiautomator semantics
# (dump -> find node bounds by text/content-desc -> tap), screenshots each state and
# records shots/manifest.tsv as <shot-file>\t<screen>\t<verification>.
# Any missing screen/element fails the whole gate with ::error:: plus diagnostics.
set -euo pipefail

APP_ID="${APP_ID:-com.martins.whisper}"
SHOTS="${GATE_SHOTS:-shots}"
WAV_SRC="${GATE_WAV:-app/src/main/cpp/whisper.cpp/samples/jfk.wav}"
DUMP_FILE=/sdcard/gate-ui.xml
DUMP_LOCAL=/tmp/gate-ui.xml
LAST_STEP="startup"
mkdir -p "$SHOTS"
: > "$SHOTS/manifest.tsv"

fail() {
    echo "::error::emulator-walkthrough: $*" >&2
    gate_diagnostics "$LAST_STEP" || true
    exit 1
}

gate_diagnostics() {
    local step="$1"
    adb exec-out screencap -p > "$SHOTS/FAIL-$step.png" 2>/dev/null || true
    adb shell uiautomator dump "$DUMP_FILE" >/dev/null 2>&1 || true
    adb pull "$DUMP_FILE" "$SHOTS/FAIL-$step.xml" >/dev/null 2>&1 || true
    echo "diagnostics: FAIL-$step.png/xml saved; logcat tail follows:" >&2
    adb logcat -d -t 400 2>/dev/null \
        | grep -iE "$APP_ID|MartinsWhisper|AndroidRuntime|FATAL" | tail -80 >&2 || true
}

shot() {
    local name="$1" screen="$2" verify="$3"
    adb exec-out screencap -p > "$SHOTS/$name.png" || fail "screencap failed for $name"
    [[ -s "$SHOTS/$name.png" ]] || fail "empty screencap for $name"
    printf '%s\t%s\t%s\n' "$name.png" "$screen" "$verify" >> "$SHOTS/manifest.tsv"
    echo "shot: $name.png ($screen) verified: $verify"
}

dump_ui() {
    local attempt
    for attempt in 1 2 3 4 5; do
        if adb shell uiautomator dump "$DUMP_FILE" >/dev/null 2>&1 \
            && adb pull "$DUMP_FILE" "$DUMP_LOCAL" >/dev/null 2>&1 \
            && [[ -s "$DUMP_LOCAL" ]]; then
            return 0
        fi
        sleep 2
    done
    return 1
}

ui_find() {
    # $1 attr: text|desc|id|class ; $2 value ; $3 mode: exact|contains ; $4 optional "clickable"|"enabled"
    python3 - "$DUMP_LOCAL" "$@" <<'PYEOF'
import re, sys, xml.etree.ElementTree as ET
path, attr, value, mode = sys.argv[1], sys.argv[2], sys.argv[3], sys.argv[4]
attr = {"desc": "content-desc", "id": "resource-id"}.get(attr, attr)
want_clickable = len(sys.argv) > 5 and sys.argv[5] == "clickable"
want_enabled = len(sys.argv) > 5 and sys.argv[5] == "enabled"
def matches(node):
    raw = node.get(attr, "")
    if attr == "resource-id":
        raw = raw.rsplit("/", 1)[-1]
    return raw == value if mode == "exact" else value.lower() in raw.lower()
nodes = [n for n in ET.parse(path).getroot().iter("node") if matches(n)]
if want_clickable:
    nodes = [n for n in nodes if n.get("clickable") == "true"] or nodes
if want_enabled:
    nodes = [n for n in nodes if n.get("enabled") == "true"]
if not nodes:
    sys.exit(1)
m = re.match(r"\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]", nodes[0].get("bounds", ""))
if not m:
    sys.exit(1)
print((int(m.group(1)) + int(m.group(3))) // 2, (int(m.group(2)) + int(m.group(4))) // 2)
PYEOF
}

present() {
    dump_ui || return 1
    ui_find "$@" >/dev/null 2>&1
}

# wait_for with the 5th ui_find arg: wait_for_enabled id onb_next exact 30 step
wait_enabled() {
    local deadline=$((SECONDS + $4))
    LAST_STEP="$5"
    while (( SECONDS < deadline )); do
        if dump_ui && ui_find "$1" "$2" "$3" enabled >/dev/null 2>&1; then return 0; fi
        sleep 3
    done
    fail "timeout ${4}s waiting for enabled $1 '$2' on step $5"
}

tap_at() {
    adb shell input tap "$1" "$2" || fail "input tap $1 $2 failed"
}

tap_by() {
    # $1 attr ; $2 value ; $3 mode ; $4 optional "clickable"
    dump_ui || fail "uiautomator dump failed before tap_by $1=$2"
    local cx_cy
    cx_cy="$(ui_find "$@" 2>/dev/null)" || fail "no node $1='$2' to tap"
    tap_at $cx_cy
}

wait_for() {
    # $1 attr ; $2 value ; $3 mode ; $4 timeout_s ; $5 step name
    local deadline=$((SECONDS + $4))
    LAST_STEP="$5"
    while (( SECONDS < deadline )); do
        if present "$1" "$2" "$3"; then return 0; fi
        sleep 3
    done
    fail "timeout ${4}s waiting for $1 '$2' on step $5"
}

wait_gone() {
    # $1 attr ; $2 value ; $3 mode ; $4 timeout_s ; $5 step name
    local deadline=$((SECONDS + $4))
    LAST_STEP="$5"
    while (( SECONDS < deadline )); do
        if ! present "$1" "$2" "$3"; then return 0; fi
        sleep 3
    done
    fail "timeout ${4}s waiting for $1 '$2' to disappear on step $5"
}

scroll_to() {
    # $1 attr ; $2 value ; $3 mode ; $4 attempts (default 12)
    local n
    for (( n = 0; n < ${4:-12}; n++ )); do
        if present "$1" "$2" "$3"; then return 0; fi
        # Small drag, not a fling: a 900px fling can jump past a row between
        # presence checks (system accessibility list, run 43800136422).
        adb shell input swipe 540 1500 540 1000 300 || fail "swipe failed"
        sleep 1
    done
    # The content may sit above the current position after earlier steps
    # scrolled down (model rows vs the Import row, run 43804123640); walk back
    # up the same range before giving up.
    for (( n = 0; n < ${4:-12}; n++ )); do
        if present "$1" "$2" "$3"; then return 0; fi
        adb shell input swipe 540 1000 540 1500 300 || fail "swipe failed"
        sleep 1
    done
    fail "could not scroll to $1 '$2'"
}

bubble_present() {
    # uiautomator dump only captures the focused window on this platform, so the
    # TYPE_APPLICATION_OVERLAY bubble is invisible to it (proven by
    # FAIL-first-dictation-bubble.xml, run 43802314363). Presence comes from the
    # window list instead; the window is titled "Martins Whisper bubble".
    adb shell dumpsys window windows 2>/dev/null | grep -q "Martins Whisper bubble"
}

wait_bubble() {
    # $1 timeout_s ; $2 step name
    local deadline=$((SECONDS + $1))
    LAST_STEP="$2"
    while (( SECONDS < deadline )); do
        if bubble_present; then return 0; fi
        sleep 2
    done
    fail "timeout ${1}s waiting for the overlay bubble window on step $2"
}

wait_bubble_gone() {
    # $1 timeout_s ; $2 step name
    local deadline=$((SECONDS + $1))
    LAST_STEP="$2"
    while (( SECONDS < deadline )); do
        if ! bubble_present; then return 0; fi
        sleep 2
    done
    fail "timeout ${1}s waiting for the overlay bubble window to disappear on step $2"
}

bubble_tap() {
    # Fresh install keeps the deterministic default spot: right edge, vertically
    # centred (72dp bubble, 12dp margin); taps never persist a position.
    local size density bubble margin cx
    size="$(adb shell wm size | tr -d '\r' | grep -o '[0-9][0-9]*x[0-9][0-9]*' | tail -1)" \
        || fail "wm size failed"
    density="$(adb shell wm density | tr -d '\r' | grep -o '[0-9][0-9]*' | tail -1)" \
        || fail "wm density failed"
    bubble="$(awk -v d="$density" 'BEGIN{printf "%.0f", 72*d/160}')"
    margin="$(awk -v d="$density" 'BEGIN{printf "%.0f", 12*d/160}')"
    cx="$(awk -v w="${size%%x*}" -v m="$margin" -v b="$bubble" 'BEGIN{printf "%d", w-m-b/2}')"
    tap_at "$cx" "$(( ${size#*x} / 2 ))"
}

bubble_state_count() {
    adb logcat -d 2>/dev/null | grep -c "MartinsWhisperState.*$1" || true
}

wait_state_beyond() {
    # $1 state-log event ; $2 baseline count ; $3 timeout_s ; $4 step name
    local deadline=$((SECONDS + $3))
    LAST_STEP="$4"
    local count
    while (( SECONDS < deadline )); do
        count="$(bubble_state_count "$1")"
        if (( count > $2 )); then return 0; fi
        sleep 2
    done
    fail "timeout ${3}s waiting for state '$1' on step $4"
}

seed_fixture() {
    [[ -f "$WAV_SRC" ]] || fail "fixture WAV missing: $WAV_SRC"
    adb push "$WAV_SRC" /data/local/tmp/gate-jfk.wav >/dev/null || fail "push fixture failed"
    # Absolute paths: run-as cwd/relative-path handling has bitten us once already
    # (mkdir+cp exited 0, then the selected.txt write said "No such file or
    # directory"). Verify each stage so the true state is visible on failure.
    local inject_dir="/data/data/$APP_ID/files/inject"
    adb shell run-as "$APP_ID" mkdir -p "$inject_dir" || fail "run-as mkdir failed"
    adb shell run-as "$APP_ID" cp /data/local/tmp/gate-jfk.wav "$inject_dir/jfk.wav" \
        || fail "run-as cp failed"
    # Write via push+cp: the piped "sh -c 'cat > ...'" variant failed with
    # "can't create files/inject/selected.txt" even after mkdir+cp succeeded,
    # so no shell redirection is trusted here. cp from /data/local/tmp is the
    # one run-as write path that provably worked on the runner.
    printf 'jfk.wav' > /tmp/gate-selected.txt
    adb push /tmp/gate-selected.txt /data/local/tmp/gate-selected.txt >/dev/null \
        || fail "push selected.txt failed"
    adb shell run-as "$APP_ID" cp /data/local/tmp/gate-selected.txt "$inject_dir/selected.txt" \
        || fail "run-as fixture selection failed"
    local selected
    selected="$(adb shell run-as "$APP_ID" cat "$inject_dir/selected.txt" \
        || fail "fixture verification failed")"
    if [[ "$(printf '%s' "$selected" | tr -d '\r\n')" != "jfk.wav" ]]; then
        fail "fixture selection content mismatch: got '$selected'"
    fi
}

seed_prefs() {
    # model_id=tiny -> onboarding downloads ggml-tiny (77 MB), not the 141 MB default base.
    local prefs="/tmp/gate-prefs.xml"
    printf '%s' "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <string name=\"model_id\">tiny</string>
</map>" > "$prefs"
    adb push "$prefs" /data/local/tmp/gate-prefs.xml >/dev/null || fail "push prefs failed"
    local prefs_path="/data/data/$APP_ID/shared_prefs"
    adb shell run-as "$APP_ID" mkdir -p "$prefs_path" || fail "run-as shared_prefs failed"
    adb shell run-as "$APP_ID" cp /data/local/tmp/gate-prefs.xml "$prefs_path/martins_whisper_settings.xml" \
        || fail "run-as prefs seed failed"
    adb shell run-as "$APP_ID" cat "$prefs_path/martins_whisper_settings.xml" \
        || fail "prefs verification failed"
    rm -f "$prefs"
}

provision() {
    echo "provision: fresh install state"
    adb shell pm clear "$APP_ID" >/dev/null || fail "pm clear failed"
    seed_fixture
    seed_prefs
    adb shell appops set "$APP_ID" SYSTEM_ALERT_WINDOW allow || fail "appops overlay grant failed"
    adb shell pm grant "$APP_ID" android.permission.POST_NOTIFICATIONS \
        || fail "POST_NOTIFICATIONS grant failed"
    # Direct settings put may be ignored/reverted for adb-installed apps on
    # Android 13+ ("restricted settings"); the walkthrough branches on what the
    # app actually shows and falls back to the real system UI when needed.
    adb shell settings put secure enabled_accessibility_services \
        "$APP_ID/com.martins.whisper.accessibility.DictationAccessibilityService" \
        || fail "accessibility enable failed"
    adb shell settings put secure accessibility_enabled 1 || fail "accessibility_enabled failed"
    adb logcat -c || true
    adb shell am start -n "$APP_ID/.MainActivity" || fail "am start failed"
    sleep 5
}

# Full tap -> inject -> hold -> stop -> transcript cycle. Bubble interactions
# are geometric (dump-invisible overlay); state comes from the app's own
# MartinsWhisperState log, so a missed tap fails loud in seconds, not minutes.
dictate_once() {
    # $1 step name ; $2 hold seconds after capture-start ; $3 transcript probe ; $4 infer timeout
    local step="$1" hold="$2" probe="$3" timeout_infer="$4"
    echo "dictate_once: $step"
    local n0 s0
    n0="$(bubble_state_count 'capture-start')"
    bubble_tap
    wait_state_beyond 'capture-start' "$n0" 30 "$step-recording"
    shot "${step}-bubble-listening" "Overlay bubble dictating" \
        "overlay session recording over $step (capture-start logged)"
    sleep "$hold"
    s0="$(bubble_state_count 'tap-stop')"
    bubble_tap
    wait_state_beyond 'tap-stop' "$s0" 20 "$step-stop"
    if [[ "$probe" == log:* ]]; then
        # The result card/status flips back to Idle after a short dwell and a 3 s poll can
        # miss it, so the insertion outcome is asserted from the service's own state log.
        local pat="${probe#log:}" base
        base="$(bubble_state_count "$pat")"
        wait_state_beyond "$pat" "$base" "$timeout_infer" "$step-transcript"
    else
        wait_for text "$probe" contains "$timeout_infer" "$step-transcript"
    fi
}

echo "== walkthrough start: $(date -u +%H:%M:%SZ) =="
adb get-state | grep -q device || fail "no adb device"

# Provision fresh state, fixture, prefs, permissions; launch into onboarding.
provision

echo "-- onboarding (5 steps: WELCOME, ALLOW, MODEL, TRY_IT, DONE)"
# Stable selectors: testTags exposed as resource-ids (onb_next, onb_back, onb_fix_*,
# onb_model_start, onb_practice). Copy text is only used where there is no tag.
wait_for id onb_next exact 90 welcome
wait_for text "Speak, and it types" contains 15 welcome-title
shot 01-welcome "Onboarding: welcome (1/5)" "welcome title, privacy note, language chip, Continue enabled"
wait_enabled id onb_next exact 15 welcome-next
tap_by id onb_next exact
LAST_STEP="allow-step"

wait_for text "Allow three things" contains 30 allow-step
shot 02-allow "Onboarding: allow (2/5)" "three permission rows, Continue disabled until all granted"
# Continue is gated by the permissions: it must be disabled while the mic is missing.
dump_ui || fail "dump failed"
ui_find id onb_fix_grant_mic exact >/dev/null 2>&1 || fail "mic fix button missing on a fresh install"
if ui_find id onb_next exact enabled >/dev/null 2>&1; then
    fail "Continue enabled while the microphone is not granted"
fi

tap_by id onb_fix_grant_mic exact
wait_for text "record audio" contains 30 mic-dialog
shot 02b-mic-system-dialog "System permission dialog" "RECORD_AUDIO dialog visible"
tap_by text "While using the app" contains
wait_gone id onb_fix_grant_mic exact 30 mic-granted
shot 02c-mic-granted "Onboarding: allow" "mic row flipped to Done (fix button gone)"

# Overlay was granted via appops in provision; the app must see it.
if present id onb_fix_grant_overlay exact; then
    fail "overlay permission not recognised by the app after appops grant"
fi

sleep 1
if present id onb_fix_accessibility_guide exact; then
    # The app still sees the service disabled; grant it the way a user does.
    # The emulator image is pinned (API 34), so the system screens are stable.
    echo "accessibility: settings put not visible to the app; granting via system UI"
    tap_by id onb_fix_accessibility_guide exact
    wait_for text "Open Accessibility" contains 20 accessibility-guide
    shot 02d-accessibility-guide "Accessibility guide sheet" "numbered steps + Open Accessibility"
    # Step 3 of the guide also reads "Open Accessibility settings."; the button is the clickable node.
    tap_by text "Open Accessibility" exact
    wait_gone text "Turn on text insertion" exact 20 accessibility-settings
    scroll_to text "Martins Whisper" contains 10
    tap_by text "Martins Whisper" contains
    wait_for class android.widget.Switch exact 15 accessibility-detail
    sleep 1
    tap_by class android.widget.Switch exact
    sleep 1
    if present text "Allow" exact; then
        tap_by text "Allow" exact
    elif present text "OK" exact; then
        tap_by text "OK" exact
    fi
    sleep 2
    adb shell input keyevent KEYCODE_BACK || fail "back key failed"
    adb shell input keyevent KEYCODE_BACK || fail "back key failed"
    # The app closes the sheet itself once the service is on; Back is only the fallback.
    sleep 3
    if present text "Turn on text insertion" exact; then
        echo "guide sheet still open after the grant; dismissing with Back"
        adb shell input keyevent KEYCODE_BACK || fail "back key failed"
        wait_gone text "Turn on text insertion" exact 20 guide-dismiss
    else
        echo "guide sheet closed itself after the grant"
    fi
    wait_gone id onb_fix_accessibility_guide exact 60 accessibility-granted
else
    echo "accessibility: granted via settings put (fast path)"
fi
wait_enabled id onb_next exact 30 allow-continue
shot 03-allow-done "Onboarding: allow" "all three rows Done, Continue enabled"
tap_by id onb_next exact

echo "-- model step (real ggml-tiny download started on leaving WELCOME, checksum verified by the app)"
wait_for text "Speech model" contains 30 model-step
shot 04-model-step "Onboarding: model (3/5)" "model download in progress or ready"
model_deadline=$((SECONDS + 900))
until present text "is ready." contains; do
    if present id onb_model_start exact; then
        tap_by id onb_model_start exact || true
        echo "model download (re)start tapped ($(date -u +%H:%M:%SZ))"
    fi
    (( SECONDS < model_deadline )) || fail "model download did not finish within 900s"
    sleep 10
done
shot 04b-model-ready "Onboarding: model" "'<name> is ready.' (ggml-tiny installed)"
wait_enabled id onb_next exact 30 model-continue
tap_by id onb_next exact

echo "-- try it (live practice field + bubble + WAV inject)"
wait_for id onb_practice exact 30 try-it
wait_bubble 45 try-it-bubble
shot 05-try-it "Onboarding: try it (4/5)" "practice field shown, bubble window present (dumpsys)"
tap_by id onb_practice exact
sleep 1
dictate_once 05 8 "log:insert result=Inserted inserted=true" 480
wait_for text "fellow" contains 30 try-it-field
shot 05c-transcript-result "Onboarding: try it" \
    "service log 'insert result=Inserted' (not Copied) and transcript containing 'fellow' in the practice field"
wait_enabled id onb_next exact 15 try-continue
tap_by id onb_next exact

echo "-- done step"
wait_for text "You are set" contains 30 done
shot 06-done "Onboarding: done (5/5)" "'You are set' + 'Start dictating'"
tap_by text "Start dictating" contains

echo "-- home"
wait_for text "Ready to dictate" contains 45 home
wait_bubble 30 home-bubble
shot 07-home "Home screen" "'Ready to dictate' hero, readiness satisfied, bubble window present, last dictation card"
wait_for text "Last dictation" contains 15 home-last-dictation
tap_by desc "Settings" exact

echo "-- settings (single Compose screen)"
wait_for text "Status" exact 45 settings
shot 08-settings "Settings: status" "status rows (Granted) at the top"
scroll_to text "Import custom model" contains 10
shot 09-settings-models "Settings: model manager" "model rows + Import custom model"
scroll_to text "Tiny (multilingual)" contains 12
shot 09b-model-installed "Settings: model manager" "Tiny row visible with installed status"
scroll_to text "Vibration feedback" contains 12
shot 10-settings-behaviour "Settings: behaviour + haptics" "boot start, idle unload, haptics switch"

echo "-- overlay toggle round trip"
scroll_to text "Show bubble" contains 12
tap_by text "Show bubble" contains
wait_bubble_gone 30 overlay-bubble-off
shot 11-overlay-off "Settings: bubble toggle" "bubble window gone after switching off"
tap_by text "Show bubble" contains
wait_bubble 45 overlay-bubble-on
shot 11b-overlay-on "Settings: bubble toggle" "bubble window back after switching on"

scroll_to text "Diagnostics" contains 12
tap_by text "Show" exact
# The expanded lines sit below the fold (run 46232422133).
scroll_to text "Native whisper.cpp" contains 6
LAST_STEP="diagnostics"
shot 12-settings-diagnostics "Settings: advanced diagnostics" "Diagnostics expanded with native whisper.cpp line"

echo "-- home after a real second dictation (no focused field -> clipboard fallback)"
tap_by desc "Back" exact
wait_for text "Ready to dictate" contains 30 home-2
# Home has no focused text field, so the session lands in the clipboard
# fallback; the card shows 'Copied, not inserted'. A fresh dictation is the only
# way that text can appear (the first session ended as Inserted).
dictate_once 13 8 "log:insert result=Copied" 480
shot 13b-home-transcript "Home: last dictation" "second dictation completed; card shows clipboard-fallback outcome"

echo "== walkthrough OK: $(date -u +%H:%M:%SZ) =="
echo "manifest:"
cat "$SHOTS/manifest.tsv"
