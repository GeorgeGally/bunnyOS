# Device recovery

## Safe recovery path

The experiment uses Android's user-0 package enabled/disabled state and default HOME selection only. It does not unlock the bootloader, flash, root, wipe, or remove packages. Keep USB debugging enabled and the watch connected to ADB.

From the repository root:

```sh
./tools/unlock.sh --dry-run
./tools/unlock.sh
```

The dry run validates that exactly one authorized `aurora` device running Android 15 is connected and prints the exact restore operations. The real unlock enables the three recorded packages, removes only the bunnyOS accessibility service from the enabled-service list (preserving other services), disables Accessibility if no services remain, then restores HOME to `com.google.android.wearable.sysui/.mainui.activity.SysUiActivity`. The containing System UI package remains enabled throughout lockdown. Package and HOME recovery was exercised before the accessibility service was added. The updated unlock path's accessibility cleanup has not yet been exercised. Evidence from the earlier HOME recovery is outside the repository at `data/bunnyos-m1-home/stock-home-recovery.png`.

To restore the custom experience after a recovery test:

```sh
./tools/lockdown.sh
```

The scripts fail closed if the device count, product codename or Android release does not match. They use the `adb` executable found on `PATH`; set `ADB` to another executable path if needed.

## Recovery limits

The `unlock.sh --dry-run` preflight was run before lockdown. User-level package-state recovery is reversible over ADB, but disabling the protected Recents/app-list activity was refused by Package Manager with `SecurityException: Shell cannot change component state`. It remains enabled and is not included in `lockdown.sh`. A key-filter-only test still opened Recents. With the accessibility window watcher enabled, an ADB-injected stem press returned to bunnyOS. The physical stem has not yet been retested under this configuration. The service watches window-state events without reading window contents and recognizes only the exact Recents package/activity; this remains a best-effort user-level workaround, not OS-level containment.

No device owner is present, and lock-task mode is `NONE` with no allowed packages. Do not disable the entire System UI package; it contains the shell and recovery surfaces. Achieving full containment needs a separately approved, supported device-management mechanism or platform-level change. No factory-image recovery procedure has been verified for this exact build. Bootloader unlocking and factory flashing are not part of this work; do not treat them as a tested fallback. If ADB is unavailable, package restoration by these scripts is unavailable too.

Wear OS remains the underlying operating system. The system UI remains installed and enabled so charging, power controls and recovery are not sacrificed. This experiment does not claim a kiosk or a permanently sealed device.
