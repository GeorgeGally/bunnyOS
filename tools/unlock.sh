#!/usr/bin/env bash
set -euo pipefail

ADB="${ADB:-adb}"
dry_run=false
if [[ "${1:-}" == "--dry-run" ]]; then
  dry_run=true
elif [[ "$#" -ne 0 ]]; then
  exit 2
fi

packages=(
  com.google.android.apps.wearable.settings
  com.android.vending
  com.google.android.wearable.assistant
)
stock_home=com.google.android.wearable.sysui/.mainui.activity.SysUiActivity

connected="$("$ADB" devices | awk 'NR > 1 && $2 == "device" { count++ } END { print count+0 }')"
[[ "$connected" == "1" ]]
[[ "$("$ADB" shell getprop ro.product.device | tr -d '\r')" == "aurora" ]]
[[ "$("$ADB" shell getprop ro.build.version.release | tr -d '\r')" == "15" ]]

if "$dry_run"; then
  printf 'Would enable user 0 packages: %s\n' "${packages[*]}"
  printf 'Would restore HOME to: %s\n' "$stock_home"
else
  for package in "${packages[@]}"; do
    if "$ADB" shell pm list packages | tr -d '\r' | grep -Fxq "package:$package"; then
      "$ADB" shell pm enable --user 0 "$package"
    fi
  done
  "$ADB" shell cmd package set-home-activity "$stock_home"
fi
