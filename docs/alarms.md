# bunnyOS alarms

Open **Alarms** from the watch launcher or by moving to the Alarms page immediately after Clock with the side button or a horizontal swipe. Add an alarm, tap the time to edit it, and swipe the hour or minute vertically. Tap a column to use the crown for that column. Choose Sound to browse Bunny, Rooster and Trumpet. Tapping the character plays a preview; the arrows also preview the next sound. Repeat offers Once, Every day, Weekdays and individual days. Save enables the alarm. The switch cancels both normal and snoozed occurrences when turned off. Edit an alarm and tap the trash icon to delete it.

The compact screens use the existing Fredoka typeface, cream on black, orange for selected controls, and one primary action at the lower edge. Time, sound and ringing each fit the small round display. Lists scroll between a fixed header and footer.

All sounds are bundled WAV files. Bunny says "Get up! Get up!" using a prerecorded, slightly raised voice. Rooster is a real CC0 recording by BenjaminNelan, with natural pitch, short fades, 6 dB peak headroom and a 1.5-second pause, and Trumpet is an original short C-major fanfare. `tools/generate-alarm-sounds.py` records the bunny/trumpet recipe. `tools/prepare-rooster-sound.py` prepares the recorded crow; its source and license are in `tools/audio-sources/README.md`. Playback uses the watch's alarm volume and leaves that volume setting unchanged. Preview stops on navigation or when the app loses visibility.

## Delivery

AlarmManager schedules exact, user-visible alarm-clock events independently of the app UI. A receiver starts foreground playback with looping alarm audio, vibration and notification actions. Five-minute snooze is persisted; one-time alarms disable after firing, and repeat alarms schedule their next occurrence. Boot, clock, timezone and package-update broadcasts restore schedules. Duplicate or stale delivery tokens are ignored. Unanswered alarms stop after five minutes.

Wear OS does **not** support full-screen alarm notifications. Sound and vibration work while asleep; open the alarm notification or bunnyOS to reach the custom Snooze and I'm up controls. See [Google's Wear OS notification documentation](https://developer.android.com/training/wearables/notifications). This implementation does not request an unsupported full-screen permission or promise to force the custom screen over other apps.

Notifications are requested when first saving an enabled alarm. Granting permission finishes that save automatically. API 33+ uses USE_EXACT_ALARM for the alarm clock feature. API 31–32 requests special alarm access if needed.

## Verification

Ported onto `origin/main` at `0a51bb8466280e7fddb384bbd4ff035cce6261e7` in the isolated `codex/alarms-current` worktree. The debug APK builds and all 77 unit tests pass, including nine alarm schedule tests for rollover, weekdays, disabled alarms, snooze, timezone and daylight-saving changes.

```
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

Lint reports three pre-existing API-31 usage errors in `face/Chrono.kt` and `compass/CompassScreen.kt`. A clean archive of the same main commit reproduces those exact three errors. There are no alarm-specific lint errors. The debug manifest repeats the alarm playback type because this lint version checks the debug source manifest independently of its merged main declarations.

The port was installed only on the dedicated `bunnyos_alarms` AVD, on emulator port 5586. A stored test alarm fired with the display asleep; diagnostics confirmed a foreground mediaPlayback service and looping alarm-stream audio. Opening the current MainActivity showed the ringing overlay. Dismissing it stopped playback and revealed the current clock page underneath. The Alarms page also renders inside the current eight-page app pager, immediately after Clock.

The installed APK was pulled back from that emulator and its SHA-256 matched the worktree build byte for byte: `52e0fa261e0d4f5f44c40cc5dfec0ed484b923407feee46365aacd8776165110`. Existing main-checkout emulators were not updated.

Earlier alarm acceptance also verified persisted five-minute snooze, survival after process kill/restart, first-save notification permission approval, sound previews and layouts at 192dp. Physical Pixel Watch 2 speaker quality, reboot delivery and battery behavior still need device acceptance.

## Current checkout

Alarm work is isolated in `codex/alarms-current`, based on current `origin/main`. Only alarm files and small manifest, page-registry and ringing-overlay additions are carried over. The old branch's MainActivity, watch face, games and build configuration are not imported. Emulator acceptance uses the separate `bunnyos_alarms` AVD only.
