#!/usr/bin/env bash
# Proves location tracking on an emulator against the real family server (in memory, on this machine):
# off by default; a parent's switch starts it and tells the child; positions are recorded with the screen off and with no network,
# and arrive once there is one; off the wrist and under 10% battery nothing is recorded; without the permission the parent is told;
# off stops it and deletes what waited.
#   tools/track/e2e-track.sh --serial emulator-5554 [--no-build]
# Builds a DEBUG apk under its own id (com.bunnyos.tracklab), as tools/find/e2e-find.sh does. The network is cut for this app
# only, so others on a shared emulator keep theirs. Invented positions only. An emulator lacks the wrist and motion sensors:
# TrackDebugReceiver stands in for them, and for the push.
set -uo pipefail
SERIAL=""; BUILD=1
while [[ $# -gt 0 ]]; do case "$1" in --serial) SERIAL="$2"; shift;; --no-build) BUILD=0;; *) echo "unknown $1"; exit 2;; esac; shift; done
[[ "$SERIAL" == emulator-* ]] || { echo "--serial emulator-NNNN required: never run this on a real watch"; exit 2; }
ADB="${ADB:-adb} -s $SERIAL"; PKG=com.bunnyos.tracklab; ACT="$PKG/com.bunnyos.MainActivity"; PORT=8449
ROOT="$(cd "$(dirname "$0")/../.." && pwd -P)"; OUT="${OUT:-$(mktemp -d "${TMPDIR:-/tmp}/bunnyos-track.XXXXXX")}"; mkdir -p "$OUT"; fail=0
note() { echo "[track] $*"; }; bad() { echo "[track] FAIL: $*"; fail=1; }
CERTS="${TMPDIR:-/tmp}/bunnyos-track-cert"; mkdir -p "$CERTS"
if [[ "$BUILD" == 1 ]]; then
  openssl req -x509 -newkey rsa:2048 -nodes -days 2 -subj /CN=localhost -addext subjectAltName=DNS:localhost -keyout "$CERTS/k.pem" -out "$CERTS/c.pem" 2> /dev/null
  RAW="$ROOT/app/src/debug/res/raw"; NET="$ROOT/app/src/debug/res/xml/bunny_pilot_network.xml"
  mkdir -p "$RAW"; cp "$CERTS/c.pem" "$RAW/mock_talk_ca.pem"; cp "$NET" "$CERTS/net.orig"
  sed -i.bak 's#</network-security-config>#<debug-overrides><trust-anchors><certificates src="@raw/mock_talk_ca"/></trust-anchors></debug-overrides></network-security-config>#' "$NET"; rm -f "$NET.bak"
  printf "allprojects { afterEvaluate { p -> if (p.plugins.hasPlugin('com.android.application')) p.android.buildTypes.debug.applicationIdSuffix = '.tracklab' } }\n" > "$CERTS/init.gradle"
  (cd "$ROOT" && ./gradlew -I "$CERTS/init.gradle" :app:assembleDebug -q -PBUNNYTALK_ORIGIN=https://localhost:$PORT); rc=$?
  cp "$CERTS/net.orig" "$NET"; rm -f "$RAW/mock_talk_ca.pem"; rmdir "$RAW" 2> /dev/null
  [[ $rc == 0 ]] || { echo "build failed"; exit 1; }
  cp "$ROOT/app/build/outputs/apk/debug/app-debug.apk" "$CERTS/app.apk"
fi
$ADB install -r "$CERTS/app.apk" > /dev/null || exit 1
node "$ROOT/tools/track/track-server.mjs" --cert "$CERTS/c.pem" --key "$CERTS/k.pem" --port $PORT > "$OUT/watch.json" 2> "$OUT/server.log" & SRV=$!
network() { $ADB shell cmd connectivity set-chain3-enabled true > /dev/null; $ADB shell cmd connectivity set-package-networking-enabled "$1" "$PKG" > /dev/null; }
restore() { kill $SRV 2> /dev/null; network true; $ADB shell cmd connectivity set-chain3-enabled false > /dev/null; $ADB shell dumpsys battery reset > /dev/null; $ADB shell am force-stop "$PKG"; $ADB reverse --remove tcp:$PORT > /dev/null 2>&1; rm -f "$OUT/watch.json"; }
trap restore EXIT
for _ in $(seq 30); do [[ -s "$OUT/watch.json" ]] && break; sleep .2; done
field() { node -e 'let s="";process.stdin.on("data",d=>s+=d).on("end",()=>{const j=JSON.parse(s);console.log(eval(process.argv[1]))})' "$1"; }
ask() { curl -sk "https://localhost:$PORT/$1"; }
state() { ask __state | field "$1"; }
# Waits up to $3 s until the expression $1 about /__state is true.
until_() { local i; for ((i = 0; i < $3 * 2; i++)); do [[ "$(state "$1")" == true ]] && { note "ok: $2"; return 0; }; sleep .5; done; bad "$2 ($(state 'JSON.stringify({...j,points:j.points.map(p=>p.lat)})'))"; return 1; }
dbg() { $ADB reverse tcp:$PORT tcp:$PORT > /dev/null; $ADB shell cmd deviceidle tempwhitelist -d 10000 "$PKG" > /dev/null; $ADB shell am broadcast -n "$PKG/com.bunnyos.track.TrackDebugReceiver" "$@" > /dev/null; }
place() { $ADB emu geo fix "$1" "$2" > /dev/null; sleep 1; }
service() { $ADB shell dumpsys activity services "$PKG" | grep -c "ServiceRecord.*TrackService"; }
shot() { $ADB shell dumpsys window | grep -m1 mCurrentFocus | grep -q "$PKG/" || { note "not in front, no screenshot $1"; return; }; $ADB exec-out "screencap -p 2> /dev/null" > "$OUT/$1.png"; }
# Taps the first thing on screen whose whole text is one of $1 (a|b).
tap() {
  local i xy; for i in 1 2 3 4; do
    $ADB shell "uiautomator dump /sdcard/track-ui.xml > /dev/null 2>&1; cat /sdcard/track-ui.xml; rm -f /sdcard/track-ui.xml" > "$OUT/ui.xml"
    xy=$(node -e 'const s=require("fs").readFileSync(process.argv[1],"utf8"),m=new RegExp("text=\"(?:"+process.argv[2]+")\"[^>]*?bounds=\"\\[(\\d+),(\\d+)\\]\\[(\\d+),(\\d+)\\]","i").exec(s);if(m)console.log((+m[1]+ +m[3])/2|0,(+m[2]+ +m[4])/2|0)' "$OUT/ui.xml" "$1")
    [[ -n "$xy" ]] && { $ADB shell input tap $xy; return 0; }; sleep 1
  done; return 1; }
grant() { for p in "$@"; do $ADB shell pm grant "$PKG" android.permission.$p; done; }

$ADB shell pm clear "$PKG" > /dev/null; grant POST_NOTIFICATIONS
$ADB reverse tcp:$PORT tcp:$PORT > /dev/null; network true; place -40 10; $ADB logcat -c
$ADB shell input keyevent KEYCODE_WAKEUP
$ADB shell am start -W -n "$ACT" --es talkid "$(field j.id < "$OUT/watch.json")" --es talktoken "$(field j.token < "$OUT/watch.json")" > /dev/null; sleep 2

note "1. off by default"
dbg --ez push true; sleep 2; [[ "$(service)" == 0 ]] && note "ok: no service" || bad "tracking runs although no parent switched it on"
shot 01-off
note "2. switched on, permission missing"
ask __on > /dev/null; dbg --ez push true; until_ 'j.state==="permission"' "the parent is told the watch may not" 8
[[ "$(service)" == 0 ]] || bad "service without permission"; shot 02-ask
note "3. allowed: it starts, records, and the child is told"
tap 'Allow' || bad "no Allow on the watch"; sleep 2
tap '(?:Only )?while using (?:the )?app' || bad "Android did not ask for location"; sleep 2
tap '(?:Allow )?all the time' || bad "Android did not offer all the time"; sleep 1.5
$ADB shell dumpsys package "$PKG" | grep -q "ACCESS_BACKGROUND_LOCATION: granted=true" && note "ok: allowed all the time, through Android's own pages" || { bad "not allowed"; grant ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION ACCESS_BACKGROUND_LOCATION; }
$ADB shell am start -W -n "$ACT" > /dev/null; place -40 10; place -40 10; until_ 'j.points.length>=1' "first position arrived" 45
$ADB shell dumpsys activity services "$PKG" | grep -q "isForeground=true.*types=0x00000008\|foregroundServiceType=8\|types=00000008" && note "ok: foreground service of type location" || note "service: $($ADB shell dumpsys activity services "$PKG" | grep -m1 -i foreground)"
sleep 1; shot 03-told; W=$($ADB shell wm size | sed -n 's/.*: \([0-9]*\)x.*/\1/p'); $ADB shell input tap $((W / 2)) $((W * 79 / 100)); sleep 1.5; shot 04-sign
# Android answers a second request within 30 s with the same fix, so the looks are further apart.
note "4. screen off and no network: positions wait on the watch"
$ADB shell input keyevent KEYCODE_SLEEP; network false; N=$(state j.points.length)
for i in 1 2; do
  sleep 31; dbg --ez moved true --ez look true
  # The emulator passes a position on only while the GPS is listening.
  for _ in $(seq 15); do place -40 "10.0$i"; [[ "$($ADB logcat -d -s BunnyTrack:I | grep -c recorded)" -gt "$((N + i - 1))" ]] && break; done
done
R=$($ADB logcat -d -s BunnyTrack:I | grep -c recorded); [[ "$R" -ge $((N + 2)) ]] && note "ok: recorded $R, with the network cut" || bad "recorded only $R"
[[ "$(state j.points.length)" == "$N" ]] && note "ok: the server still has $N" || bad "positions arrived without a network"
[[ "$($ADB shell "run-as $PKG ls no_backup/bunnytalk" | grep -c track-queue)" -ge 1 ]] && note "ok: queue file on the watch" || bad "no queue file"
note "5. the network is back: they arrive, with the times they were recorded"
network true; until_ "j.points.length>=$((N + 2))&&j.points.slice(-2).map(p=>p.lat.toFixed(2)).join()==='10.01,10.02'" "the trail arrived in order" 30
note "6. off the wrist and still; then a low battery"
N=$(state j.points.length); dbg --ez worn false; $ADB shell dumpsys battery unplug; $ADB shell dumpsys battery set level 8; sleep 1
dbg --ez look true; until_ 'j.state==="low_battery"&&j.battery===8' "under 10%: nothing recorded, the parent is told" 10
[[ "$(state j.points.length)" == "$N" ]] || bad "recorded under 10%"; $ADB shell dumpsys battery reset
note "7. off: it stops and the queue is gone"
ask __off > /dev/null; dbg --ez push true; for _ in $(seq 16); do [[ "$(service)" == 0 ]] && break; sleep .5; done
[[ "$(service)" == 0 ]] && note "ok: stopped" || bad "still running"
[[ "$($ADB shell "run-as $PKG ls no_backup/bunnytalk" | grep -c track-queue)" == 0 ]] && note "ok: queue deleted" || bad "queue still there"
[[ "$($ADB shell dumpsys alarm | grep -c "$PKG.*TICK\|com.bunnyos.track.TICK.*$PKG")" == 0 ]] || note "alarm history mentions TICK"
$ADB logcat -d -s BunnyTrack:I > "$OUT/logcat.txt"
grep -qE "10\.0|-40" "$OUT/logcat.txt" "$OUT/server.log" && bad "a position in a log" || note "ok: no position in the watch or server log"
$ADB logcat -b crash -d | grep -q "$PKG" && bad "crash: see logcat -b crash"
[[ $fail == 0 ]] && note "PASS ($OUT)" || note "FAILED ($OUT)"; exit $fail
