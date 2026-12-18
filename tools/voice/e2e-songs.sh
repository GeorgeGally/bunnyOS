#!/usr/bin/env bash
# Asks the Friend for music on the Wear emulator and checks what really plays (the app's media session), not just the page.
#   tools/voice/e2e-songs.sh [--serial emulator-5554] [--no-build] [--part titles|artists] [--out DIR]
# Debug build under its own id (com.bunnyos.songlab), mock gateway, three beeping songs with invented names made by ffmpeg
# and pushed with adb. No real music. Each part takes about a minute; without --part both run, one after the other.
# "artists" asks by artist, album and file name, for what is not there, through the gateway, and for a file that is broken.
set -uo pipefail
ADB="${ADB:-adb}"; BUILD=1; PART=all; SERIAL=""; PKG=com.bunnyos.songlab; ACT="$PKG/com.bunnyos.MainActivity"; PORT="${PORT:-8797}"
ROOT="$(cd "$(dirname "$0")/../.." && pwd -P)"; OUT="${OUT:-$(mktemp -d "${TMPDIR:-/tmp}/bunnyos-songs.XXXXXX")}"; fail=0
while [[ $# -gt 0 ]]; do case "$1" in --serial) SERIAL="$2"; shift;; --no-build) BUILD=0;; --part) PART="$2"; shift;; --out) OUT="$2"; shift;; *) echo "unknown $1"; exit 2;; esac; shift; done
[[ -n "$SERIAL" ]] && ADB="$ADB -s $SERIAL"; mkdir -p "$OUT"; MUSIC="/sdcard/Android/data/$PKG/files/Music"
if [[ "$BUILD" == 1 ]]; then
  printf "allprojects { afterEvaluate { p -> if (p.plugins.hasPlugin('com.android.application')) p.android.buildTypes.debug.applicationIdSuffix = '.songlab' } }\n" > "$OUT/init.gradle"
  ( cd "$ROOT" && ./gradlew -I "$OUT/init.gradle" :app:assembleDebug -q ) || { echo "build failed"; exit 1; }
fi
$ADB install -r "$ROOT/app/build/outputs/apk/debug/app-debug.apk" > /dev/null || exit 1
node "$ROOT/tools/voice/mock-gateway.mjs" --token mock-token --port "$PORT" > "$OUT/gateway.log" 2>&1 & GW=$!
$ADB reverse tcp:$PORT tcp:$PORT > /dev/null
trap 'kill $GW 2>/dev/null; $ADB reverse --remove tcp:$PORT > /dev/null 2>&1; $ADB shell am force-stop $PKG' EXIT
$ADB shell pm clear "$PKG" > /dev/null; $ADB shell pm grant "$PKG" android.permission.RECORD_AUDIO
$ADB shell input keyevent KEYCODE_WAKEUP
home() { $ADB shell am start -W -n "$ACT" --ei page 0 --es voiceurl "http://127.0.0.1:$PORT" --es voicetoken mock-token > /dev/null; }
# "PLAYING Title" of this app's music session ($1: "my music" or "demo")
music() { $ADB shell dumpsys media_session | tr -d '\r' | awk -v p="bunnyOS $1 $PKG/" 'index($0,p){on=1} on&&/state=PlaybackState/{match($0,/state=[A-Z]+\([0-9]\)/); s=substr($0,RSTART+6,RLENGTH-9)} on&&/description=/{sub(/.*description=/,""); sub(/, .*/,""); print s, $0; exit}'; }
voice() { $ADB logcat -d -s VoiceSession:D | tr -d '\r' | grep 'state=' | tail -1 | sed 's/.*state=//'; }
say() { # sentence, session, expected "STATE Title" after she has spoken, expected page (or -)
  local during="" got page st; $ADB logcat -c; home
  # coming back from the Music page: a sentence said while the Friend slides in is cut off
  [[ -n "$away" ]] && for _ in $(seq 20); do $ADB logcat -d -s bunnyOS.nav | grep -q "page friend" && break; sleep 0.2; done
  $ADB logcat -c; [[ "$4" == - ]] && away="" || away=1
  for _ in $(seq 15); do $ADB shell "am broadcast -n $PKG/com.bunnyos.voice.VoiceDebugReceiver --es text '$1'" > /dev/null; sleep 0.2; $ADB logcat -d -s VoiceSession:D | grep -q LISTENING && break; done  # the Friend may still be sliding in
  for _ in $(seq 40); do st="$(voice)"; [[ "$st" == IDLE ]] && break; [[ "$st" == SPEAKING ]] && { got="$(music "$2")"; [[ "$(voice)" == SPEAKING ]] && during="$got"; }; sleep 0.2; done
  for _ in $(seq 15); do sleep 0.2; got="$(music "$2")"; [[ "$got" == $3 ]] && break; done
  # coming home from another page is logged too: only a page after she has listened counts
  nav() { $ADB logcat -d -s bunnyOS.nav VoiceSession:D | tr -d '\r' | sed -n '/LISTENING/,$p'; }
  [[ "$4" == - || "$4" == any ]] || for _ in $(seq 15); do nav | grep -q "page $4" && break; sleep 0.2; done
  page="$(nav | grep -oE 'page [a-z-]+' | tail -1 | cut -d' ' -f2)"
  local ok=ok; [[ "$got" == $3 ]] || ok=FAIL; [[ "$page" == friend ]] && page=-; [[ "$4" == "${page:--}" || "$4" == any ]] || ok=FAIL; [[ "$during" == PLAYING* ]] && ok="FAIL(not hushed)"
  # 5th: "plays" when she may only speak after the sound moved, "silent" when nothing may have been started
  local order; order="$($ADB logcat -d -s VoiceSession:D bunnyOS.music:I | tr -d '\r' | grep -oE 'state=SPEAKING|asked for music: (playing|did not start)' | head -1)"
  case "${5:-}" in plays) [[ "$order" == *playing ]] || ok="FAIL($order first)";; broken) [[ "$order" == *"did not start" ]] || ok="FAIL($order first)";; silent) [[ "$order" == state=SPEAKING ]] || ok="FAIL($order first)";; esac
  [[ "$ok" == ok ]] || { fail=1; $ADB shell dumpsys window | grep mCurrentFocus | grep -q "$PKG/" || ok="$ok(app not in front)"; $ADB logcat -d -v time > "$OUT/failed-${1// /-}.log"; }
  printf '%-10s %-26s speaking: %-26s after: %-26s page: %s\n' "$ok" "$1" "${during:--}" "$got" "${page:--}" | tee -a "$OUT/summary.txt"
}
shot() { sleep 1; $ADB shell dumpsys window | grep mCurrentFocus | grep -q "$PKG/" && $ADB exec-out screencap -p > "$OUT/$1.png"; }
tone() { # title, artist, album, Hz, file name
  ffmpeg -nostdin -v error -y -f lavfi -i "sine=frequency=$4:duration=90" -af volume=0.2 -metadata title="$1" -metadata artist="$2" -metadata album="$3" -c:a aac "$SONGS/$5.m4a"
}
push() { wait $(jobs -p | grep -v "^$GW$"); $ADB push "$SONGS/." "$MUSIC/" > /dev/null; $ADB shell am force-stop "$PKG"; away=""; home; sleep 3; }
away=""; SONGS="$OUT/titles"; mkdir -p "$SONGS" "$OUT/artists"
home; sleep 3
if [[ "$PART" != artists ]]; then
say "play a song" demo "PLAYING *" music; shot 01-demo
say "stop the music" demo "PAUSED *" -
for s in "Dinosaur Stomp:330" "Rocket Socks:440" "Wobbly Teapot:550"; do tone "${s%:*}" "The Dumplings" "" "${s#*:}" "${s%:*}" & done; push
say "play a song" "my music" "PLAYING Dinosaur Stomp" music; shot 02-local
say "next song" "my music" "PLAYING Rocket Socks" music
say "why is the sky blue" "my music" "PLAYING Rocket Socks" -
say "play wobbly tea pot" "my music" "PLAYING Wobbly Teapot" music; shot 03-by-name
say "previous song" "my music" "PLAYING Rocket Socks" music
say "turn it down" "my music" "PLAYING Rocket Socks" -
say "pause" "my music" "PAUSED Rocket Socks" -
say "keep playing" "my music" "PLAYING Rocket Socks" music
say "stop" "my music" "PAUSED Rocket Socks" -
say "play the purple elephant song" "my music" "PAUSED Rocket Socks" - silent
say "yes please" "my music" "PLAYING Rocket Socks" music plays
fi
if [[ "$PART" != titles ]]; then
SONGS="$OUT/artists"; $ADB shell "rm -f /sdcard/Android/data/com.bunnyos.songlab/files/Music/*.m4a"
tone "Crayon Rain" "Gloop" "" 300 a1 & tone "Puddle Boots" "Zoë Ñandú" "Jelly Parade" 350 a2 & tone "Moon Kettle" "The Wobbling Teapots" "" 400 a3 &
tone "Snail Mail" "Wobbling Teapots feat. Zed" "" 450 a4 & tone "" "" "" 500 "The Noodle Knights - Soup Castle" & push
printf 'not audio' > "$OUT/broken.m4a"; $ADB push "$OUT/broken.m4a" "$MUSIC/Broken Trumpet.m4a" > /dev/null; home; sleep 2
say "play the wobbling teapots" "my music" "PLAYING Moon Kettle" music plays; shot 04-by-artist
say "next song" "my music" "PLAYING Snail Mail" music plays
say "play zoe nandu" "my music" "PLAYING Puddle Boots" music plays
say "play the noodle knights" "my music" "PLAYING Soup Castle" music plays
say "play the purple elephants" "my music" "PLAYING Soup Castle" - silent
say "i fancy hearing wobbling teapots" "my music" "PLAYING Moon Kettle" music plays
say "play broken trumpet" "my music" "PAUSED *" - broken
say "play jelly parade" "my music" "PLAYING Puddle Boots" music plays
say "give me the magic 8 ball" "my music" "PLAYING Puddle Boots" games silent
say "play the magic 8 ball" "my music" "PLAYING Puddle Boots" games silent
fi
$ADB logcat -d | grep -A12 "FATAL EXCEPTION" | grep -q "$PKG" && { echo "crash"; fail=1; }
echo "output in $OUT"; exit "$fail"
