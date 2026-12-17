#!/usr/bin/env bash
# End-to-end Friend voice check on the Wear emulator. No microphone and no real keys in the repo.
#   tools/voice/e2e-emulator.sh [--no-build] [--apk path] [--serial emulator-5554] [--phrase "text"]
#       [--gateway-url URL --token-file FILE]      default: a local mock gateway through adb reverse
# Uses a DEBUG build installed under a separate id (default com.bunnyos.voicelab) so it never replaces the
# release build and never collides with other lanes. Debug builds read these hooks (MainActivity, VoiceDebugReceiver):
#   --es voiceurl URL --es voicetoken T   voice on for this run, memory only
#   --ez voiceoff true                    voice off, like a watch whose parent has not switched it on
#   broadcast to <pkg>/com.bunnyos.voice.VoiceDebugReceiver --es text "sentence"   typed instead of spoken
# Output (screenshots, logs) goes to $OUT, default a fresh folder under $TMPDIR. The token is never printed.
set -uo pipefail

ADB="${ADB:-adb}"; SERIAL="${SERIAL:-}"
SUFFIX="${VOICE_SUFFIX:-voicelab}"
PKG="com.bunnyos.$SUFFIX"
ACTIVITY="$PKG/com.bunnyos.MainActivity"
PORT="${PORT:-8789}"; SLOW_MS="${SLOW_MS:-5000}"
PHRASE="Tell me a story about a rabbit"
BUILD=1; APK=""; URL=""; TOKEN_FILE=""
ROOT="$(cd "$(dirname "$0")/../.." && pwd -P)"
OUT="${OUT:-$(mktemp -d "${TMPDIR:-/tmp}/bunnyos-voice-e2e.XXXXXX")}"
while [[ $# -gt 0 ]]; do case "$1" in
  --no-build) BUILD=0;; --apk) APK="$2"; shift;; --phrase) PHRASE="$2"; shift;; --serial) SERIAL="$2"; shift;;
  --gateway-url) URL="$2"; shift;; --token-file) TOKEN_FILE="$2"; shift;;
  *) echo "unknown argument $1"; exit 2;; esac; shift; done
[[ -n "$SERIAL" ]] && ADB="$ADB -s $SERIAL"

fail=0
note() { echo "[e2e] $*"; }
bad() { echo "[e2e] FAIL: $*"; fail=1; }
focus() { $ADB shell dumpsys window | tr -d '\r' | grep -m1 mCurrentFocus; }
need_focus() { # another lane may take the shared emulator: bring ours back once, never capture or tap another app
  local f; f="$(focus)"
  if [[ "$f" != *"$PKG/"* ]]; then $ADB shell am start -n "$ACTIVITY" > /dev/null; sleep 1; f="$(focus)"; fi
  [[ "$f" == *"$PKG/"* ]] || { bad "focus is not $PKG: ${f:-none}"; return 1; }
}
shot() { need_focus && $ADB exec-out screencap -p > "$OUT/$1.png" && note "screenshot $1.png"; }
start() { $ADB shell am start -W -n "$ACTIVITY" "$@" > /dev/null; }
SQ="'"
q() { local v="${1//$SQ/$SQ\\$SQ$SQ}"; printf "'%s'" "$v"; }   # one word for the device shell
typed() { $ADB shell "am broadcast -n $PKG/com.bunnyos.voice.VoiceDebugReceiver --es text $(q "$1")" > /dev/null; }

$ADB get-state > /dev/null 2>&1 || { echo "no device: start the emulator first"; exit 2; }
note "output in $OUT"

if [[ -z "$APK" ]]; then
  APK="$ROOT/app/build/outputs/apk/debug/app-debug.apk"
  if [[ "$BUILD" == 1 ]]; then
    init="$OUT/suffix.init.gradle"
    printf "allprojects { afterEvaluate { p -> if (p.plugins.hasPlugin('com.android.application')) p.android.buildTypes.debug.applicationIdSuffix = '.%s' } }\n" "$SUFFIX" > "$init"
    note "building debug as $PKG from $(git -C "$ROOT" rev-parse --short HEAD)"
    ( cd "$ROOT" && ./gradlew -I "$init" :app:assembleDebug -q ) || { echo "build failed"; exit 1; }
  fi
fi
[[ -f "$APK" ]] || { echo "no apk at $APK"; exit 1; }
$ADB install -r "$APK" > "$OUT/install.txt" 2>&1 && note "installed $PKG" || { cat "$OUT/install.txt"; exit 1; }
$ADB shell pm grant "$PKG" android.permission.RECORD_AUDIO 2>/dev/null

GW=""
if [[ -z "$URL" ]]; then
  printf '%s' "mock-token-for-e2e-0123456789" > "$OUT/token"; TOKEN_FILE="$OUT/token"
  node "$ROOT/tools/voice/mock-gateway.mjs" --port "$PORT" --token-file "$TOKEN_FILE" --delay-ms "$SLOW_MS" > "$OUT/gateway.log" 2>&1 &
  GW=$!; trap 'kill $GW 2>/dev/null; $ADB reverse --remove tcp:$PORT >/dev/null 2>&1' EXIT
  $ADB reverse "tcp:$PORT" "tcp:$PORT" > /dev/null
  URL="http://localhost:$PORT"; PHRASE="[slow] $PHRASE"; sleep 1
fi
[[ -r "$TOKEN_FILE" ]] || { echo "no token file"; exit 2; }
"$ROOT/tools/voice/check-gateway.sh" "$TOKEN_FILE" "${URL/localhost/127.0.0.1}" | tee "$OUT/gateway-check.txt" | sed 's/^/[e2e] /'
grep -q '^OK' "$OUT/gateway-check.txt" || { bad "gateway not healthy"; exit 1; }
TOKEN="$(head -n1 "$TOKEN_FILE" | tr -d '\r\n')"

$ADB logcat -c
$ADB shell am force-stop "$PKG"
$ADB shell input keyevent KEYCODE_WAKEUP; $ADB shell wm dismiss-keyguard 2>/dev/null
# 1. voice off (the default for a watch with no parent switch)
start --ei page 0 --ez voiceoff true
sleep 2.5; shot 01-voice-off
need_focus && $ADB shell input tap 227 227; sleep 1.2; shot 01b-voice-off-after-tap
# 2. voice on, gateway set; tap the Friend: listening
start --ei page 0 --es voiceurl "$URL" --es voicetoken "$TOKEN"
sleep 1.5; shot 02-voice-on
# a tap starts the real recognizer, which the emulator does not have, so the listening face is held by the debug receiver
$ADB shell am broadcast -n "$PKG/com.bunnyos.voice.VoiceDebugReceiver" --el listenms 4000 > /dev/null
sleep 1; shot 03-listening; sleep 3.5
# 3. a typed sentence stands in for speech: thinking, then speaking with the mouth moving
typed "$PHRASE"
# frames are named after the session state logged at that moment, so each state can be picked out by name
last="" ; n=0; end=$(( $(date +%s) + 14 ))
while [[ $(date +%s) -lt $end ]]; do
  n=$((n+1)); st="$($ADB logcat -d -s VoiceSession:D | tr -d '\r' | sed -n 's/.*state=\([A-Z]*\).*/\1/p' | tail -1)"
  shot "04-frame-$(printf %02d "$n")-${st:-NONE}"
  [[ "$st" == IDLE && "$n" -gt 6 ]] && break
done
sleep 1; shot 06-after

$ADB logcat -d -v time > "$OUT/logcat-full.txt"
grep -E "VoiceSession|TtsSpeaker|GatewayClient" "$OUT/logcat-full.txt" | grep -v "offline voices" > "$OUT/voice-timeline.txt"
note "state timeline:"; grep "state=" "$OUT/voice-timeline.txt" | sed 's/^/[e2e]   /'
for st in LISTENING THINKING SPEAKING; do grep -q "state=$st" "$OUT/voice-timeline.txt" || bad "never reached $st"; done
grep -E "AndroidRuntime|FATAL EXCEPTION|ANR in|Process: $PKG" "$OUT/logcat-full.txt" > "$OUT/logcat-errors.txt"
if [[ -s "$OUT/logcat-errors.txt" ]]; then bad "logcat has errors, see $OUT/logcat-errors.txt"; head -5 "$OUT/logcat-errors.txt"; else note "logcat clean"; fi
[[ -n "$($ADB shell pidof "$PKG" | tr -d '\r')" ]] || bad "app is not running at the end (crash?)"
[[ -n "$GW" ]] && { grep -c 'POST /v1/talk 200' "$OUT/gateway.log" | sed 's/^/[e2e] talk calls the mock saw (health check counts one): /'; }
[[ "$fail" == 0 ]] && note "PASS. Open the PNGs and confirm each state by eye." || note "DONE with failures"
exit "$fail"
