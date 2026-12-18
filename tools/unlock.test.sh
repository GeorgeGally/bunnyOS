#!/usr/bin/env bash
# Runs unlock.sh against a fake adb: the bunnyOS accessibility service is the only one enabled,
# so the script must delete the setting (not put an empty value) and still restore packages and HOME.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
work="$(mktemp -d)"; trap 'rm -rf "$work"' EXIT
cat > "$work/adb" <<'F'
#!/usr/bin/env bash
echo "$*" >> "$FAKE_LOG"
case "$*" in
  devices) printf 'List of devices attached\nemulator-5554\tdevice\n' ;;
  "shell getprop ro.product.device") echo aurora ;;
  "shell getprop ro.build.version.release") echo 15 ;;
  "shell settings get secure enabled_accessibility_services") echo "$FAKE_SERVICES" ;;
  "shell settings put secure enabled_accessibility_services "*) [[ "$*" == *"''" || "$*" == *'""' ]] && exit 1 || exit 0 ;;
  "shell pm list packages") printf 'package:com.android.vending\n' ;;
esac
F
chmod +x "$work/adb"
export FAKE_LOG="$work/log"
FAKE_SERVICES="com.bunnyos/com.bunnyos.StemKeyAccessibilityService" ADB="$work/adb" "$here/unlock.sh"
grep -q 'settings delete secure enabled_accessibility_services' "$FAKE_LOG"
grep -q 'set-home-activity' "$FAKE_LOG"
grep -q 'pm enable --user 0 com.android.vending' "$FAKE_LOG"
! grep -q 'settings put secure enabled_accessibility_services' "$FAKE_LOG"
: > "$FAKE_LOG"
FAKE_SERVICES="com.other/.Svc:com.bunnyos/com.bunnyos.StemKeyAccessibilityService" ADB="$work/adb" "$here/unlock.sh"
grep -q "settings put secure enabled_accessibility_services 'com.other/.Svc'" "$FAKE_LOG"
echo "unlock.sh ok"
