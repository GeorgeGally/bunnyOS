# Music

The music page has three sources. The small text at the bottom of every idle screen switches between them: Demo tunes, My music, YouTube Music, round again. The page starts in the last one picked; the first time it starts in My music when songs are on the watch, then YouTube Music when it is installed, then the demo tunes.

## Add your own songs (My music)

Put audio files in the app's Music folder on the watch. Formats: mp3, m4a, ogg, flac (wav, aac and opus work too).

```
adb -s <watch> push *.mp3 /sdcard/Android/data/com.bunnyos/files/Music/
```

No permission is needed, the folder is created on first launch, and songs show up the next time the music page opens. Titles and artists come from the file's tags; a file with none is named from its file name (`Artist - Title.mp3`). Cover art comes from the file, otherwise a soft generated cover is used.

It keeps playing when you leave the page, the song and position are remembered across restarts, a finished song moves on to the next and the list loops. Next and Previous work (Previous restarts a song that has been going more than 3 seconds). The page has no scrubber, shuffle or repeat control, so none are built.

A phone-side route (sending songs from a phone over the Wear OS data layer) is not built: it needs a phone companion app, and there is none.

## Pair YouTube Music

bunnyOS cannot log into YouTube. The YouTube Music app for Wear OS signs in with the watch's Google account; bunnyOS only controls that app's media session, the same way the system media controls do. Nothing is played by bunnyOS itself, and it cannot search, browse or start a song, only play, pause, skip and show what is playing.

The YouTube screen walks the steps in order and shows only the first one missing, with one big button:

1. Get the app: Install opens the YouTube Music listing in the watch's Play Store.
2. Allow access: Allow opens Notification access (or, when the watch has no such screen, Settings) so bunnyOS can see the app's media session. bunnyOS ignores every notification. If the watch has no such screen, grant it from a computer:
   `adb -s <watch> shell cmd notification allow_listener com.bunnyos/com.bunnyos.music.MusicListenerService`
3. Open app: Open app starts YouTube Music; sign in there, start a song, and bunnyOS shows it with play, pause, skip and the up-next list.

When the page comes back to the front the steps are checked again, so it moves on by itself after the store or Settings.

Google's terms and the app's own behaviour limit third-party playback: YouTube Music streams are only served to the official app, and what the session offers (queue, skip, art) is whatever that app publishes.
