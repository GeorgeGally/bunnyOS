#!/usr/bin/env bash
# End-to-end Friend voice check on the Wear emulator, no real audio and no real keys.
#   tools/voice/e2e-emulator.sh [--no-build] [--apk path] [--phrase "text"] [--serial emulator-5554]
# Steps: build and install the release build (over com.bunnyos), start the mock gateway, point the app at
# it through 10.0.2.2, inject one typed sentence, take screenshots at listening, thinking and speaking,
# check logcat for errors, write everything to $OUT (default: a fresh folder under $TMPDIR).
#
# ADJUST HERE: the debug intent extras below are ASSUMED. The debug text-injection (worker 1, "typed-text
# debug injection path"), speak-typed-text (worker 2) and VoiceSettings (worker 4) had not landed when
# this was written. Read `git grep -n 'hasExtra\|getStringExtra' app/src/main/java/com/bunnyos/MainActivity.kt`
# on main and change the names, or override from the environment, e.g. VOICE_EXTRA_TEXT=say.
set -uo pipefail

ADB="${ADB:-adb}"
SERIAL="${SERIAL:-}"
ACTIVITY="${VOICE_ACTIVITY:-com.bunnyos/.MainActivity}"
PKG="${ACTIVITY%%/*}"
EXTRA_TEXT="${VOICE_EXTRA_TEXT:-voicetext}"       # --es <name> "typed child sentence"   (ASSUMED)
EXTRA_URL="${VOICE_EXTRA_URL:-voiceurl}"          # --es <name> gateway base url         (ASSUMED)
EXTRA_TOKEN="${VOICE_EXTRA_TOKEN:-voicetoken}"    # --es <name> bearer token             (ASSUMED)
EXTRA_PAGE="${VOICE_EXTRA_PAGE:-page}"            # existing: --ei page 0 opens the face page
PORT="${PORT:-8789}"
TOKEN="${VOICE_TOKEN:-mock-token}"
SLOW_MS="${SLOW_MS:-5000}"
PHRASE="Tell me a story about a rabbit"
BUILD=1; APK=""
ROOT="$(cd "$(dirname "$0")/../.." && pwd -P)"
OUT="${OUT:-$(mktemp -d "${TMPDIR:-/tmp}/bunnyos-voice-e2e.XXXXXX")}"

while [[ $# -gt 0 ]]; do case "$1" in
  --no-build) BUILD=0;; --apk) APK="$2"; shift;; --phrase) PHRASE="$2"; shift;; --serial) SERIAL="$2"; shift;;
  *) echo "unknown argument $1"; exit 2;; esac; shift; done
[[ -n "$SERIAL" ]] && ADB="$ADB -s $SERIAL"

fail=0
note() { echo "[e2e] $*"; }
bad() { echo "[e2e] FAIL: $*"; fail=1; }
focus() { $ADB shell dumpsys window | tr -d '\r' | grep -m1 mCurrentFocus; }
need_focus() { # never capture or inject into another lane's app
  local f; f="$(focus)"
  [[ "$f" == *"$PKG/"* ]] || { bad "focus is not $PKG: ${f:-none}"; return 1; }
}
shot() { need_focus && $ADB exec-out screencap -p > "$OUT/$1.png" && note "screenshot $OUT/$1.png"; }
start() { $ADB shell am start -W -n "$ACTIVITY" "$@" > /dev/null; }

$ADB get-state > /dev/null 2>&1 || { echo "no device: start the emulator first"; exit 2; }
note "output in $OUT"

if [[ -z "$APK" ]]; then
  APK="$ROOT/app/build/outputs/apk/release/app-release.apk"
  if [[ "$BUILD" == 1 ]]; then
    note "building release from $(git -C "$ROOT" rev-parse --short HEAD)"
    ( cd "$ROOT" && ./gradlew :app:assembleRelease -q ) || { echo "build failed"; exit 1; }
  fi
fi
[[ -f "$APK" ]] || { echo "no apk at $APK"; exit 1; }
$ADB install -r "$APK" > "$OUT/install.txt" 2>&1 && note "installed $APK" || { cat "$OUT/install.txt"; exit 1; }

printf '%s' "$TOKEN" > "$OUT/token"
node "$ROOT/tools/voice/mock-gateway.mjs" --port "$PORT" --token-file "$OUT/token" --delay-ms "$SLOW_MS" > "$OUT/gateway.log" 2>&1 &
GW=$!; trap 'kill $GW 2>/dev/null' EXIT
sleep 1
"$ROOT/tools/voice/check-gateway.sh" "$OUT/token" "http://127.0.0.1:$PORT" | tee "$OUT/gateway-check.txt" | sed 's/^/[e2e] /'
grep -q '^OK' "$OUT/gateway-check.txt" || { bad "mock gateway not healthy"; exit 1; }

$ADB logcat -c
$ADB shell am force-stop "$PKG"
$ADB shell input keyevent KEYCODE_WAKEUP; $ADB shell wm dismiss-keyguard 2>/dev/null
# 1. configure the gateway and open the face page; listening state is the idle talk affordance
start --ei "$EXTRA_PAGE" 0 --es "$EXTRA_URL" "http://10.0.2.2:$PORT" --es "$EXTRA_TOKEN" "$TOKEN"
sleep 2; shot 01-listening
# 2. inject one typed sentence. The [slow] tag holds the reply for $SLOW_MS ms so thinking is capturable.
start --ei "$EXTRA_PAGE" 0 --es "$EXTRA_TEXT" "[slow] $PHRASE"
sleep 1.5; shot 02-thinking
sleep $(( SLOW_MS / 1000 + 1 ))
shot 03-speaking
sleep 3; shot 04-after

curl_ok="$(grep -c 'POST /v1/talk 200' "$OUT/gateway.log")"
[[ "$curl_ok" -ge 2 ]] || bad "gateway saw no talk request from the app (expected after the health check); injection extras may need adjusting"
$ADB logcat -d -v time > "$OUT/logcat-full.txt"
pid="$($ADB shell pidof "$PKG" | tr -d '\r')"
grep -E "AndroidRuntime|FATAL EXCEPTION|ANR in|Process: $PKG|E/(Voice|Gateway|Friend|Speak)" "$OUT/logcat-full.txt" > "$OUT/logcat-errors.txt"
if [[ -s "$OUT/logcat-errors.txt" ]]; then bad "logcat has errors, see $OUT/logcat-errors.txt"; head -5 "$OUT/logcat-errors.txt"; else note "logcat clean"; fi
[[ -n "$pid" ]] || bad "app is not running at the end (crash?)"

[[ "$fail" == 0 ]] && note "PASS. View the four PNGs and confirm listening, thinking, speaking by eye." || note "DONE with failures"
exit "$fail"
