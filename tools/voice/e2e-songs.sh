#!/usr/bin/env bash
# Asks the Friend for music on the Wear emulator and checks what really plays (the app's media session), not just the page.
#   tools/voice/e2e-songs.sh [--serial emulator-5554] [--no-build] [--out DIR]
# Debug build under its own id (com.bunnyos.songlab), mock gateway, three beeping songs with invented names made by ffmpeg
# and pushed with adb. No real music. Takes about a minute.
set -uo pipefail
ADB="${ADB:-adb}"; BUILD=1; SERIAL=""; PKG=com.bunnyos.songlab; ACT="$PKG/com.bunnyos.MainActivity"; PORT="${PORT:-8797}"
ROOT="$(cd "$(dirname "$0")/../.." && pwd -P)"; OUT="${OUT:-$(mktemp -d "${TMPDIR:-/tmp}/bunnyos-songs.XXXXXX")}"; fail=0
while [[ $# -gt 0 ]]; do case "$1" in --serial) SERIAL="$2"; shift;; --no-build) BUILD=0;; --out) OUT="$2"; shift;; *) echo "unknown $1"; exit 2;; esac; shift; done
[[ -n "$SERIAL" ]] && ADB="$ADB -s $SERIAL"; mkdir -p "$OUT"; MUSIC="/sdcard/Android/data/$PKG/files/Music"
if [[ "$BUILD" == 1 ]]; then
  printf "allprojects { afterEvaluate { p -> if (p.plugins.hasPlugin('com.android.application')) p.android.buildTypes.debug.applicationIdSuffix = '.songlab' } }\n" > "$OUT/init.gradle"
  ( cd "$ROOT" && ./gradlew -I "$OUT/init.gradle" :app:assembleDebug -q ) || { echo "build failed"; exit 1; }
fi
$ADB install -r "$ROOT/app/build/outputs/apk/debug/app-debug.apk" > /dev/null || exit 1
node "$ROOT/tools/voice/mock-gateway.mjs" --token mock-token --port "$PORT" > "$OUT/gateway.log" 2>&1 & GW=$!
trap 'kill $GW 2>/dev/null; $ADB shell am force-stop $PKG' EXIT
$ADB shell pm clear "$PKG" > /dev/null; $ADB shell pm grant "$PKG" android.permission.RECORD_AUDIO
$ADB shell input keyevent KEYCODE_WAKEUP
home() { $ADB shell am start -W -n "$ACT" --ei page 0 --es voiceurl "http://10.0.2.2:$PORT" --es voicetoken mock-token > /dev/null; sleep 0.6; }
# "PLAYING Title" of this app's music session ($1: "my music" or "demo")
music() { $ADB shell dumpsys media_session | tr -d '\r' | awk -v p="bunnyOS $1 $PKG/" 'index($0,p){on=1} on&&/state=PlaybackState/{match($0,/state=[A-Z]+\([0-9]\)/); s=substr($0,RSTART+6,RLENGTH-9)} on&&/description=/{sub(/.*description=/,""); sub(/, .*/,""); print s, $0; exit}'; }
voice() { $ADB logcat -d -s VoiceSession:D | tr -d '\r' | grep 'state=' | tail -1 | sed 's/.*state=//'; }
say() { # sentence, session, expected "STATE Title" after she has spoken, expected page (or -)
  local during="" got page st; home; $ADB logcat -c
  for _ in 1 2 3; do $ADB shell "am broadcast -n $PKG/com.bunnyos.voice.VoiceDebugReceiver --es text '$1'" > /dev/null; sleep 0.5; $ADB logcat -d -s VoiceSession:D | grep -q LISTENING && break; done
  for _ in $(seq 40); do st="$(voice)"; [[ "$st" == IDLE ]] && break; [[ "$st" == SPEAKING ]] && { got="$(music "$2")"; [[ "$(voice)" == SPEAKING ]] && during="$got"; }; sleep 0.2; done
  for _ in 1 2 3 4 5 6; do sleep 0.3; got="$(music "$2")"; [[ "$got" == $3 ]] && break; done; sleep 0.5; got="$(music "$2")"
  page="$($ADB logcat -d -s bunnyOS.nav | tr -d '\r' | grep -oE 'page [a-z-]+' | tail -1 | cut -d' ' -f2)"
  local ok=ok; [[ "$got" == $3 ]] || ok=FAIL; [[ "$4" == "${page:--}" || "$4" == any ]] || ok=FAIL; [[ "$during" == PLAYING* ]] && ok="FAIL(not hushed)"
  [[ "$ok" == ok ]] || fail=1
  printf '%-10s %-26s speaking: %-26s after: %-26s page: %s\n' "$ok" "$1" "${during:--}" "$got" "${page:--}" | tee -a "$OUT/summary.txt"
}
shot() { sleep 1; $ADB shell dumpsys window | grep mCurrentFocus | grep -q "$PKG/" && $ADB exec-out screencap -p > "$OUT/$1.png"; }
home; sleep 4
say "play a song" demo "PLAYING *" music; shot 01-demo
say "stop the music" demo "PAUSED *" -
for s in "Dinosaur Stomp:330" "Rocket Socks:440" "Wobbly Teapot:550"; do
  ffmpeg -nostdin -v error -y -f lavfi -i "sine=frequency=${s#*:}:duration=90" -af volume=0.2 -metadata title="${s%:*}" -metadata artist="The Dumplings" -c:a aac "$OUT/${s%:*}.m4a" && $ADB push "$OUT/${s%:*}.m4a" "$MUSIC/" > /dev/null
done
$ADB shell am force-stop "$PKG"; home; sleep 4
say "play a song" "my music" "PLAYING Dinosaur Stomp" music; shot 02-local
say "next song" "my music" "PLAYING Rocket Socks" music
say "why is the sky blue" "my music" "PLAYING Rocket Socks" -
say "play wobbly tea pot" "my music" "PLAYING Wobbly Teapot" music; shot 03-by-name
say "previous song" "my music" "PLAYING Rocket Socks" music
say "turn it down" "my music" "PLAYING Rocket Socks" -
say "pause" "my music" "PAUSED Rocket Socks" -
say "keep playing" "my music" "PLAYING Rocket Socks" music
say "stop" "my music" "PAUSED Rocket Socks" -
say "play the purple elephant song" "my music" "PLAYING Rocket Socks" music
$ADB logcat -d | grep -A12 "FATAL EXCEPTION" | grep -q "$PKG" && { echo "crash"; fail=1; }
echo "output in $OUT"; exit "$fail"
