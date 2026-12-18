#!/usr/bin/env bash
# Proves on the emulator that (1) a tap on the Friend never reaches the voice and (2) a BunnyTalk 401 is a lost pairing:
# the Friend asks to be paired again, a hold opens BunnyTalk's code screen, and after pairing the Friend listens again.
#   tools/voice/e2e-voice-401.sh [--serial emulator-5554] [--no-build]
# Builds a DEBUG apk under its own id (com.bunnyos.voice401) against the local https mock BunnyTalk (tools/voice/mock-talk.mjs),
# trusted by this build only (temporary files, restored afterwards). Synthetic tokens and a synthetic code only.
set -uo pipefail
ADB="${ADB:-adb}"; SERIAL=""; BUILD=1
while [[ $# -gt 0 ]]; do case "$1" in --serial) SERIAL="$2"; shift;; --no-build) BUILD=0;; *) echo "unknown $1"; exit 2;; esac; shift; done
[[ -n "$SERIAL" ]] && ADB="$ADB -s $SERIAL"
PKG=com.bunnyos.voice401; ACT="$PKG/com.bunnyos.MainActivity"; PORT=8443
ROOT="$(cd "$(dirname "$0")/../.." && pwd -P)"
OUT="${OUT:-$(mktemp -d "${TMPDIR:-/tmp}/bunnyos-voice-401.XXXXXX")}"; fail=0
note() { echo "[401] $*"; }; bad() { echo "[401] FAIL: $*"; fail=1; }
cd "$ROOT" || exit 1
# --no-build reuses the certificate the installed build trusts: run it with the same OUT as the build
[[ "$BUILD" == 0 && -f "$OUT/c.pem" ]] || openssl req -x509 -newkey rsa:2048 -nodes -days 2 -subj /CN=localhost -addext subjectAltName=DNS:localhost -keyout "$OUT/k.pem" -out "$OUT/c.pem" 2> /dev/null
if [[ "$BUILD" == 1 ]]; then
  RAW=app/src/debug/res/raw; NET=app/src/debug/res/xml/bunny_pilot_network.xml
  mkdir -p "$RAW"; cp "$OUT/c.pem" "$RAW/mock_talk_ca.pem"
  cp "$NET" "$OUT/net.orig"
  sed -i.bak 's#</network-security-config>#<debug-overrides><trust-anchors><certificates src="@raw/mock_talk_ca"/></trust-anchors></debug-overrides></network-security-config>#' "$NET"; rm -f "$NET.bak"
  printf "allprojects { afterEvaluate { p -> if (p.plugins.hasPlugin('com.android.application')) p.android.buildTypes.debug.applicationIdSuffix = '.voice401' } }\n" > "$OUT/init.gradle"
  ./gradlew -I "$OUT/init.gradle" :app:assembleDebug -q -PBUNNYTALK_ORIGIN=https://localhost:$PORT; rc=$?
  cp "$OUT/net.orig" "$NET"; rm -rf "$RAW"
  [[ $rc == 0 ]] || { echo "build failed"; exit 1; }
fi
$ADB install -r app/build/outputs/apk/debug/app-debug.apk > /dev/null || exit 1
$ADB reverse tcp:$PORT tcp:$PORT > /dev/null
node tools/voice/mock-talk.mjs --cert "$OUT/c.pem" --key "$OUT/k.pem" --token watch-token-0123456789abcdef --gateway-token mock-gateway-token-0123456789 --port $PORT > "$OUT/talk.log" 2>&1 &
TK=$!; trap 'kill $TK 2>/dev/null; $ADB reverse --remove tcp:$PORT > /dev/null 2>&1' EXIT; sleep 1
mock() { curl -sk "https://localhost:$PORT/$1" > /dev/null; }
shot() { [[ "$($ADB shell dumpsys window | tr -d '\r' | grep -m1 mCurrentFocus)" == *"$PKG/"* ]] || { bad "focus is not $PKG"; return; }; $ADB exec-out screencap -p > "$OUT/$1.png"; note "screenshot $1.png"; }
states() { $ADB logcat -d -s VoiceSession:D | tr -d '\r' | grep -cE "state=(LISTENING|THINKING|SPEAKING)"; }
hold() { $ADB shell "input motionevent DOWN 227 227; sleep 1.5; input motionevent UP 227 227"; }
start() { $ADB shell am start -W -n "$ACT" --ei page 0 "$@" > /dev/null; }

mock "__set?on=1"; $ADB shell pm clear "$PKG" > /dev/null; $ADB shell pm grant "$PKG" android.permission.RECORD_AUDIO
$ADB shell input keyevent KEYCODE_WAKEUP
start --es talkid 22222222-2222-4222-8222-222222222222 --es talktoken watch-token-0123456789abcdef
sleep 4

note "1. a tap: no voice state change, same as swiping up (the dress-up editor opens)"
start; sleep 2; $ADB logcat -c; $ADB shell input tap 227 227; sleep 2
[[ "$(states)" == 0 ]] && note "tap: no listening, thinking or speaking" || bad "a tap reached the voice"
shot 01-after-tap
$ADB shell am force-stop "$PKG"; start; sleep 4

note "2. a hold talks while paired"
start; sleep 2; $ADB logcat -c; hold; sleep 1
[[ "$(states)" -ge 1 ]] && note "hold reached the voice (greeting or listening)" || bad "hold did not reach the voice"
sleep 2

note "3. BunnyTalk forgets the watch: the next check gets 401"
mock __revoke; $ADB shell am force-stop "$PKG"; start; sleep 5
shot 02-after-401
$ADB logcat -c; hold; sleep 1
[[ "$(states)" == 0 ]] && note "no voice after 401" || bad "talked with a rejected credential"
shot 03-pair-again-line; sleep 6
shot 04-code-screen

note "4. the parent enters the code; the Friend listens again"
mock __authorize; sleep 6
start; sleep 4
$ADB logcat -c; hold; sleep 1
[[ "$(states)" -ge 1 ]] && note "hold reaches the voice after pairing again" || bad "hold did not reach the voice after pairing again"
shot 05-listening-after-pairing

cp "$OUT/talk.log" "$OUT/talk.final.log"; note "server saw:"; sed 's/^/[401]   /' "$OUT/talk.final.log"
[[ "$fail" == 0 ]] && note "DONE. Output in $OUT. Open the PNGs." || note "DONE with failures"
exit "$fail"
