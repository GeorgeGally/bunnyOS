# Music

The music page has three sources. The small text at the bottom of every idle screen switches between them: Demo tunes, My music, YouTube Music, round again. The page starts in the last one picked; the first time it starts in My music when songs are on the watch, then YouTube Music when it is installed, then the demo tunes.

## Add your own songs (My music)

Put audio files in the app's Music folder on the watch. Formats: mp3, m4a, ogg, flac (wav, aac and opus work too).

```
adb -s <watch> push *.mp3 /sdcard/Android/data/com.bunnyos/files/Music/
```

No permission is needed, the folder is created on first launch, and songs show up the next time the music page opens. Titles and artists come from the file's tags; a file with none is named from its file name (`Artist - Title.mp3`). Cover art comes from the file, otherwise a soft generated cover is used.

It keeps playing when you leave the page, the song and position are remembered across restarts, a finished song moves on to the next and the list loops. Next and Previous work (Previous restarts a song that has been going more than 3 seconds). The page has no scrubber, shuffle or repeat control, so none are built.

## Songs from a parent

A parent adds songs on the Music tab of the family page (Bunny, `companion/bunnytalk/production/web`), from a phone or a computer: mp3, m4a, aac, wav or ogg, up to 25 MB each, 120 songs and 1 GB per family (the server's `BUNNY_SONGS_MAX` and `BUNNY_SONGS_MB`). The watch has no song limit of its own: it takes the whole library. Only songs the family owns. Titles and artists come from the file's tags, or its file name (`Artist - Title.mp3`); the parent can rename or delete a song there.

The server decodes each song in the same sandbox as voice notes (anything that is not audio is refused), stores it as AAC (44.1 kHz stereo, 128 kbps, the format watches decode in hardware) sealed with the database key, and pushes the new library version to the paired watch over FCM. Only the watch's own token can download a song.

On the watch (`SongSync`, `SongLibrary`): a push makes the watch read the list on any connection, so deletes and renames apply at once. Songs are fetched only on Wi-Fi while charging, or straight after a parent presses Send now (good for two hours, still Wi-Fi only); otherwise a job waits for Wi-Fi and the charger, and a 6-hourly job on Wi-Fi and charger catches any missed push. Each song downloads to a hidden `.bunny-<id>.part`, resumes from where it stopped, and is renamed to `bunny-<id>.m4a` only when its size and SHA-256 match the list, so only complete files ever play. The watch stops fetching while less than 1 GB would be left free. Songs pushed by hand are never touched. While fetching, the Music page shows "Getting songs 1 of 3" at the top; after, "2 new songs" until the child plays My music (tapping it switches to My music).

Test on the emulator: `tools/voice/e2e-music.sh --serial emulator-5554` runs the real server locally and checks that a song added on the page arrives on the charger, arrives after Send now off the charger, matches its checksum, plays, and goes when the parent deletes it.

## Asking the Friend

Hold the Friend and say "play a song", "play Dinosaur Stomp", "play The Dumplings", "play something by The Dumplings", "next song", "previous song", "pause", "stop the music", "keep playing", "turn it up" or "turn it down". The watch understands these itself (`SongRequests`). Asked in other words, the sentence goes to the gateway, whose only action is `play` with what to look for; the watch then looks for it the same way. She plays the songs on the watch first, then YouTube Music when it already has a song ready (so it is signed in with Premium), then the demo tunes. A name is looked for in the title, artist, album and file name (songs from a parent have only a title and artist), whole or in part, and only has to be roughly right: accents, "the" and punctuation do not matter. The same artist's other songs play next, then the rest. She says "Here you go!" only once the song is really playing (it starts unheard, then waits for her to finish); when nothing matches she says "I cannot find that one, shall I play something else?", and "yes" plays any song. The name of an app or game ("give me the Magic 8 Ball", "play Ski") always opens it, never a song. Her replies never name the song, because her natural voice is made by the gateway. Music is paused while she listens and speaks, then carries on.

Test on the emulator: `tools/voice/e2e-songs.sh --serial emulator-5554`.

## Pair YouTube Music

bunnyOS cannot log into YouTube. The YouTube Music app for Wear OS signs in with the watch's Google account; bunnyOS only controls that app's media session, the same way the system media controls do. Nothing is played by bunnyOS itself, and it cannot search or browse, only play, pause, skip and show what is playing.

**The account needs YouTube Music Premium.** Without it the watch app shows "Get Music Premium to listen on your watch", never opens a live session, and nothing bunnyOS sends makes it play (seen on the Pixel Watch 2, app 9.50.41, 2026-12-18). Open YouTube Music on the watch once: if it shows that screen, or a sign-in screen, sort that out on the phone first.

The YouTube screen walks the steps in order and shows only the first one missing, with one big button:

1. Get the app: Install opens the YouTube Music listing in the watch's Play Store.
2. Needs access: bunnyOS needs Notification access to see the app's media session. bunnyOS ignores every notification. Wear OS has no screen for it, so there is no button; grant it from a computer:
   `adb -s <watch> shell cmd notification allow_listener com.bunnyos/com.bunnyos.music.MusicListenerService`
3. Nothing playing: Play opens YouTube Music and presses Play there, which asks it to carry on with its last queue (Android does not let it start from the background). Go back to bunnyOS to see the song with play, pause, skip and the up-next list. If no song appears within eight seconds bunnyOS says "Can't play yet" with an Open app button.

When the page comes back to the front the steps are checked again, so it moves on by itself after the store or Settings.

Google's terms and the app's own behaviour limit third-party playback: YouTube Music streams are only served to the official app, and what the session offers (queue, skip, art) is whatever that app publishes.
