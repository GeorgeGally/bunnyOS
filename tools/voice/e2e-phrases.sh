#!/usr/bin/env bash
# Typed-phrase check of what the Friend DOES, on the Wear emulator, against a real gateway.
#   tools/voice/e2e-phrases.sh --gateway-url URL --token-file FILE [--no-build] [--serial emulator-5554] [--out DIR]
# For each phrase in $PHRASES (one per line "label|sentence|expected page id, or - for none") it types the sentence,
# waits for the Friend to finish, screenshots the screen it ends on and prints the delays logged by VoiceSession:
#   thinking   typed -> thinking face      answer   typed -> cloud answer      audio   typed -> first sound
# Debug build under the voicelab id (see e2e-emulator.sh). The token is read from the file and never printed.
set -uo pipefail
ADB="${ADB:-adb}"; SUFFIX="${VOICE_SUFFIX:-voicelab}"; PKG="com.bunnyos.$SUFFIX"; ACTIVITY="$PKG/com.bunnyos.MainActivity"
BUILD=1; URL=""; TOKEN_FILE=""; SERIAL=""
ROOT="$(cd "$(dirname "$0")/../.." && pwd -P)"
OUT="${OUT:-$(mktemp -d "${TMPDIR:-/tmp}/bunnyos-voice-phrases.XXXXXX")}"
while [[ $# -gt 0 ]]; do case "$1" in
  --no-build) BUILD=0;; --gateway-url) URL="$2"; shift;; --token-file) TOKEN_FILE="$2"; shift;;
  --serial) SERIAL="$2"; shift;; --out) OUT="$2"; shift;; *) echo "unknown argument $1"; exit 2;; esac; shift; done
[[ -n "$SERIAL" ]] && ADB="$ADB -s $SERIAL"
[[ -r "$TOKEN_FILE" && -n "$URL" ]] || { echo "need --gateway-url and --token-file"; exit 2; }
mkdir -p "$OUT"
PHRASES="${PHRASES:-open the weather|open the weather|weather
open the compass|open the compass|compass
where am i|where am i|compass
timer one minute|start a timer for one minute|clock
alarm|set an alarm for seven|clock
play music|play music|music
play a game|play the ski game|games
how are you|how are you|-
tell me a joke|tell me a joke|-
why is the sky blue|why is the sky blue|-
stop|stop|-
go home|go home|friend}"

if [[ "$BUILD" == 1 ]]; then
  init="$OUT/suffix.init.gradle"
  printf "allprojects { afterEvaluate { p -> if (p.plugins.hasPlugin('com.android.application')) p.android.buildTypes.debug.applicationIdSuffix = '.%s' } }\n" "$SUFFIX" > "$init"
  ( cd "$ROOT" && ./gradlew -I "$init" :app:assembleDebug -q ) || { echo "build failed"; exit 1; }
fi
$ADB install -r "$ROOT/app/build/outputs/apk/debug/app-debug.apk" > /dev/null || exit 1
$ADB shell pm grant "$PKG" android.permission.RECORD_AUDIO 2>/dev/null
TOKEN="$(head -n1 "$TOKEN_FILE" | tr -d '\r\n')"
SQ="'"; q() { local v="${1//$SQ/$SQ\\$SQ$SQ}"; printf "'%s'" "$v"; }
focus_ok() { $ADB shell dumpsys window | tr -d '\r' | grep mCurrentFocus | grep -q "$PKG/"; }
home() { $ADB shell am start -W -n "$ACTIVITY" --ei page 0 --es voiceurl "$URL" --es voicetoken "$TOKEN" > /dev/null; }
ms() { # epoch milliseconds from a "MM-DD HH:MM:SS.mmm" logcat -v time stamp
  python3 - "$1" <<'PY'
import sys,datetime
d=datetime.datetime.strptime("2000-"+sys.argv[1],"%Y-%m-%d %H:%M:%S.%f"); print(int(d.timestamp()*1000))
PY
}
$ADB shell input keyevent KEYCODE_WAKEUP; $ADB shell wm dismiss-keyguard 2>/dev/null
$ADB shell am force-stop "$PKG"; home; sleep "${SETTLE:-14}"   # the Friend fetches its common lines first; the gateway limits speech to 30 a minute
printf '%-18s %-6s %-9s %-8s %-8s %-8s %s\n' phrase result page thinking answer audio notes | tee "$OUT/summary.txt"
n=0
while IFS='|' read -r -u 3 label sentence want; do
  [[ -z "$label" ]] && continue
  n=$((n+1)); tag="$(printf %02d "$n")-${label// /-}"
  home; sleep 1.5; $ADB logcat -c
  for try in 1 2 3; do   # the Friend page may still be settling after the restart: type again until it listens
    $ADB shell "am broadcast -n $PKG/com.bunnyos.voice.VoiceDebugReceiver --es text $(q "$sentence")" > /dev/null
    sleep 0.8; $ADB logcat -d -v time -s VoiceSession:D | grep -q "state=LISTENING" && break
  done
  seen=""
  for _ in $(seq 1 60); do   # up to 30 s for the sentence to be answered and said
    sleep 0.4
    st="$($ADB logcat -d -v time -s VoiceSession:D | tr -d '\r' | grep 'state=' | tail -1 | sed 's/.*state=//')"
    [[ "$st" == IDLE ]] && break
    # a sentence that stays on the Friend is shown while it happens: thinking, then speaking with the mouth moving
    if [[ "$want" == "-" && "$seen" != *"$st"* && ( "$st" == THINKING || "$st" == SPEAKING ) ]]; then
      seen+="$st "
      if [[ "$st" == SPEAKING ]]; then sleep 0.5; for f in a b c; do focus_ok && $ADB exec-out screencap -p > "$OUT/$tag-speaking-$f.png"; sleep 0.25; done
      else focus_ok && $ADB exec-out screencap -p > "$OUT/$tag-thinking.png"; fi
    fi
  done
  sleep "${ARRIVE_WAIT:-3.6}"   # the slide and the page's own opening animation
  log="$($ADB logcat -d -v time | tr -d '\r')"; echo "$log" > "$OUT/$tag.log"
  vs="$(grep 'VoiceSession' <<<"$log")"
  t0="$(grep -m1 'state=LISTENING' <<<"$vs" | cut -c1-18)"; t1="$(grep -m1 'state=THINKING' <<<"$vs" | cut -c1-18)"
  think="-"; [[ -n "$t0" && -n "$t1" ]] && think=$(( $(ms "$t1") - $(ms "$t0") ))
  ans="$(grep -oE 'answer_ms=[0-9]+' <<<"$vs" | head -1 | cut -d= -f2)"
  aud="$(grep -oE 'first_audio_ms=[0-9]+ kind=[a-z]+' <<<"$vs" | sed -E 's/first_audio_ms=([0-9]+) kind=([a-z]+)/\1(\2)/' | tr '\n' ' ')"
  page="$(grep -oE 'bunnyOS.nav\( *[0-9]+\): page [a-z-]+' <<<"$log" | tail -1 | awk '{print $NF}')"; [[ -z "$page" ]] && page="friend"
  notes=""; focus_ok || notes="focus lost; "
  result=pass
  if [[ "$want" != "-" && "$page" != "$want" ]]; then result=FAIL; notes+="wanted page $want; "; fi
  if [[ "$want" == "-" && "$page" != "friend" ]]; then result=FAIL; notes+="left the Friend; "; fi
  grep -q "state=IDLE" <<<"$vs" || { result=FAIL; notes+="never back to idle; "; }
  grep -qE "AndroidRuntime|FATAL EXCEPTION" <<<"$log" && { result=FAIL; notes+="crash; "; }
  focus_ok && $ADB exec-out screencap -p > "$OUT/$tag.png"
  printf '%-18s %-6s %-9s %-8s %-8s %-14s %s\n' "$label" "$result" "$page" "${think}ms" "${ans:--}" "${aud:--}" "$notes" | tee -a "$OUT/summary.txt"
done 3<<< "$PHRASES"
echo "output in $OUT"
