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
hold() { $ADB shell input motionevent DOWN 227 227; sleep "${1:-1.1}"; $ADB shell input motionevent UP 227 227; }
tap() { hold 1.1; }
fresh() { $ADB shell am force-stop "$PKG"; $ADB shell input keyevent KEYCODE_HOME; sleep 1; $ADB shell pm clear "$PKG" > /dev/null; $ADB shell pm grant "$PKG" android.permission.RECORD_AUDIO 2> /dev/null; $ADB shell input keyevent KEYCODE_WAKEUP; $ADB shell am start -S -W -n "$ACT" --ei page 0 "$@" > /dev/null; sleep 8; }
for scale in 1.0 1.3; do
  $ADB shell settings put system font_scale "$scale"; tag="x${scale/./}"
  fresh;                                        tap; sleep 0.5; shot "01-not-paired-$tag"
  fresh --ez voiceoff true;                    tap; sleep 0.5; shot "02-voice-off-$tag"
  fresh --es voiceurl https://localhost --es voicetoken mock-gateway-token-0123456789
  hold 2.4; sleep 0.8; shot "03-cannot-hear-$tag"
  fresh --es talkid 11111111-1111-1111-1111-111111111111 --es talktoken watch-token-0123456789abcdef
  $ADB shell cmd connectivity airplane-mode enable; sleep 2
  tap; sleep 0.6; shot "04-no-wifi-$tag"
  $ADB shell cmd connectivity airplane-mode disable
done
[[ "$fail" == 0 ]] && note "DONE. Output in $OUT" || note "DONE with failures. Output in $OUT"
exit "$fail"
