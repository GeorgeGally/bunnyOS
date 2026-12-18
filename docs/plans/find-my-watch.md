# Find my watch — plan

**Date:** 2026-12-18 · **Research:** [find-my-watch research](../research/find-my-watch.md)

## Goal
A parent who cannot find the child's watch opens BunnyTalk, taps **Ring**, and the watch rings loudly (even on silent), vibrates and flashes its screen until someone taps it or a parent taps **Stop**. The parent sees when the watch was last online, its battery, and where it was when it last rang.

**Update 2026-12-18 (captain's decision):** a quiet **Locate** and a map are now in scope. See [Locate](#locate). Where this section and the older text differ, Locate wins.

## Non-goals
- Geofences, school-zone alerts. (Tracking and a 14-day history came later, switched on by a parent: [location tracking](location-tracking.md).)
- Geocoding, map SDKs or API keys.
- Lost mode, remote wipe, lock.
- Reaching the watch with no Wi-Fi and no phone nearby (Wi-Fi watch: impossible).

## Decisions
| Decision | Reason |
|---|---|
| Command reaches the watch by FCM high-priority data push carrying only `findId` | Already wired (`TalkPushService`); exempt from background service start limits; no polling. |
| Watch starts the ring service at once, then fetches the command with its token | Uses the FCM exemption before any network call; a forged or replayed push cannot ring the watch. |
| Short polling (4 s) only while ringing | Lets a parent's Stop reach the watch even when a push is slow; bounded by the 2-minute ring cap. |
| Ring on the alarm stream, alarm volume at max, restored after | Plays on silent and through ordinary DND; no DND changes. Reuses the alarm player. |
| 2-minute ring cap; ring requests expire after 10 min | Matches Apple/Google practice; a watch that comes back online hours later does not ring. |
| While ringing, the fix is taken by the visible ring screen; for Locate, by a foreground service of type location | The ring works without background location; Locate needs it. |
| Last seen stamped on any authenticated watch request; battery sent in an `X-Bunny-Battery` header | No new traffic. |
| Location stored encrypted, latest only, 7 days | Least data; same key as the rest of the database. |
| Parents only, rate limited, audit trail | Child-safety; both parents see every ring. |
| Still map of OpenStreetMap tiles, loaded by the browser; distance computed in the browser | No key, no SDK; the family server never talks to a map service. |

## Parent flow (BunnyTalk PWA)
A new **Find** tab (watch icon) in the bottom nav. For each paired watch, one card:
- Watch face and name; "Online 2 min ago" (last seen) and battery percent.
- One large **Ring** button. While ringing: "Ringing…" state and the button becomes **Stop**.
- After a ring: how it ended ("Found on the watch 14:02", "Stopped by Mum", "The watch did not answer").
- **Locate**, and the map it fills: see [Locate](#locate).
- Recent rings and locates (who, when, outcome), last 10.

The page refreshes every 2-3 s only while a ring or locate is open and the page is visible; otherwise on open/resume.

## Watch flow
1. FCM data `{findId}` arrives → `TalkPushService` validates the id and starts `FindRingService` (foreground, `mediaPlayback`).
2. The service shows an alarm-category ongoing notification with a full-screen intent to `FindRingActivity`, starts the loud loop and vibration, then fetches `GET /api/v1/find/pending`.
3. If the server says there is no live ring with that id, it stops at once. If there is one, it reports `ringing` with battery.
4. `FindRingActivity`: bright flashing screen, "Mum is looking for your watch", **I found it** button (a tap anywhere also stops). While visible it gets a location (last known at once, a fresh fix within 30 s) and reports it.
5. Every 4 s the service polls `find/pending`; if the parent stopped it, it stops. After 2 minutes it stops itself and reports `timeout`.
6. On a tap it reports `found`. Alarm volume is restored.

Without FCM configured (debug builds, emulator), a debug-only broadcast `com.bunnyos.find.DEBUG_PUSH` runs the same code path as the push.

## Protocol
All under `/api/v1`, existing auth (parent cookie, watch bearer), origin checks and JSON limits.

| Method/path | Who | Body / answer |
|---|---|---|
| `POST find` | parent | `{action:"ring"|"stop"}` → `{find}`; ring 409 `no_watch` if no paired watch; 429 on limits |
| `GET find` | parent | `{watch:{lastSeen,battery,charging,location:{lat,lon,accuracy,at}|null,locationOff}, active:{id,by,created,state}|null, recent:[{id,by,created,ended,outcome}]}` |
| `GET find/pending` | watch | `{find:{id,by,created}}` or `{find:null}` |
| `POST find/:id/report` | watch | `{state:"ringing"|"found"|"timeout"|"failed", battery?, charging?, location?:{lat,lon,accuracy,at}, locationOff?}` |

Push payload to the watch: FCM data `{findId}` with `android.priority=high`, TTL 10 min. Push to parents when the watch reports `found` is not in this version (the open page shows it).

States of a ring: `sent` → `ringing` → `found` | `stopped` | `timeout` | `expired` (no answer in 10 min). Only one active ring at a time; a new Ring while one is active returns the active one.

## Permissions (watch)
Already declared: `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `USE_FULL_SCREEN_INTENT`, `VIBRATE`, `WAKE_LOCK`, `POST_NOTIFICATIONS`, `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`. Nothing new. Locate adds `FOREGROUND_SERVICE_LOCATION` and `ACCESS_BACKGROUND_LOCATION`.

## Locate
A parent taps **Locate**; the watch takes one position fix without sound, vibration or screen, and the page draws it.

**Flow.** `POST find {action:"locate"}` records it and pushes `{findId}` (TTL 2 min). The watch starts `FindRingService` in the foreground with a quiet, low-importance notification, fetches `find/pending`, and finds the request in the separate `locate` field. It switches to a foreground service of type location, reports `locating`, asks every provider once with high accuracy (30 s at most; the first fix within 25 m wins, otherwise the best), reports `location` and stops.

**Protocol additions**
- `GET find/pending` → `{find, locate}`. A watch app from before Locate reads only `find`, so it never rings for a locate; the parent sees "did not answer".
- `POST find/:id/report` for a locate: `{state:"locating"}`, `{state:"location", location}`, or `{state:"failed", reason:"off"|"permission"|"no_fix", location?}`. With `no_fix` the last known position may come along, keeping its own time; it never replaces a newer one.
- `GET find` adds `locating` per watch, and `kind` and `reason` per entry.

**States.** `sent` → `locating` → `located` | `failed` | `timeout` (a minute after the watch started) | `expired` (not fetched in 2 min). A report after the end stores nothing. A ring and a locate can be open together; Stop ends only the ring.

**Who and how often.** Parents only. 10 per parent per 10 min and 30 per hour overall, counted apart from rings. Every locate is kept 30 days in `finds` with who and when, and is in the recent list both parents see. `finds` gains the columns `kind` and `reason`; an existing database is upgraded at start.

**Map.** `web/map.js` places OpenStreetMap tiles around the watch with a pin, the accuracy circle and, when the phone shares its position and is near, a dot for the parent. Attribution is on the map. Tiles live only in the browser's own cache, never in the service worker. OpenStreetMap sees the phone's address, the site name (its policy requires a referrer) and which tiles were asked for, so roughly the area; it gets no account, name or exact position. The security policy allows images from `tile.openstreetmap.org` only. **Open in Maps** opens the watch's own pin: a Google Maps web link, and on Android a labelled `geo:` intent with that link behind it. There is no link without a stored fix.

**Background location on the watch.** The FCM push may start a foreground service, but Android 14 and later refuse type location to an app in the background unless it holds `ACCESS_BACKGROUND_LOCATION`. The watch asks for it once a parent switches [location tracking](location-tracking.md) on. For Locate alone, grant it over adb, after installing a build that declares it:

```sh
adb shell pm grant com.bunnyos android.permission.ACCESS_FINE_LOCATION
adb shell pm grant com.bunnyos android.permission.ACCESS_COARSE_LOCATION
adb shell pm grant com.bunnyos android.permission.ACCESS_BACKGROUND_LOCATION
adb shell cmd location set-location-enabled true
# Check: FINE_LOCATION must say "allow", not "foreground".
adb shell appops get com.bunnyos FINE_LOCATION
# Only if it still says "foreground":
adb shell appops set com.bunnyos FINE_LOCATION allow
```

The grant survives updates with `adb install -r`, not an uninstall. To take it back: `adb shell pm revoke com.bunnyos android.permission.ACCESS_BACKGROUND_LOCATION`. Without it Ring still works and the parent reads "The watch does not let Bunny use location".

**Not certain until tried on the real watch:** delivery of the push in deep sleep, a first fix indoors within 30 s, and whether FCM lowers the priority of pushes whose notification is this quiet (Locate would then be slow or expire).

## Data stored and retention (server)
- `finds`: id, requested by (member), created, state, ended, outcome. 30 days, then deleted.
- `watch_status` (one row per watch device): last seen, battery, charging, location sealed with AES-GCM (AAD = device id), location time, location-off flag. Location cleared after 7 days. Row deleted when the device is revoked or the family is reset; included in key rotation.
- Nothing about finds is logged with tokens; no location in logs.

## Security
- Parent-only commands (`parent(m)` and `kind==='pwa'`), origin check on mutations (existing).
- Rate limits: `find:<device>` 10 per 10 min per parent; `find` 30 per hour overall; watch report 120 per 10 min per device.
- The watch accepts only a ring it fetched itself with its own token; the push id must match.
- Input validation: lat −90..90, lon −180..180, accuracy 0..100000, battery 0..100, times within the last day.

## Test plan
- Server unit tests (`family.test.mjs`): parent-only, ring/stop/report/found lifecycle, expiry, rate limit, last seen and battery header, location encryption at rest and 7-day clearance, revoke deletes status, push payload carries only the id.
- Browser test (`find.browser.test.mjs`, Playwright, already a dev dependency): Find tab shows watch status, Ring → Stop, location and outcome rendering.
- Watch unit tests (`FindLogicTest`): parse pending/command JSON, report JSON, state decisions, bounds.
- Emulator end-to-end (`tools/find/e2e-find.sh`, emulator-5554, mock BunnyTalk on https localhost): parent Ring → watch rings (alarm stream active, volume at max, ring screen shown) → tap stops and reports found; second ring → parent Stop → watch stops. Screenshots and server log kept outside the repo.

## Risks
- Real FCM delivery, DND/Theatre/Bedtime behaviour, and the full-screen intent on a locked Pixel Watch 2 can only be confirmed on the real watch.
- `USE_FULL_SCREEN_INTENT` could be revoked by the system; the ring still sounds, and the notification still shows.
- Location while the screen is off may take long or fail indoors; last known fix is sent first.
- A force-stopped app receives no FCM.

## Task list
1. Commit research and this plan.
2. Server: tables, `find` endpoints, push of `{findId}`, last seen and battery header, cleanup, revoke/reset/rotate-key coverage. Tests.
3. Adapter: FCM payload for finds (TTL 10 min).
4. PWA: Find tab and panel, styles, browser test.
5. Watch: `FindApi`/logic, `FindRingService`, `FindRingActivity`, push hook, battery header on every request, debug push receiver. Unit tests.
6. Mock server and emulator e2e script; run on emulator-5554.
7. Docs: BunnyTalk README section; deploy notes.
