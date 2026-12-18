#!/usr/bin/env bash
# Make the Friend say exact words aloud, with the mouth moving. Debug builds only (a release build ignores it).
#   tools/voice/say.sh "Hello there" [friend]        friend: bunny cat bear wolf cub calico pear sprout fox
# Device: SERIAL=<adb serial> (emulator or the watch); default is the only connected device.
# PKG defaults to com.bunnyos. The friend argument changes the saved Friend; say-demo.sh puts it back.
set -uo pipefail
ADB="${ADB:-adb}"; [[ -n "${SERIAL:-}" ]] && ADB="$ADB -s $SERIAL"
PKG="${PKG:-com.bunnyos}"
[[ $# -ge 1 && -n "$1" ]] || { echo "usage: say.sh \"text\" [friend]"; exit 2; }
text="$1"; friend="${2:-}"
SQ="'"
q() { local v="${1//$SQ/$SQ\\$SQ$SQ}"; printf "'%s'" "$v"; }   # single-quote for the device shell
cmd="am start -W -n $PKG/com.bunnyos.MainActivity --es say $(q "$text")"
[[ -n "$friend" ]] && cmd="$cmd --es friend $(q "$friend")"
$ADB shell "$cmd" > /dev/null
