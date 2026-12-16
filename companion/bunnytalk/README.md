# BunnyTalk local synthetic pilot (BT0a)
Not production, not school-ready. The API accepts only the exact built-in generated test tone, never a real recording. No push delivery or physical independent network proof yet. Do not expose this service outside loopback, configure a reverse proxy or use real credentials/child data. No native phone app. Node 22.13+ required (built-in node:sqlite).
```sh
cd companion/bunnytalk
node --test server.test.mjs
export BUNNY_PILOT=synthetic
export PILOT_KEY=$(openssl rand -hex 32)
export PILOT_CHILD=$(openssl rand -hex 32)
export PILOT_PARENT_A=$(openssl rand -hex 32)
export PILOT_PARENT_B=$(openssl rand -hex 32)
node server.mjs
```
Keep the key/tokens securely outside Git; reusing existing database with new key will make old notes unreadable. Open http://127.0.0.1:8787 in browser; enter a parent token. For child simulation:
```sh
BASE=http://127.0.0.1:8787/pilot/v1
curl -fsS -H "Authorization: Bearer $PILOT_CHILD" "$BASE/fixture" -o /tmp/bunny-tone.wav
curl -fsS -X POST -H "Authorization: Bearer $PILOT_CHILD" -H "Content-Type: audio/wav" -H "X-Client-Id: $(uuidgen | tr A-Z a-z)" -H "X-Recipients: parent-a,parent-b" --data-binary @/tmp/bunny-tone.wav "$BASE/messages"
curl -fsS -H "Authorization: Bearer $PILOT_CHILD" "$BASE/messages"
```
The PWA stores pending synthetic note IDs in IndexedDB, sends only on explicit action/reopen/reconnect, uses same-origin cookie and no API cache. Acknowledges actual playback end; intentionally does not claim persisted inbox delivery because inbox is memory-only. Service worker caches only static shell. Sessions expire after 24h/restart. No microphone, push, enrollment, revocation, real codec support, deletion UI, production watch UI, production security or physical-device testing yet. See plan R2 for release gates. Data expires on next request; this is not a scheduled production deletion mechanism.

## Wear OS debug probe
Build `./gradlew :app:assembleDebug` from repository root; install on a development watch/emulator only. With local pilot server running, `adb reverse tcp:8787 tcp:8787` then `adb shell am start -n com.bunnyos/.talk.TalkPilotActivity`. Enter generated child test token directly in activity; never pass in ADB intent extras or logs. Send to either/both parent test sessions, manually refresh, play parent reply. Debug-only loopback cleartext exception; release unchanged. Pending ID survives retry within activity only (not reboot); production outbox still required. This is a wired/ADB transport probe, not standalone Wi-Fi or push proof. Remove reverse with `adb reverse --remove tcp:8787` after test.
