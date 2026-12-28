#!/usr/bin/env bash
# One-time set-up, so that everything can be done inside bunnyOS and never in Wear OS Settings.
# Usage: tools/setup-watch.sh [path to helper apk]   (with the watch connected over adb and bunnyOS installed)
set -euo pipefail

ADB="${ADB:-adb}"
app="${APP:-com.bunnyos}"
helper="${1:-$(dirname "$0")/../helper/build/outputs/apk/release/helper-release.apk}"

# the helper switches Wi-Fi and Bluetooth; Android shows it saved networks only with location allowed (-g)
"$ADB" install -r -g "$helper"
# brightness, location, and keeping Wi-Fi off
"$ADB" shell pm grant "$app" android.permission.WRITE_SECURE_SETTINGS
# permissions bunnyOS would otherwise ask for on the watch
for permission in BLUETOOTH_CONNECT BLUETOOTH_SCAN ACCESS_COARSE_LOCATION ACCESS_FINE_LOCATION RECORD_AUDIO \
  ACTIVITY_RECOGNITION BODY_SENSORS POST_NOTIFICATIONS; do
  "$ADB" shell pm grant "$app" "android.permission.$permission"
done
# the bunnyOS face on the watch from the first pick in the app, without a question (Wear OS 6 and later)
face=com.google.wear.permission.SET_PUSHED_WATCH_FACE_AS_ACTIVE
if "$ADB" shell pm list permissions | tr -d '\r' | grep -Fxq "permission:$face"; then
  "$ADB" shell pm grant "$app" "$face"
fi
if "$ADB" shell pm list packages -d | tr -d '\r' | grep -Fxq package:com.google.android.apps.wearable.settings; then
  echo "Headphones cannot pair while tools/lockdown.sh has the Wear Settings app disabled: Android's own yes or no belongs to it."
  echo "To pair: $ADB shell pm enable --user 0 com.google.android.apps.wearable.settings"
fi
