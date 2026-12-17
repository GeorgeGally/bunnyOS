# Pixel Watch 2 inventory

Observed over ADB on 2026-12-10. The USB serial and other device identifiers are intentionally omitted.

| Item | Observation |
|---|---|
| Device | Google Pixel Watch 2, codename `aurora` |
| Wear OS / Android | Wear OS 5.1 / Android 15 (API 35) |
| Build | `BW1A.250605.004` |
| Bootloader | Locked; no unlock, root, flash or wipe performed |
| Display | 384 × 384 pixels, 192 dp short dimension |
| Memory | 1,782,964 kB total; 640,948 kB available at one sample |
| Storage | 21 GB data volume, 18 GB available at one sample |
| Battery | 55% at one sample; USB powered; health reported as good |
| Network | Wi-Fi enabled; Bluetooth enabled |
| ADB | One physical device attached and authorized |

## HOME and installed software

Before installation, `MAIN` + `HOME` resolved to `com.google.android.wearable.sysui/.mainui.activity.SysUiActivity`. That component is inside `com.google.android.wearable.sysui`; its manifest has both `HOME` and `HOME_MAIN` categories. It is also the Wear OS system UI process, not a separable, clearly safe app-list package. Do not disable it.

The app was installed as `com.bunnyos` and declares `MAIN`/`HOME`/`DEFAULT`. `cmd package set-home-activity com.bunnyos/.MainActivity` succeeded, and HOME resolution changed to bunnyOS. ADB launched the activity on the 384 × 384 display; its custom bunny scene was captured at `data/bunnyos-m1-home/bunnyos-screen.png` outside the repository.

## Lockdown package decision

The following packages were enabled before the experiment and are the only packages listed by `tools/lockdown.sh`:

| Package | Purpose | Decision |
|---|---|---|
| `com.google.android.apps.wearable.settings` | Wear OS Settings | Disable for the child-facing profile; restore with `tools/unlock.sh` |
| `com.android.vending` | Google Play Store | Disable to prevent child-initiated app installs; restore with `tools/unlock.sh` |
| `com.google.android.wearable.assistant` | Wearable Assistant | Disable the Assistant app surface; restore with `tools/unlock.sh` |
| `com.google.android.wearable.sysui/.mainui.activity.SysUiActivity` | Stock HOME | Keep enabled as the recoverable stock system home; bunnyOS is assigned as the default HOME instead |
| `com.google.android.wearable.sysui/com.google.android.clockwork.sysui.experiences.globallauncher.RecentsActivity` | Wear OS Recents/app list | Remains enabled: package manager refused a user-level disable for this protected activity |

The stock HOME activity stays enabled but bunnyOS is assigned as HOME. The Recents/app-list activity is still reachable: `pm disable-user --user 0 <component>` returned `SecurityException: Shell cannot change component state` for the protected activity. Disabling the entire `com.google.android.wearable.sysui` package was rejected as unsafe because it is the operating-system shell. The notification shade and quick settings are system UI overlays, not separate activities that can safely be disabled without affecting the shell. Google Play services (`com.google.android.gms`), Bluetooth, telephony, audio, charging and battery packages are not in the package disable list. This is not a complete kiosk lock.

Other third-party applications remain installed. The work does not remove packages or user data.

## Physical input mapping

`dumpsys input` identified the crown as a `ROTARY_ENCODER` with a `SCROLL` range, matching Compose's rotary-scroll input. Its Linux key layout maps `petc` events 103/108 to D-pad up/down for swipe gestures. The physical key layout maps event 114 to `STEM_PRIMARY` and event 116 to `POWER`. Before the accessibility watcher was installed, an ADB-injected `KEYCODE_STEM_PRIMARY` reproduced the Google app list and launched `RecentsActivity` as uid 1000. The accessibility key-filter callback alone did not prevent that result. After adding a window-state watcher, the same injected event returned to bunnyOS; the service recognizes only the exact Wear OS Recents activity and invokes HOME. The captain confirmed the physical side button opens the list and swipes change the bunny's expression, but the physical side button has not been retested with the watcher enabled.

The diagnostic overlay exists only in debug builds and is toggled by long-press. It displays the crown value alongside app diagnostics, so crown-related text seen in a debug session can come from bunnyOS; release builds omit the overlay. The exact display reported by the captain was not captured, so a second Wear OS crown hint cannot be ruled out. Release-build crown behavior has not been physically tested.

## Reachable system surfaces after best effort

| Surface | Result |
|---|---|
| HOME | Resolves to bunnyOS while lockdown is active |
| Side button / app list | Component disable was rejected. Accessibility watcher returned an ADB-injected stem press to bunnyOS; physical retest is pending |
| Settings app | `com.google.android.apps.wearable.settings` disabled; Settings intent no longer resolves |
| Play Store | `com.android.vending` disabled |
| Assistant app | `com.google.android.wearable.assistant` disabled; alternate Assistant routes not verified |
| Notification shade / quick settings | System UI overlays remain installed; they were not disabled and physical reachability was not tested |
| Permission prompts | bunnyOS requests no runtime permissions; Android's permission controller remains enabled, so prompts from other apps remain possible |
| Power menu | System UI and power input remain enabled; physical reachability was not tested |
| Lock task / screen pinning | No device owner; `LockTaskController` reports `NONE` and no allowed packages |
| Accessibility service | bunnyOS key filter and exact-Recents window watcher enabled for the experiment; watcher does not retrieve window contents |

## Not measured

No audio-output, YouTube Music, GPS, health sensor, thermal-under-load, battery-drain, pairing-to-phone, or physical crown-button reliability test was run. No conclusion about these capabilities should be inferred from this inventory.
