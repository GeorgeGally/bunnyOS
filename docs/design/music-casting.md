# Music — getting sound to a Google speaker

**Date:** 2026-12-11
**Question:** can bunnyOS on the Pixel Watch 2 play music out of a Google / Nest speaker?

## Status

**Casting from the watch is not possible today. A Bluetooth route to the speaker is the realistic path and is untested.** The Music page does not offer a "Play on" picker, because no real list of speakers is available to it.

## What was checked

| Check | Where | Result |
|---|---|---|
| `MediaRouter2` routes (live audio, remote playback, Cast category), 6 s scan | emulator, bunnyOS debug build (`--ez musicroutes true`) | one route only: `Phone` (built-in, `LIVE_AUDIO` + `LOCAL_PLAYBACK`). No Cast or remote routes. |
| System media output switcher, `com.android.settings.panel.action.MEDIA_OUTPUT` | emulator | resolves to the system app `com.google.android.wearable.media.sessions` (`OutputSwitcherActivity`). It opens and offers Bluetooth pairing ("Connect headset with this watch…", "Pair new device"). Screenshot on the review board. |
| Same switcher intent | real watch, read-only `cmd package query-activities` | resolves to the same system package. Not opened. |
| Real watch packages, read-only `pm list packages` | real watch | Android 15 / API 35. YouTube Music (`com.google.android.apps.youtube.music`) and the Google Home app (`com.google.android.apps.chromecast.app`) are installed. |
| Notification-access settings screen (`ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS`) | emulator and real watch, read-only | resolves on **neither**. A grown-up has to grant music access over adb (see below). |

Nothing was installed on the real watch and no watch setting was changed.

## What is genuinely possible

1. **Bluetooth to the Nest speaker (best bet, untested).** Put the Nest speaker in pairing mode from the Google Home app on a phone (device → Settings → Audio → Paired Bluetooth devices → Enable pairing mode), then pair it to the watch from the system output switcher or Bluetooth settings. Wear OS then sends media audio to it like headphones, for YouTube Music and for bunnyOS's own demo tunes. Google documents Nest pairing for "mobile devices" and says nothing about watches, so this needs a real test on this watch and speaker.
2. **Wear OS system output switcher.** Wear OS 5+ has one, and both the emulator and the real watch resolve it. It lists only local outputs: watch speaker, Bluetooth and LE audio devices. It does not list Cast devices.
3. **Cast is not available on the watch.** The Cast SDK documentation never mentions Wear OS. `MediaRouter2` found no Cast routes on the emulator. No Google documentation says YouTube Music can cast from a watch. The Google Home watch app offers device controls, not casting. Reports describe a newer "remote media routing" feature in later Wear OS releases that controls the *phone's* casting from the watch. It is unconfirmed for Pixel Watch 2 and needs a phone, so it does not fit a phone-free watch.
4. **Wear OS output rules.** Media apps on Wear OS are expected to play through Bluetooth headphones or speakers. Targeting API 35+ also allows the watch's built-in speaker. The demo tunes play through whatever the system media route is.

## Recommendation

- Do **not** build a Cast feature. Revisit only if a first-party watch Cast route appears.
- Test the Bluetooth route on the real watch with the real Nest speaker, with a grown-up present: pair, play YouTube Music, play the demo, and check reconnection after the speaker sleeps.
- If it works, the Music page needs no change: audio follows the system route. A "Play on" button that opens the system switcher is easy to add, but it would put Google UI in front of Charlotte. Keep pairing a grown-up task unless the captain wants the button.

## Grown-up setup for the YouTube Music remote

The page reads YouTube Music's media session through a notification listener that ignores every notification. Access is granted once over adb, because the watch has no settings screen for it:

```
adb shell cmd notification allow_listener com.bunnyos/com.bunnyos.music.MusicListenerService
```

Revoke with `disallow_listener`. Without access the page shows "Ask a grown-up / to switch on music".

## Proven and unproven

| Claim | Status |
|---|---|
| Music page, demo tunes, crown up-next wheel, volume arc, play/pause/next/previous | proven on the emulator (live input and screenshots) |
| Reading a media session and sending transport actions through `MediaSessionManager` + the listener | proven on the emulator against bunnyOS's own demo session (`--es music ytdemo`, listener granted, pause landed and the session reported `PAUSED`) |
| The same against YouTube Music | **unproven**: YouTube Music is not on the emulator and nothing was installed on the watch. Its metadata, artwork, queue and supported actions are YouTube Music's choice. |
| Up-next queue from YouTube Music | **unproven**: the wheel only shows a queue if the session publishes one; otherwise the crown gives a small bounce |
| Sound from a Google / Nest speaker | **unproven**: Cast is unavailable. Bluetooth is plausible but untested. |

## Sources

- Wear OS audio and output switcher: https://developer.android.com/training/wearables/apps/audio
- Horologist output switcher constants: https://github.com/google/horologist/blob/main/media/audio/src/main/java/com/google/android/horologist/audio/OutputSwitcher.kt
- `MediaRouter2`: https://developer.android.com/reference/android/media/MediaRouter2
- YouTube Music on Wear OS: https://support.google.com/wearos/answer/11167087
- Nest speaker Bluetooth pairing: https://support.google.com/googlenest/answer/7381505
- Cast Android sender: https://developers.google.com/cast/docs/android_sender/integrate
