#!/usr/bin/env bash
set -euo pipefail

ADB="${ADB:-adb}"
packages=(
  com.google.android.apps.wearable.settings
  com.android.vending
  com.google.android.wearable.assistant
)

connected="$("$ADB" devices | awk 'NR > 1 && $2 == "device" { count++ } END { print count+0 }')"
[[ "$connected" == "1" ]]
[[ "$("$ADB" shell getprop ro.product.device | tr -d '\r')" == "aurora" ]]
[[ "$("$ADB" shell getprop ro.build.version.release | tr -d '\r')" == "15" ]]
[[ "$("$ADB" shell pm list packages -3 | tr -d '\r' | grep -Fx 'package:com.bunnyos')" == "package:com.bunnyos" ]]

"$ADB" shell cmd package set-home-activity com.bunnyos/.MainActivity
for package in "${packages[@]}"; do
  if "$ADB" shell pm list packages --user 0 | tr -d '\r' | grep -Fxq "package:$package"; then
    "$ADB" shell pm disable-user --user 0 "$package"
  fi
done
