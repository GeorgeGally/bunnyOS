# Find my watch — research

**Date:** 2026-12-18 · **For:** [find-my-watch plan](../plans/find-my-watch.md)

> Since this was written the captain asked for a quiet Locate and a map. Where the text below rules out background location, a silent locate or map tiles, the plan's Locate section replaces it.

bunnyOS runs on the child's Wi-Fi Pixel Watch 2 (no LTE). Google's own Find My Device app has been disabled on the watch, so bunnyOS has to do this itself. Parents already use the BunnyTalk family web app (PWA) and its server (`companion/bunnytalk/production`), which has paired watch devices, FCM push to the watch and Web Push to the phones.

## 1. How comparable products do it

| Product | Ring | Location | Reach | Notes |
|---|---|---|---|---|
| Google Find My Device, Pixel Watch | Watch rings from the phone; sound starts at zero and ramps up over 20 s; mute on the phone or leave the screen ([Pixel Watch help](https://support.google.com/googlepixelwatch/answer/16353262?hl=en)) | Find My Device web/app (other Wear OS guides: "Play sound" rings at full volume for 5 min even on silent, [AT&T guide](https://www.att.com/device-support/article/wireless/000104803/Google/sms:)) | Watch must be connected to the phone, or online | Disabled on this watch. |
| Apple Find My | Sound after a short delay, gets louder, plays about 2 min, **plays even in Silent mode or muted**; if offline it plays the next time the device connects ([iCloud guide](https://support.apple.com/kb/PH2699)) | Family Sharing members see each other's devices when they choose to share ([Find My setup](https://support.apple.com/guide/icloud/set-up-find-my-mmfc0f0c67/icloud)) | Wi-Fi/cellular, Bluetooth via iPhone | Delayed ring on reconnect. |
| Samsung SmartThings Find, Galaxy Watch | Ring only while the phone and watch are connected over Bluetooth or a network ([Samsung](https://www.samsung.com/us/support/answer/ANS10003624)) | Needs Wi-Fi or mobile data; must be switched on **before** it is lost ([Samsung](https://www.samsung.com/uk/support/mobile-devices/how-to-find-your-galaxy-watch-when-it-is-lost/)) | | Opt-in in advance. |
| Verizon Gizmo Watch (kids) | Parent taps "Find Gizmo": if the watch is on, it plays a tone until found ([Verizon](https://verizon.com/about/parenting/3-ways-to-use-gizmo-watch-3)) | Approximate position, refresh on demand ([GizmoHub terms](https://www.verizon.com/support/gizmohub-app-terms/)) | LTE | Only guardians/caregivers can locate; buddy contacts can't ([user guide](https://ss7.vzw.com/is/content/VerizonWireless/Catalog%20Assets/Devices/Gizmo/Gizmowatch%20UG/gizmo-watch-3-vz-ug.pdf)). |
| Gabb Watch 3 (kids) | Gabb Watch 2 had a "Find" sound from the parent account ([Gabb](https://gabb.com/blog/gabb-watch-2-guide/)) | Automatic every 15 min, less when stationary; manual "Locate" refresh ([MyGabb](https://gabb.com/support/watch/mygabb-app-parental-controls-gabb-watch-3), [community](https://discussions.gabb.com/discussion/24/no-live-tracking-on-gabb-watch-3)) | LTE | Fails with dead battery or low signal ([troubleshooting](https://gabb.com/support/watch/gabb-watch-3-troubleshooting)). |

Common pattern: a guardian-only **ring until found** with a stop on both ends, a bounded ring time (about 2-5 min), loud even when silenced, plus an **approximate location with a timestamp**. Continuous tracking is a separate, opt-in feature everywhere. Kids' watches limit who may locate.

## 2. What a custom app can do on the Pixel Watch 2

Pixel Watch 2 runs Wear OS 6 (Android 16) since October 2025, and 6.1 since December 2025 ([9to5Google](https://9to5google.com/2025/10/08/pixel-watch-wear-os-6-update/), [9to5Google 6.1](https://9to5google.com/2025/12/09/pixel-watch-december-2025-update/)). The app targets SDK 35, min SDK 30.

### Loud ringing
- Play on the **alarm stream** (`AudioAttributes.USAGE_ALARM`), as bunnyOS alarms already do (`alarms/AlarmPlaybackService.kt`). Alarm audio is independent of ringer/notification volume and is allowed through the usual Do Not Disturb modes that let alarms through ([AOSP DND](https://source.android.com/docs/core/display/dnd)). Notification sounds tagged USAGE_ALARM do **not** bypass DND: AOSP downgrades non-alarm usage ([e/OS AOSP commit](https://gitlab.e.foundation/e/os/android_frameworks_base/-/commit/cb7d29269102d821fb4e3e531e3f34db8f7a2d85)), so the sound must come from our own `MediaPlayer`, not a notification channel.
- Volume: `AudioManager.setStreamVolume(STREAM_ALARM, max)` while ringing, restore the previous level afterwards. No special permission for the alarm stream. A "total silence" DND or Theatre/Bedtime mode can still silence alarms: documented as a limit; vibration still runs.
- Full bypass of DND would need `ACCESS_NOTIFICATION_POLICY` and changing the interruption filter. Rejected: changing the child's DND is invasive and the alarm stream is enough for the normal modes.

### Screen, light and vibration
- No camera, so **no flashlight** on Pixel Watch 2. Instead: full-brightness flashing screen (`WindowManager.LayoutParams.screenBrightness = 1f`) on a ring screen that shows over the lock screen, plus a repeating strong vibration on `USAGE_ALARM`.
- To show the ring screen: a full-screen-intent notification (`USE_FULL_SCREEN_INTENT`, already declared). Since Android 14 it is only granted by default to calling and alarm apps; check `NotificationManager.canUseFullScreenIntent()` ([AOSP FSI limits](https://source.android.com/docs/core/permissions/fsi-limits)). bunnyOS is sideloaded and already rings alarms this way. Also, bunnyOS is the watch's HOME app, and the existing alarm service starts its activity through the pending intent with background-activity-start allowed when the screen is already awake.

### Getting the command to the watch
- **FCM high-priority data message** (already used for voice notes, `TalkPushService`). Receiving one is an exemption that lets the app start a foreground service from the background ([FGS background start](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start)).
- FCM **deprioritises** high-priority messages that do not lead to a user-visible notification, judged over 7 days per app instance ([FCM priority](https://firebase.google.com/docs/cloud-messaging/android/message-priority)). Every find push must therefore show a notification. The ring notification does. A silent "locate only" command would not.
- FCM advises against calling back to the server before acting, on slow networks ([FCM priority](https://firebase.google.com/docs/cloud-messaging/android/message-priority)). Trade-off taken: the push carries only an opaque id; the watch starts its foreground ring service first (so the exemption is used at once) and then fetches the command over the authenticated API. A forged or replayed push therefore cannot ring the watch. The fetch is one small request.
- Alternatives: polling BunnyTalk (rejected: battery, and the design rule of no continuous client polling); a long-lived socket (rejected: battery, Wear OS kills idle connections, needs a new server component). While a ring is active, the watch polls briefly (every 4 s, at most the ring time) so a parent's Stop arrives even when a push is slow.

### Network paths
- Wear OS sends traffic through the paired phone over Bluetooth when connected, otherwise Wi-Fi (or LTE where present) ([network access](https://developer.android.com/training/wearables/data/network-access)). This watch is Wi-Fi only: a lost watch away from known Wi-Fi and away from the phone **cannot be reached**. Nothing a custom app can change.
- FCM keeps its own connection through Google Play services, so no extra connection is needed.

### Location
- Platform `LocationManager` with `FUSED_PROVIDER` (API 31+) is already used by bunnyOS (`location/LocationScreen.kt`, `weather/DeviceLocation.kt`); no new library (play-services-location is not a dependency and is not needed).
- One-shot fixes (`getCurrentLocation`) are the cheap path; higher accuracy costs more battery; Wear guidance is at most one request a minute and a timeout ([Wear location](https://developer.android.com/training/wearables/apps/location-detection), [battery](https://developer.android.com/develop/sensors-and-location/location/battery/optimize)).
- Permissions: `ACCESS_FINE_LOCATION`/`COARSE` are declared and requested by the Location page. They are **while-in-use**. A foreground service started from the background cannot use them, even under the FCM exemption, unless the app holds `ACCESS_BACKGROUND_LOCATION` ([FGS restrictions](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start)). The ring screen is a visible activity, so while it is showing the app is in the foreground and a fix is allowed. Decision: the location fix is taken by the visible ring screen; no background location permission.
- Last known fix (`getLastKnownLocation`) is free and immediate, and is reported first, then a fresh fix if one arrives within 30 s.

### Battery and last seen
- Battery level from `BatteryManager.BATTERY_PROPERTY_CAPACITY` and charging state from the sticky `ACTION_BATTERY_CHANGED`; free.
- "Last seen" needs no new traffic: the server stamps the watch device row whenever the watch makes any authenticated request (message sync, voice switch read, push registration), and the watch adds its battery level to those requests in a header.

## 3. Safety and privacy for a child's watch
- **Only parents** can ring or see location: the BunnyTalk parent session (PWA cookie) is required; the watch token cannot send commands. Same rule as Gizmo.
- **Rate limits** per parent and overall, so a stuck button or a stolen phone cannot ring the watch all day.
- **Audit trail**: each ring records who, when, and how it ended (found on the watch, stopped by a parent, timed out, unreachable). Both parents see it.
- **No location sharing**: location is stored on the family server only, encrypted with the existing database key, only the latest fix, deleted after 7 days. No map tiles, no geocoding, no third-party service. The parent page shows coordinates and accuracy; "distance from me" is computed in the browser from the phone's own location.
- **The child sees it**: the watch shows who is looking for it; nothing happens silently.
- No microphone, no camera, no continuous tracking.

## 4. Failure cases

| Case | What happens |
|---|---|
| Watch off or battery dead | Push is held by FCM; the server's ring request expires after 10 min so a watch switched on hours later does not ring. Parent page shows last seen and last battery. |
| No network (out of Wi-Fi, phone away) | Same as off. Parent sees "Waiting for the watch" then "The watch did not answer". |
| Battery low | Rings anyway (short, bounded). Reported battery shown to the parent. |
| Volume muted / silent | Alarm stream at maximum, restored after. |
| DND total silence, Theatre mode | May be silent; vibration and screen still run. Documented limit. |
| App killed / force-stopped | FCM does not deliver to a force-stopped app. Normal process death is fine: FCM starts the service. |
| Push deprioritised | Avoided by always showing a notification. |
| Notifications blocked | FCM data still arrives; full-screen intent may not show: the service still rings and vibrates. |
| Location permission not granted, or location off | Ring works; parent sees "Location is off on the watch". |
| Parent stops while the watch is offline | The pending ring is cancelled on the server; the watch stops on its next poll or at the 2-minute cap. |
