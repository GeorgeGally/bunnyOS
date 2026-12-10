#!/usr/bin/env bash
set -euo pipefail

ADB="${ADB:-adb}"
accessibility_service=com.bunnyos/com.bunnyos.StemKeyAccessibilityService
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
  printf 'Would disable bunnyOS accessibility service: %s\n' "$accessibility_service"
  printf 'Would restore HOME to: %s\n' "$stock_home"
else
  services="$("$ADB" shell settings get secure enabled_accessibility_services | tr -d '\r')"
  remaining="$(printf '%s' "$services" | tr ':' '\n' | grep -Fvx "$accessibility_service" | paste -sd ':' - || true)"
  if [[ "$remaining" != "$services" ]]; then
    "$ADB" shell settings put secure enabled_accessibility_services "$remaining"
    if [[ -z "$remaining" ]]; then
      "$ADB" shell settings put secure accessibility_enabled 0
    fi
  fi
  for package in "${packages[@]}"; do
    if "$ADB" shell pm list packages | tr -d '\r' | grep -Fxq "package:$package"; then
      "$ADB" shell pm enable --user 0 "$package"
    fi
  done
  "$ADB" shell cmd package set-home-activity "$stock_home"
fi
