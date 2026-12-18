#!/bin/bash
# Re-export the watch face layers from the app's ClockDial into the WFF module.
#
# The watch face (watchface/) is a resource-only Watch Face Format package, so
# its PNG layers are rendered by the app itself: this installs the debug app on
# an emulator, asks it to write every layer, pulls them into
# watchface/src/main/res/drawable-nodpi and updates the BitmapFont character
# widths in watchface.xml to match the exported digit cells.
#
# Usage: tools/export-watchface-assets.sh [adb-serial]   (default emulator-5554)
# On a shared emulator, build under another id: GRADLE_ARGS="-I suffix.gradle" PKG=com.bunnyos.lab
set -euo pipefail
SERIAL="${1:-emulator-5554}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
RES="$ROOT/watchface/src/main/res"
APK="$ROOT/app/build/outputs/apk/debug/app-debug.apk"
PKG="${PKG:-com.bunnyos}"
ADB=(adb -s "$SERIAL")
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

(cd "$ROOT" && ./gradlew --no-daemon ${GRADLE_ARGS:-} -q :app:assembleDebug)
"${ADB[@]}" install -r "$APK" >/dev/null
"${ADB[@]}" shell run-as "$PKG" rm -rf files/wff
"${ADB[@]}" shell am force-stop "$PKG"
"${ADB[@]}" shell am start -n "$PKG/com.bunnyos.MainActivity" --ez wffassets true >/dev/null
for _ in $(seq 1 60); do
  "${ADB[@]}" shell run-as "$PKG" ls files/wff/DONE >/dev/null 2>&1 && break
  sleep 1
done
"${ADB[@]}" shell run-as "$PKG" ls files/wff/DONE >/dev/null
(cd "$TMP" && "${ADB[@]}" exec-out run-as "$PKG" tar c files/wff | tar x)

mkdir -p "$RES/drawable-nodpi"
cp "$TMP"/files/wff/*.png "$TMP"/files/wff/*.webp "$RES/drawable-nodpi/"

# font.txt lines: "<char> <resource> <width> <height>"
python3 - "$TMP/files/wff/font.txt" "$RES/raw/watchface.xml" <<'PY'
import re, sys
metrics = [l.split() for l in open(sys.argv[1]) if l.strip()]
xml = open(sys.argv[2]).read()
# the outline font shares the puffy cells, so their widths follow the same metrics
for ch, res, w, h in metrics:
    if "colon_" in res and not res.endswith("_0"):
        continue  # generate-watchface-styles.py copies the first colour's cells to the others
    for prefix in ("font_", "line_"):
        r = res.replace("font_", prefix)
        if prefix == "line_":
            r = re.sub(r"colon_\d+", "colon", r)
        xml, n = re.subn(r'<Character name="%s" resource="%s" width="\d+" height="\d+"' % (re.escape(ch), r),
                         '<Character name="%s" resource="%s" width="%s" height="%s"' % (ch, r, w, h), xml)
        if n < 1:
            sys.exit("watchface.xml has no Character entry for %s" % r)
open(sys.argv[2], "w").write(xml)
PY
echo "watch face assets updated in $RES"

# the other styles and the app-choice slot build on these layers
python3 "$ROOT/tools/generate-watchface-styles.py"

# the chooser's pictures are drawn by the app from the finished face
(cd "$ROOT" && ./gradlew --no-daemon ${GRADLE_ARGS:-} -q :app:assembleDebug)
"${ADB[@]}" install -r "$APK" >/dev/null
"${ADB[@]}" shell am force-stop "$PKG"
"${ADB[@]}" shell run-as "$PKG" rm -rf files/previews
"${ADB[@]}" shell am start -n "$PKG/com.bunnyos.MainActivity" --ez facepreviews true >/dev/null
for _ in $(seq 1 300); do
  "${ADB[@]}" shell run-as "$PKG" ls files/previews/DONE >/dev/null 2>&1 && break
  sleep 1
done
"${ADB[@]}" shell run-as "$PKG" ls files/previews/DONE >/dev/null
(cd "$TMP" && "${ADB[@]}" exec-out run-as "$PKG" tar c files/previews | tar x)
mkdir -p "$ROOT/app/src/main/assets/faces"
cp "$TMP"/files/previews/*.webp "$ROOT/app/src/main/assets/faces/"
echo "chooser pictures updated"

# and the system picker's are the same ones, round, in the first colour
for pair in friend:friend hands:hands big:big night:night amber:amber blocks:blocks rows:rows mondrian:mond gradient:gradient orbit:orbit; do
  magick "$TMP/files/previews/${pair%%:*}_0.webp" -resize 200x200 \( -size 200x200 xc:black -fill white -draw "circle 99.5,99.5 99.5,0" \) \
    -compose multiply -composite -define webp:method=6 -quality 90 "$RES/drawable-nodpi/icon_${pair##*:}.webp"
done
