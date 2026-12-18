#!/usr/bin/env bash
# Screenshots of the four short Friend notices (no wifi, voice off, not paired, cannot hear) at font scale 1.0 and 1.3.
#   tools/voice/e2e-notices.sh [--serial emulator-5554] [--no-build]
# Builds a DEBUG apk under its own id (com.bunnyos.noticelab) so other lanes' apps are untouched. Airplane mode is on only for the
# no-wifi shot and font scale is put back afterwards. Open the PNGs and look: each must be big, centred, and inside the round screen.
set -uo pipefail
ADB="${ADB:-adb}"; SERIAL=""; BUILD=1
while [[ $# -gt 0 ]]; do case "$1" in --serial) SERIAL="$2"; shift;; --no-build) BUILD=0;; *) echo "unknown $1"; exit 2;; esac; shift; done
[[ -n "$SERIAL" ]] && ADB="$ADB -s $SERIAL"
PKG=com.bunnyos.noticelab; ACT="$PKG/com.bunnyos.MainActivity"
ROOT="$(cd "$(dirname "$0")/../.." && pwd -P)"
OUT="${OUT:-$(mktemp -d "${TMPDIR:-/tmp}/bunnyos-notices.XXXXXX")}"; fail=0
note() { echo "[notices] $*"; }; bad() { echo "[notices] FAIL: $*"; fail=1; }
if [[ "$BUILD" == 1 ]]; then
  printf "allprojects { afterEvaluate { p -> if (p.plugins.hasPlugin('com.android.application')) p.android.buildTypes.debug.applicationIdSuffix = '.noticelab' } }\n" > "$OUT/init.gradle"
  ( cd "$ROOT" && ./gradlew -I "$OUT/init.gradle" :app:assembleDebug -q ) || { echo "build failed"; exit 1; }
fi
$ADB install -r "$ROOT/app/build/outputs/apk/debug/app-debug.apk" > /dev/null || exit 1
$ADB shell pm grant "$PKG" android.permission.RECORD_AUDIO 2> /dev/null
scale0="$($ADB shell settings get system font_scale | tr -d '\r')"; [[ "$scale0" == null ]] && scale0=1.0
trap '$ADB shell settings put system font_scale "$scale0"; $ADB shell cmd connectivity airplane-mode disable' EXIT
focused() { [[ "$($ADB shell dumpsys window | tr -d '\r' | grep -m1 mCurrentFocus)" == *"$PKG/"* ]]; }
shot() { focused || { $ADB shell am start -n "$ACT" > /dev/null; sleep 1; }; focused || { bad "focus is not $PKG"; return; }; $ADB exec-out screencap -p > "$OUT/$1.png"; note "$1.png"; }
# holds the Friend until the notice with these words is on screen (its content description), then shoots; fails if it never shows
seen() { $ADB shell uiautomator dump /sdcard/notice.xml > /dev/null 2>&1; $ADB shell cat /sdcard/notice.xml 2> /dev/null | tr -d '\r' | grep -q "content-desc=\"$1\""; }
hold_for() { # words name [seconds]
  $ADB shell input motionevent DOWN 227 227
  local i ok=0; for i in 1 2 3 4 5 6 7 8; do sleep 0.3; if seen "$1"; then ok=1; break; fi; done
  if [[ "$ok" == 1 ]]; then shot "$2"; else bad "$2: '$1' never showed"; shot "$2-MISSING"; fi
  $ADB shell input motionevent UP 227 227
}
fresh() { $ADB shell am force-stop "$PKG"; $ADB shell input keyevent KEYCODE_HOME; sleep 1; $ADB shell pm clear "$PKG" > /dev/null; $ADB shell pm grant "$PKG" android.permission.RECORD_AUDIO 2> /dev/null; $ADB shell input keyevent KEYCODE_WAKEUP; $ADB shell am start -S -W -n "$ACT" --ei page 0 "$@" > /dev/null; sleep 8; }
for scale in 1.0 1.3; do
  $ADB shell settings put system font_scale "$scale"; tag="x${scale/./}"
  fresh --ez voiceoff true; hold_for "Ask a grown-up" "02-voice-off-$tag"
  fresh --es voiceurl https://localhost --es voicetoken mock-gateway-token-0123456789
  hold_for "I can't hear you" "03-cannot-hear-$tag"
  for attempt in 1 2; do   # the first check after a fresh pairing is sometimes slow: try once more before failing
    fresh --es talkid 11111111-1111-1111-1111-111111111111 --es talktoken watch-token-0123456789abcdef
    $ADB shell am start -n "$ACT" --ei page 0 --es talkid 11111111-1111-1111-1111-111111111111 --es talktoken watch-token-0123456789abcdef > /dev/null; sleep 2   # pairing is sometimes lost on the first launch: say it again
    $ADB shell cmd connectivity airplane-mode enable; sleep 5
    before=$fail; hold_for "No wifi!" "04-no-wifi-$tag"
    $ADB shell cmd connectivity airplane-mode disable
    [[ "$fail" == "$before" ]] && break; [[ "$attempt" == 1 ]] && fail=$before
  done
  # not paired: BunnyTalk's pairing screen opens 1.8 s after the notice, so shoot blind at 0.9 s instead of dumping the screen
  fresh; $ADB shell input motionevent DOWN 227 227; sleep 1.0; shot "01-not-paired-$tag"; $ADB shell input motionevent UP 227 227
done
[[ "$fail" == 0 ]] && note "DONE. Output in $OUT" || note "DONE with failures. Output in $OUT"
exit "$fail"
