#!/usr/bin/env bash
# Twelve friendly invented lines in a row with pauses, or one line per Friend with --all-friends.
#   tools/voice/say-demo.sh [--all-friends] [--pause seconds]      SERIAL=<adb serial> picks the device
set -uo pipefail
HERE="$(cd "$(dirname "$0")" && pwd -P)"
PKG="${PKG:-com.bunnyos}"
ADB="${ADB:-adb}"; [[ -n "${SERIAL:-}" ]] && ADB="$ADB -s $SERIAL"
ALL=0; PAUSE=4
while [[ $# -gt 0 ]]; do case "$1" in
  --all-friends) ALL=1;; --pause) PAUSE="$2"; shift;; *) echo "unknown argument $1"; exit 2;; esac; shift; done
say() { SERIAL="${SERIAL:-}" ADB="${ADB%% -s*}" "$HERE/say.sh" "$@"; }
$ADB get-state > /dev/null 2>&1 || { echo "no device"; exit 2; }
$ADB logcat -c
if [[ "$ALL" == 1 ]]; then
  declare -a names=(bunny cat bear wolf cub calico pear sprout fox)
  for n in "${names[@]}"; do
    echo "[say-demo] $n"
    line="Hello, I am $n. Shall we play a little game together?"
    say "$line" "$n"
    sleep $((PAUSE + 4 + ${#line} / 12))
  done
  prev="$($ADB logcat -d -s bunnyOS.nav:I | tr -d '\r' | sed -n 's/.*say: friend was \([A-Z]*\).*/\1/p' | head -1)"
  if [[ -n "$prev" ]]; then echo "[say-demo] putting $prev back"; say "All done. I am back." "$prev"; fi
  exit 0
fi
lines=(
  "Hello! I am so happy to see you today."
  "Good morning, sunshine."
  "Why did the banana go to the doctor? Because it was not peeling well!"
  "Let us count together. One, two, three, four, five, six, seven, eight, nine, ten."
  "Once upon a time there was a small rabbit who loved to jump over the biggest puddles in the whole wide meadow."
  "Can you tell me your favourite colour?"
  "The time is half past three."
  "I love rainy days, because the puddles are for splashing."
  "What do you think the moon is made of?"
  "Great job! You did it!"
  "Let us take a deep breath, in and out."
  "Goodbye for now. See you very soon!"
)
i=0
for l in "${lines[@]}"; do i=$((i+1)); echo "[say-demo] $i: $l"; say "$l"; sleep $((PAUSE + ${#l} / 14)); done
