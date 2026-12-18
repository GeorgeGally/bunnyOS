# Find my watch — plan

**Date:** 2026-12-18 · **Research:** [find-my-watch research](../research/find-my-watch.md)

## Goal
A parent who cannot find the child's watch opens BunnyTalk, taps **Ring**, and the watch rings loudly (even on silent), vibrates and flashes its screen until someone taps it or a parent taps **Stop**. The parent sees when the watch was last online, its battery, and where it was when it last rang.

## Non-goals
- Continuous tracking, location history, geofences, school-zone alerts.
- A silent "locate only" command (would need `ACCESS_BACKGROUND_LOCATION`, and FCM deprioritises pushes without a visible notification). Can be revisited with the captain.
- Map tiles, geocoding or any third-party service. Coordinates only.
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
| Location fix taken by the visible ring screen | While-in-use permission is valid then; no background location permission. |
| Last seen stamped on any authenticated watch request; battery sent in an `X-Bunny-Battery` header | No new traffic. |
| Location stored encrypted, latest only, 7 days | Least data; same key as the rest of the database. |
| Parents only, rate limited, audit trail | Child-safety; both parents see every ring. |
| Coordinates plus "distance from me" computed in the browser | No third-party maps. |

## Parent flow (BunnyTalk PWA)
A new **Find** tab (watch icon) in the bottom nav. For each paired watch, one card:
- Watch face and name; "Online 2 min ago" (last seen) and battery percent.
- One large **Ring** button. While ringing: "Ringing…" state and the button becomes **Stop**.
- After a ring: how it ended ("Found on the watch 14:02", "Stopped by Mum", "The watch did not answer").
- Last location: latitude, longitude, accuracy and time. **Distance from me** asks the phone for its own location once and shows "About 40 m north-east" locally. On Android a **Open in Maps** `geo:` link opens the phone's own map app.
- Recent rings (who, when, outcome), last 10.

The page refreshes every 3 s only while a ring is open and the page is visible; otherwise on open/resume.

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
Already declared: `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `USE_FULL_SCREEN_INTENT`, `VIBRATE`, `WAKE_LOCK`, `POST_NOTIFICATIONS`, `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`. Nothing new. No background location.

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
