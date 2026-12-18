#!/usr/bin/env bash
# Proves "find the watch" on an emulator: a parent's Ring makes the watch ring loudly (alarm stream at full volume, even
# with the alarm turned down and Do Not Disturb on), a tap stops it and reports "found", and a parent's Stop stops it.
# A parent's Locate, with the screen off, sends one position without sound, vibration or screen, and says so when not allowed.
#   tools/find/e2e-find.sh [--serial emulator-5554] [--no-build]
# Builds a DEBUG apk under its own id (com.bunnyos.findwatch) against a local https mock BunnyTalk
# (tools/find/mock-find-talk.mjs) that the debug build trusts for this build only (temporary files, restored afterwards).
# The debug FindDebugReceiver stands in for the FCM push. Synthetic token and location only.
set -uo pipefail
ADB="${ADB:-adb}"; SERIAL=""; BUILD=1
while [[ $# -gt 0 ]]; do case "$1" in --serial) SERIAL="$2"; shift;; --no-build) BUILD=0;; *) echo "unknown $1"; exit 2;; esac; shift; done
[[ -n "$SERIAL" ]] && ADB="$ADB -s $SERIAL"
PKG=com.bunnyos.findwatch; ACT="$PKG/com.bunnyos.MainActivity"; PORT=8447; TOKEN=watch-token-find-0123456789abcdef
ROOT="$(cd "$(dirname "$0")/../.." && pwd -P)"
OUT="${OUT:-$(mktemp -d "${TMPDIR:-/tmp}/bunnyos-find.XXXXXX")}"; mkdir -p "$OUT"; fail=0
note() { echo "[find] $*"; }; bad() { echo "[find] FAIL: $*"; fail=1; }
cd "$ROOT" || exit 1
# One throwaway localhost cert per machine, kept so a --no-build run still matches the apk built with it.
CERTS="${TMPDIR:-/tmp}/bunnyos-find-cert"; mkdir -p "$CERTS"
if [[ "$BUILD" == 1 || ! -s "$CERTS/c.pem" ]]; then
  [[ "$BUILD" == 1 ]] || { echo "no cert from an earlier build: run without --no-build"; exit 2; }
  openssl req -x509 -newkey rsa:2048 -nodes -days 2 -subj /CN=localhost -addext subjectAltName=DNS:localhost -keyout "$CERTS/k.pem" -out "$CERTS/c.pem" 2> /dev/null
fi
cp "$CERTS/c.pem" "$CERTS/k.pem" "$OUT/"
if [[ "$BUILD" == 1 ]]; then
  RAW=app/src/debug/res/raw; NET=app/src/debug/res/xml/bunny_pilot_network.xml
  mkdir -p "$RAW"; cp "$OUT/c.pem" "$RAW/mock_talk_ca.pem"; cp "$NET" "$OUT/net.orig"
  sed -i.bak 's#</network-security-config>#<debug-overrides><trust-anchors><certificates src="@raw/mock_talk_ca"/></trust-anchors></debug-overrides></network-security-config>#' "$NET"; rm -f "$NET.bak"
  printf "allprojects { afterEvaluate { p -> if (p.plugins.hasPlugin('com.android.application')) p.android.buildTypes.debug.applicationIdSuffix = '.findwatch' } }\n" > "$OUT/init.gradle"
  ./gradlew -I "$OUT/init.gradle" :app:assembleDebug -q -PBUNNYTALK_ORIGIN=https://localhost:$PORT; rc=$?
  cp "$OUT/net.orig" "$NET"; rm -rf "$RAW"
  [[ $rc == 0 ]] || { echo "build failed"; exit 1; }
fi
$ADB install -r app/build/outputs/apk/debug/app-debug.apk > /dev/null || exit 1
$ADB reverse tcp:$PORT tcp:$PORT > /dev/null
node tools/find/mock-find-talk.mjs --cert "$OUT/c.pem" --key "$OUT/k.pem" --token $TOKEN --port $PORT > "$OUT/talk.log" 2>&1 &
TK=$!
VOL0="$($ADB shell cmd media_session volume --stream 4 --get 2>/dev/null | tr -d '\r' | sed -n 's/.*volume is \([0-9]*\).*/\1/p')"
restore() { kill $TK 2>/dev/null; $ADB shell dumpsys battery reset > /dev/null 2>&1; $ADB shell cmd location set-location-enabled true > /dev/null 2>&1; $ADB reverse --remove tcp:$PORT > /dev/null 2>&1; $ADB shell cmd notification set_dnd off > /dev/null 2>&1; [[ -n "$VOL0" ]] && $ADB shell cmd audio set-volume 4 "$VOL0" > /dev/null 2>&1; }
trap restore EXIT; sleep 1
mock() { curl -sk "https://localhost:$PORT/$1"; }
# The emulator is shared: other runs may clear port forwards, so each push re-asserts ours first.
# A high-priority FCM message puts the app on the temporary power allowlist, which is what lets it start a foreground
# service from the background; the debug push gets the same allowlist so the watch need not be in front.
push() { $ADB reverse tcp:$PORT tcp:$PORT > /dev/null; $ADB shell cmd deviceidle tempwhitelist -d 10000 "$PKG" > /dev/null; $ADB shell am broadcast -n "$PKG/com.bunnyos.find.FindDebugReceiver" --es findId "$1" ${2:+--es findStop 1} > /dev/null; }
alarm_vol() { $ADB shell cmd media_session volume --stream 4 --get 2>/dev/null | tr -d '\r' | sed -n 's/.*volume is \([0-9]*\) in range \[0\.\.\([0-9]*\)\].*/\1\/\2/p'; }
alarm_playing() { $ADB shell dumpsys audio | tr -d '\r' | grep -E "usage=USAGE_ALARM" | grep -c "state:started"; }
focus() { $ADB shell dumpsys window | tr -d '\r' | grep -m1 mCurrentFocus; }
shot() { [[ "$(focus)" == *"$PKG/"* ]] || { bad "focus is not $PKG for $1: $(focus)"; return; }; $ADB exec-out screencap -p > "$OUT/$1.png"; note "screenshot $1.png"; }
reports() { mock __state | node -e 'let s="";process.stdin.on("data",d=>s+=d).on("end",()=>console.log(JSON.parse(s).reports.map(r=>r.state).join(",")))'; }

$ADB shell pm clear "$PKG" > /dev/null
for p in ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION POST_NOTIFICATIONS; do $ADB shell pm grant "$PKG" android.permission.$p 2>/dev/null; done
$ADB emu geo fix -0.1246 51.5012 > /dev/null 2>&1
$ADB shell input keyevent KEYCODE_WAKEUP
$ADB shell am start -W -n "$ACT" --es talkid watch-id-find-1 --es talktoken $TOKEN > /dev/null; sleep 3
# The watch is turned right down and Do Not Disturb is on, as on a child's watch at school.
$ADB shell cmd audio set-volume 4 1 > /dev/null; $ADB shell cmd notification set_dnd priority > /dev/null
note "before: alarm volume $(alarm_vol), DND $($ADB shell settings get global zen_mode | tr -d '\r')"
$ADB logcat -c; $ADB logcat -b crash -c; $ADB logcat -s BunnyFind:I > "$OUT/logcat.txt" 2>/dev/null &
LC=$!

note "1. parent taps Ring"
ID="$(mock __ring | sed -n 's/.*"id":"\([^"]*\)".*/\1/p')"; push "$ID"; sleep 4
V="$(alarm_vol)"; P="$(alarm_playing)"; note "ringing: alarm volume $V, alarm players started $P"
[[ "${V%/*}" == "${V#*/}" ]] || bad "alarm volume not at max ($V)"
[[ "$P" -ge 1 ]] || bad "no alarm-stream player started"
[[ "$(focus)" == *"FindRingActivity"* ]] || bad "ring screen not in front: $(focus)"
shot 01-ringing; sleep 6; note "reports so far: $(reports)"
[[ "$(reports)" == *ringing* ]] || bad "watch did not report ringing"
[[ "$(reports)" == *location* ]] || bad "watch did not report its location"
note "2. child taps the watch"
$ADB shell input tap 227 227; sleep 3
[[ "$(reports)" == *found* ]] || bad "tap did not report found"
[[ "$(alarm_playing)" -eq 0 ]] || bad "still playing after tap"
V="$(alarm_vol)"; note "after tap: alarm volume $V"; [[ "${V%/*}" == 1 ]] || bad "alarm volume not restored ($V)"
shot 02-after-tap

note "3. parent taps Ring, then Stop (no stop push: the watch's own check must catch it)"
ID="$(mock __ring | sed -n 's/.*"id":"\([^"]*\)".*/\1/p')"; push "$ID"; sleep 4
[[ "$(alarm_playing)" -ge 1 ]] || bad "second ring did not start"
mock __stop > /dev/null; sleep 6
[[ "$(alarm_playing)" -eq 0 ]] || bad "parent Stop did not stop the ring"
note "after parent stop: alarm volume $(alarm_vol), focus $(focus)"
shot 03-after-parent-stop

note "3b. parent taps Ring, then Stop with its stop push: the watch stops at once"
ID="$(mock __ring | sed -n 's/.*"id":"\([^"]*\)".*/\1/p')"; push "$ID"; sleep 4
[[ "$(alarm_playing)" -ge 1 ]] || bad "third ring did not start"
mock __stop > /dev/null; push "$ID" stop; sleep 1.5
[[ "$(alarm_playing)" -eq 0 ]] || bad "stop push did not stop the ring within 1.5 s"

note "4. a push for a ring the server does not have never rings"
push "11111111-2222-4333-8444-555555555555"; sleep 4
[[ "$(alarm_playing)" -eq 0 ]] || bad "rang for an unknown ring"

last_locate() { mock __state | node -e 'let s="";process.stdin.on("data",d=>s+=d).on("end",()=>{const r=JSON.parse(s).reports.filter(r=>r.kind==="locate").at(-1);console.log(r?[r.state,r.reason||"",r.location?"fix":""].join(","):"")})'; }
asleep() { local w; w="$($ADB shell "dumpsys power | grep mWakefulness=")"; [[ -n "$w" && "$w" != *Awake* ]]; }
buzzes() { $ADB shell dumpsys vibrator_manager 2>/dev/null | tr -d '\r' | grep -c "$PKG"; }
# Sleeps the watch, locates it, and watches the whole time that it stays dark and silent. $1 = seconds to wait at most.
quiet_locate() {
  $ADB shell input keyevent KEYCODE_HOME; sleep 1; $ADB shell input keyevent KEYCODE_SLEEP; sleep 3
  asleep || bad "the screen did not go off before the locate"
  local before id end; before="$(buzzes)"
  id="$(mock __locate | sed -n 's/.*"id":"\([^"]*\)".*/\1/p')"; push "$id"; end=$((SECONDS + $1))
  while ((SECONDS < end)); do
    asleep || { bad "the locate lit the screen"; break; }
    [[ "$(alarm_playing)" -eq 0 ]] || { bad "the locate made a sound"; break; }
    case "$(last_locate)" in location*|failed*) break;; esac; sleep 1
  done
  [[ "$(buzzes)" == "$before" ]] || bad "the locate vibrated"
  note "locate answered: $(last_locate)"
}
note "5. parent taps Locate, screen off, location allowed all the time"
$ADB shell dumpsys battery unplug > /dev/null # on the charger the charging screen keeps the watch awake
$ADB shell pm grant "$PKG" android.permission.ACCESS_BACKGROUND_LOCATION || bad "could not grant background location"
( for _ in 1 2 3 4 5; do $ADB emu geo fix -0.1246 51.5012 > /dev/null 2>&1; sleep 2; done ) & GEO=$!
quiet_locate 40; [[ "$(last_locate)" == location,,fix ]] || bad "no position from a quiet locate"
wait $GEO; sleep 2
[[ "$($ADB shell dumpsys activity services "$PKG")" != *FindRingService* ]] || bad "the service is still running after the locate"

note "6. location switched off on the watch"
$ADB shell cmd location set-location-enabled false > /dev/null; quiet_locate 15
[[ "$(last_locate)" == failed,off* ]] || bad "did not say that location is off"
$ADB shell cmd location set-location-enabled true > /dev/null

note "7. only allowed while in use: says so, does not crash"
$ADB shell pm revoke "$PKG" android.permission.ACCESS_BACKGROUND_LOCATION; sleep 1; quiet_locate 15
[[ "$(last_locate)" == failed,permission* ]] || bad "did not say that location is not allowed"
[[ "$($ADB logcat -d -b crash)" != *"$PKG"* ]] || bad "crashed"
$ADB shell input keyevent KEYCODE_WAKEUP

kill $LC 2>/dev/null; sed 's/^/[find]   /' "$OUT/logcat.txt"
note "server saw:"; sed 's/^/[find]   /' "$OUT/talk.log"
[[ "$fail" == 0 ]] && note "PASS. Output in $OUT" || note "DONE with failures. Output in $OUT"
exit "$fail"
