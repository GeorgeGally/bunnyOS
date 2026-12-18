#!/usr/bin/env bash
# Proves a song a parent adds on the family page reaches the watch, passes its size and checksum check, and plays.
#   tools/voice/e2e-music.sh [--serial emulator-5554] [--no-build] [--upload FILE]
# Runs the real family server locally (tools/voice/music-server.mjs) on https://localhost:8443 and builds a DEBUG apk
# under its own id (com.bunnyos.musicsync) that trusts the server's throwaway certificate for this build only.
# Open https://localhost:8443/app/ in a browser that ignores the certificate, enter the invitation it prints, and add a
# song on the Music tab; or pass --upload FILE to add one the same way from here. Synthetic songs and tokens only.
# Steps: (1) a library push while the watch is off the charger fetches nothing; (2) Send now fetches on Wi-Fi off the
# charger; the files on the watch must match the server's SHA-256; (3) My music plays the song; (4) a parent's delete
# removes it from the watch. The emulator's battery is reset afterwards.
set -uo pipefail
ADB="${ADB:-adb}"; SERIAL=""; BUILD=1; UPLOAD=""
while [[ $# -gt 0 ]]; do case "$1" in --serial) SERIAL="$2"; shift;; --no-build) BUILD=0;; --upload) UPLOAD="$2"; shift;; *) echo "unknown $1"; exit 2;; esac; shift; done
[[ -n "$SERIAL" ]] && ADB="$ADB -s $SERIAL"
PKG=com.bunnyos.musicsync; ACT="$PKG/com.bunnyos.MainActivity"; PORT=8443; URL="https://localhost:$PORT"
ROOT="$(cd "$(dirname "$0")/../.." && pwd -P)"
OUT="${OUT:-$(mktemp -d "${TMPDIR:-/tmp}/bunnyos-music.XXXXXX")}"; fail=0
MUSIC="/sdcard/Android/data/$PKG/files/Music"
note() { echo "[music] $*"; }; bad() { echo "[music] FAIL: $*"; fail=1; }
cd "$ROOT" || exit 1
[[ -f "$OUT/c.pem" ]] || openssl req -x509 -newkey rsa:2048 -nodes -days 2 -subj /CN=localhost -addext subjectAltName=DNS:localhost -keyout "$OUT/k.pem" -out "$OUT/c.pem" 2> /dev/null
if [[ "$BUILD" == 1 ]]; then
  RAW=app/src/debug/res/raw; NET=app/src/debug/res/xml/bunny_pilot_network.xml
  mkdir -p "$RAW"; cp "$OUT/c.pem" "$RAW/mock_talk_ca.pem"; cp "$NET" "$OUT/net.orig"
  sed -i.bak 's#</network-security-config>#<debug-overrides><trust-anchors><certificates src="@raw/mock_talk_ca"/></trust-anchors></debug-overrides></network-security-config>#' "$NET"; rm -f "$NET.bak"
  printf "allprojects { afterEvaluate { p -> if (p.plugins.hasPlugin('com.android.application')) p.android.buildTypes.debug.applicationIdSuffix = '.musicsync' } }\n" > "$OUT/init.gradle"
  ./gradlew -I "$OUT/init.gradle" :app:assembleDebug -q -PBUNNYTALK_ORIGIN=$URL; rc=$?
  cp "$OUT/net.orig" "$NET"; rm -rf "$RAW"
  [[ $rc == 0 ]] || { echo "build failed"; exit 1; }
fi
$ADB install -r app/build/outputs/apk/debug/app-debug.apk > /dev/null || exit 1
$ADB reverse tcp:$PORT tcp:$PORT > /dev/null
: > "$OUT/pushes.log"
node tools/voice/music-server.mjs --cert "$OUT/c.pem" --key "$OUT/k.pem" --out "$OUT" --port $PORT > "$OUT/server.log" 2>&1 &
SV=$!; trap 'kill $SV 2>/dev/null; $ADB reverse --remove tcp:$PORT > /dev/null 2>&1; $ADB shell dumpsys battery reset > /dev/null 2>&1' EXIT
for _ in $(seq 40); do [[ -s "$OUT/invite" ]] && break; sleep 0.5; done
[[ -s "$OUT/invite" ]] || { cat "$OUT/server.log"; echo "server did not start"; exit 1; }
WID=$(node -e "console.log(JSON.parse(require('fs').readFileSync('$OUT/watch.json')).id)"); WTOKEN=$(node -e "console.log(JSON.parse(require('fs').readFileSync('$OUT/watch.json')).token)")
lib() { curl -sk -H "Authorization: Bearer $WTOKEN" "$URL/api/v1/music"; }
count() { lib | node -e "let s='';process.stdin.on('data',d=>s+=d).on('end',()=>console.log(JSON.parse(s).songs.length))"; }
focus() { $ADB shell dumpsys window | tr -d '\r' | grep -m1 mCurrentFocus; }
shot() { [[ "$(focus)" == *"$PKG/"* ]] || { $ADB shell am start -n "$ACT" > /dev/null; sleep 1; }; [[ "$(focus)" == *"$PKG/"* ]] || { bad "focus is not $PKG"; return; }; $ADB exec-out screencap -p > "$OUT/$1.png"; note "screenshot $1.png"; }
verify() { # every song on the watch matches the server's size and SHA-256, and no partial file is left
  local id sha size got n
  while read -r id sha size; do
    got=$($ADB shell "sha256sum $MUSIC/bunny-$id.m4a" < /dev/null | tr -d '\r' | cut -d' ' -f1); n=$($ADB shell "stat -c %s $MUSIC/bunny-$id.m4a" < /dev/null | tr -d '\r')
    [[ "$got" == "$sha" && "$n" == "$size" ]] && note "   $id: $size bytes, sha256 matches" || bad "$id: sha $got size $n"
  done < <(lib | node -e "let s='';process.stdin.on('data',d=>s+=d).on('end',()=>{for(const x of JSON.parse(s).songs)console.log(x.id,x.sha256,x.size)})")
  [[ -z "$($ADB shell "ls -a $MUSIC" | tr -d '\r' | grep '\.part$')" ]] && note "   no partial files left" || bad "a partial file is left"
}
ondevice() { $ADB shell "ls $MUSIC 2>/dev/null" | tr -d '\r' | grep -c '^bunny-.*\.m4a$'; }

$ADB shell am force-stop "$PKG"; $ADB shell pm clear "$PKG" > /dev/null
$ADB shell input keyevent KEYCODE_WAKEUP
$ADB shell am start -W -n "$ACT" --ei page 5 --es talkid "$WID" --es talktoken "$WTOKEN" > /dev/null
note "parent invitation: $(cat "$OUT/invite")  (open $URL/app/ , Music tab, Add songs)"
COOKIE=$(cat "$OUT/parent.cookie")
add() { # a song the way the Music tab adds it
  local type; type=$(node -e "const e='$1'.split('.').pop().toLowerCase();console.log({mp3:'audio/mpeg',m4a:'audio/mp4',aac:'audio/aac',wav:'audio/wav',ogg:'audio/ogg'}[e])")
  curl -sk -H "Cookie: $COOKIE" -H "Origin: $URL" -H "Content-Type: $type" -H "X-File-Name: $(basename "$1")" --data-binary @"$1" "$URL/api/v1/music"
}
[[ -n "$UPLOAD" ]] && { add "$UPLOAD" > "$OUT/upload.json"; note "uploaded: $(cat "$OUT/upload.json")"; }
note "waiting for a song in the parent library"
for _ in $(seq 600); do [[ "$(count)" -gt 0 ]] && break; sleep 1; done
[[ "$(count)" -gt 0 ]] || { bad "no song was added"; exit 1; }
lib > "$OUT/library.json"; note "library: $(cat "$OUT/library.json")"

note "1) library push, watch on Wi-Fi but off the charger: nothing is fetched"
$ADB shell dumpsys battery unplug; $ADB shell dumpsys battery set status 3
$ADB shell am start -n "$ACT" --ez songsnow false > /dev/null; sleep 8
[[ "$(ondevice)" == 0 ]] && note "   no song fetched, as intended" || bad "fetched off the charger"

note "2) the watch goes on the charger: the waiting songs come without any push"
$ADB shell dumpsys battery set ac 1; $ADB shell dumpsys battery set status 2
want=$(node -e "console.log(JSON.parse(require('fs').readFileSync('$OUT/library.json')).songs.length)")
for _ in $(seq 60); do [[ "$(ondevice)" == "$want" ]] && break; sleep 1; done
[[ "$(ondevice)" == "$want" ]] || bad "expected $want songs on the watch, found $(ondevice)"
verify
$ADB logcat -d -s bunnyOS.songs:I | tr -d '\r' | tail -5 | sed 's/^/[music]   /'
$ADB shell am start -n "$ACT" --ei page 5 --es music mine > /dev/null; sleep 2; shot 01-new-songs

note "2b) off the charger again, a parent adds a second song and presses Send now"
$ADB shell dumpsys battery unplug; $ADB shell dumpsys battery set status 3
ffmpeg -nostdin -v error -f lavfi -i "sine=frequency=523:sample_rate=44100:duration=12" -af volume=0.3 -metadata title="Lettuce Lullaby" -c:a aac -y "$OUT/lettuce.m4a"
add "$OUT/lettuce.m4a" > "$OUT/upload2.json"; want=$((want + 1))
curl -sk -H "Cookie: $COOKIE" -H "Origin: $URL" -X POST "$URL/api/v1/music/send" > "$OUT/send.json"; note "   Send now: $(cat "$OUT/send.json")"
$ADB shell am start -n "$ACT" --ez songsnow true > /dev/null   # what the watch does with that push (no FCM on the emulator)
for _ in $(seq 60); do [[ "$(ondevice)" == "$want" ]] && break; sleep 1; done
[[ "$(ondevice)" == "$want" ]] && note "   $want songs on the watch" || bad "expected $want songs after Send now, found $(ondevice)"
verify
note "3) My music plays it"
$ADB shell am start -n "$ACT" --ei page 5 > /dev/null; sleep 1
SIZE=$($ADB shell wm size | tr -d '\r' | grep -o '[0-9]*x[0-9]*' | tail -1); W=${SIZE%x*}; H=${SIZE#*x}
$ADB shell input tap $((W / 2)) $((H * 74 / 100)); sleep 3
st=$($ADB shell dumpsys media_session | tr -d '\r' | grep -A14 "bunnyOS my music" | grep -m1 -o 'state=PlaybackState {state=[A-Z]*([0-9])')
note "   session: $st"; [[ "$st" == *"(3)" ]] || bad "My music is not playing"
shot 02-playing
$ADB shell input tap $((W / 2)) $((H * 77 / 100)); sleep 1

note "4) a parent deletes the song: the watch removes it"
ID=$(node -e "console.log(JSON.parse(require('fs').readFileSync('$OUT/upload2.json')).song.id)")
curl -sk -H "Cookie: $COOKIE" -H "Origin: $URL" -X DELETE "$URL/api/v1/music/$ID" > /dev/null
$ADB shell am start -n "$ACT" --ez songsnow false > /dev/null
left=$(count); for _ in $(seq 30); do [[ "$(ondevice)" == "$left" ]] && break; sleep 1; done
[[ "$(ondevice)" == "$left" ]] && note "   watch has $left songs, matching the library" || bad "watch has $(ondevice), library $left"

note "pushes the server sent the watch:"; sed 's/^/[music]   /' "$OUT/pushes.log"
[[ "$fail" == 0 ]] && note "DONE. Output in $OUT" || note "DONE with failures. Output in $OUT"
exit "$fail"
