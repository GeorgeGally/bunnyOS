#!/bin/bash
# Re-export the watch face layers from the app's FaceRenderer and ClockDial into the WFF module.
#
# The watch face (watchface/) is a resource-only Watch Face Format package, so
# its PNG layers are rendered by the app itself: this installs the debug app on
# an emulator, asks it to write every layer, pulls them into
# watchface/src/main/res/drawable-nodpi and updates the BitmapFont character
# widths in watchface.xml to match the exported digit cells.
#
# Usage: tools/export-watchface-assets.sh [adb-serial]   (default emulator-5554)
set -euo pipefail
SERIAL="${1:-emulator-5554}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
RES="$ROOT/watchface/src/main/res"
ADB=(adb -s "$SERIAL")
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

(cd "$ROOT" && ./gradlew --no-daemon -q :app:assembleDebug)
"${ADB[@]}" install -r "$ROOT/app/build/outputs/apk/debug/app-debug.apk" >/dev/null
"${ADB[@]}" shell run-as com.bunnyos rm -rf files/wff
"${ADB[@]}" shell am force-stop com.bunnyos
"${ADB[@]}" shell am start -n com.bunnyos/.MainActivity --ez wffassets true >/dev/null
for _ in $(seq 1 60); do
  "${ADB[@]}" shell run-as com.bunnyos ls files/wff/DONE >/dev/null 2>&1 && break
  sleep 1
done
"${ADB[@]}" shell run-as com.bunnyos ls files/wff/DONE >/dev/null
(cd "$TMP" && "${ADB[@]}" exec-out run-as com.bunnyos tar c files/wff | tar x)

mkdir -p "$RES/drawable-nodpi"
cp "$TMP"/files/wff/*.png "$RES/drawable-nodpi/"

# font.txt lines: "<char> <resource> <width> <height>"
python3 - "$TMP/files/wff/font.txt" "$RES/raw/watchface.xml" <<'PY'
import re, sys
metrics = [l.split() for l in open(sys.argv[1]) if l.strip()]
xml = open(sys.argv[2]).read()
# the cream and outline fonts share the puffy cells, so their widths follow the same metrics
for ch, res, w, h in metrics:
    for prefix in ("font_", "cream_", "line_"):
        r = res.replace("font_", prefix)
        xml, n = re.subn(r'<Character name="%s" resource="%s" width="\d+" height="\d+"' % (re.escape(ch), r),
                         '<Character name="%s" resource="%s" width="%s" height="%s"' % (ch, r, w, h), xml)
        if n != 1:
            sys.exit("watchface.xml has no Character entry for %s" % r)
open(sys.argv[2], "w").write(xml)
PY
echo "watch face assets updated in $RES"
