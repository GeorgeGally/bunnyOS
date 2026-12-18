#!/usr/bin/env bash
# Proves a Friend press learns that a parent switched voice on, without opening the Talk page.
#   tools/voice/e2e-voice-sync.sh [--serial emulator-5554] [--no-build]
# Builds a DEBUG apk under its own id (com.bunnyos.voicesync) against a local https mock BunnyTalk (tools/voice/mock-talk.mjs)
# that the debug build is allowed to trust for this build only (temporary files, restored afterwards). Synthetic tokens only.
set -uo pipefail
ADB="${ADB:-adb}"; SERIAL=""; BUILD=1
while [[ $# -gt 0 ]]; do case "$1" in --serial) SERIAL="$2"; shift;; --no-build) BUILD=0;; *) echo "unknown $1"; exit 2;; esac; shift; done
[[ -n "$SERIAL" ]] && ADB="$ADB -s $SERIAL"
PKG=com.bunnyos.voicesync; ACT="$PKG/com.bunnyos.MainActivity"; PORT=8443
ROOT="$(cd "$(dirname "$0")/../.." && pwd -P)"
OUT="${OUT:-$(mktemp -d "${TMPDIR:-/tmp}/bunnyos-voice-sync.XXXXXX")}"; fail=0
note() { echo "[sync] $*"; }; bad() { echo "[sync] FAIL: $*"; fail=1; }
cd "$ROOT" || exit 1
openssl req -x509 -newkey rsa:2048 -nodes -days 2 -subj /CN=localhost -addext subjectAltName=DNS:localhost -keyout "$OUT/k.pem" -out "$OUT/c.pem" 2> /dev/null
if [[ "$BUILD" == 1 ]]; then
  RAW=app/src/debug/res/raw; NET=app/src/debug/res/xml/bunny_pilot_network.xml
  mkdir -p "$RAW"; cp "$OUT/c.pem" "$RAW/mock_talk_ca.pem"
  cp "$NET" "$OUT/net.orig"
  sed -i.bak 's#</network-security-config>#<debug-overrides><trust-anchors><certificates src="@raw/mock_talk_ca"/></trust-anchors></debug-overrides></network-security-config>#' "$NET"; rm -f "$NET.bak"
  printf "allprojects { afterEvaluate { p -> if (p.plugins.hasPlugin('com.android.application')) p.android.buildTypes.debug.applicationIdSuffix = '.voicesync' } }\n" > "$OUT/init.gradle"
  ./gradlew -I "$OUT/init.gradle" :app:assembleDebug -q -PBUNNYTALK_ORIGIN=https://localhost:$PORT; rc=$?
  cp "$OUT/net.orig" "$NET"; rm -rf "$RAW"
  [[ $rc == 0 ]] || { echo "build failed"; exit 1; }
fi
$ADB install -r app/build/outputs/apk/debug/app-debug.apk > /dev/null || exit 1
$ADB reverse tcp:$PORT tcp:$PORT > /dev/null
node tools/voice/mock-talk.mjs --cert "$OUT/c.pem" --key "$OUT/k.pem" --token watch-token-0123456789abcdef --gateway-token mock-gateway-token-0123456789 --port $PORT > "$OUT/talk.log" 2>&1 &
TK=$!; trap 'kill $TK 2>/dev/null; $ADB reverse --remove tcp:$PORT > /dev/null 2>&1' EXIT; sleep 1
flip() { curl -sk "https://localhost:$PORT/__set?on=$1" > /dev/null; }
shot() { [[ "$($ADB shell dumpsys window | tr -d '\r' | grep -m1 mCurrentFocus)" == *"$PKG/"* ]] || { bad "focus is not $PKG"; return; }; $ADB exec-out screencap -p > "$OUT/$1.png"; note "screenshot $1.png"; }
flip 0; $ADB shell pm clear "$PKG" > /dev/null; $ADB shell pm grant "$PKG" android.permission.RECORD_AUDIO
$ADB shell input keyevent KEYCODE_WAKEUP
$ADB shell am start -W -n "$ACT" --ei page 0 --es talkid watch-id-1 --es talktoken watch-token-0123456789abcdef > /dev/null
sleep 3; note "parent turns voice ON on the phone"; flip 1
$ADB shell input swipe 227 227 227 227 1200; sleep 0.8; shot 01-checking; sleep 3; shot 02-after-first-press
$ADB logcat -d -s VoiceSession:D | tr -d '\r' | grep -c "state=LISTENING" | sed 's/^/[sync] LISTENING entries: /'
cp "$OUT/talk.log" "$OUT/talk.final.log"; note "server saw:"; sed 's/^/[sync]   /' "$OUT/talk.final.log"
[[ "$fail" == 0 ]] && note "DONE. Output in $OUT. Open the PNGs." || note "DONE with failures"
exit "$fail"
