# Testing the Friend voice assistant

The watch turns speech into text, sends the text to the gateway, gets a short reply, and speaks it locally. These steps test that without OpenAI, then with the real gateway. Use invented sentences only. Never use a child's recording or real child data.

## 1. Mock gateway

```sh
node tools/voice/mock-gateway.mjs --token mock-token
```

Needs Node 18 or newer, no install. Listens on `127.0.0.1:8789`. The emulator reaches it at `http://10.0.2.2:8789`. For the physical watch add `--host 0.0.0.0` and use your Mac's Wi-Fi address instead.

Start a child sentence with a tag to force a case, no restart needed:

| Tag | Result |
|---|---|
| none | friendly canned reply |
| `[slow]` | reply after 6 s (`--delay-ms` changes it) |
| `[fail]` | `fallback:true`, the watch should use its local speech |
| `[flag]` | moderated kind redirect |
| `[error]` | HTTP 500 |

`POST /v1/speak` streams short speech-like 24 kHz PCM (the same mock the gateway tests use). `--speak-gap-ms 250` sends it slower than it plays and `--speak-stall-ms 1500` stops once in the middle, like a phone hotspot. `--speak-delay-ms 3000` holds it past the watch's 2.5 s limit so the offline voice takes that sentence.

`--mode slow|fail|flagged|error` makes that the default. A wrong token returns 401, a bad body 400. The log shows method, path, status and mode, never text.

Check any gateway in one line (token file path first, URL optional):

```sh
tools/voice/check-gateway.sh /path/to/token-file http://127.0.0.1:8789
tools/voice/check-gateway.sh /etc/bunnyvoice/token https://bunnyvoice.example.invalid
```

Prints `OK healthz=200 talk=200 ...` or `FAIL`. The token is never printed.

To hear what a gateway really sends, save it untouched as a 16-bit WAV, with its peak, RMS, clipping and byte order checked:

```sh
tools/voice/speak-wav.py /path/to/token-file https://bunnyvoice.example.invalid out.wav "An invented sentence." bunny
```

## 2. Emulator

Start the Wear emulator, then:

```sh
tools/voice/e2e-emulator.sh                                   # local mock gateway, includes a slow thinking state
tools/voice/e2e-emulator.sh --gateway-url https://bunnyvoice.example.invalid --token-file ~/bunnyvoice-token
tools/voice/e2e-phrases.sh --gateway-url https://bunnyvoice.example.invalid --token-file ~/bunnyvoice-token   # twelve typed requests: page reached, screenshots, delays
```

It builds a **debug** build and installs it as `com.bunnyos.voicelab`, so the release build on the emulator and other lanes' apps are left alone. Then it shows the Friend with voice off, turns voice on for the run, holds the listening face, types one sentence, and saves screenshots named after the session state (`04-frame-NN-THINKING`, `-SPEAKING`). It prints the state timeline from logcat (LISTENING, THINKING, SPEAKING, IDLE) and fails if one is missing. Everything lands in a fresh folder it prints. Open the PNGs and look at them. `--no-build` reuses the last APK.

The script brings its app back to the front if another lane took focus, and never captures or taps another app. If a run fails because of that, run it again.

Debug-only hooks it uses (a release build ignores all of them):

| What | How |
|---|---|
| Voice on for this run, gateway and token (memory only) | `am start -n com.bunnyos.voicelab/com.bunnyos.MainActivity --es voiceurl URL --es voicetoken T` |
| A child's name for the greeting and the chat (use an invented one) | add `--es voicenames "Nicky"` to the line above. She greets once, then not for 4 hours: `adb shell pm clear <pkg>` starts again |
| Voice off (what a watch without the parent switch does) | `--ez voiceoff true` |
| Type a sentence instead of speaking | `am broadcast -n com.bunnyos.voicelab/com.bunnyos.voice.VoiceDebugReceiver --es text "a child sentence"` |
| Show the listening face for 4 s | same receiver, `--el listenms 4000` |
| Make a real hold "hear" a sentence on the emulator (no recognizer there) | same receiver, `--es holdtext "a child sentence"`; then hold the Friend with `input swipe 227 227 227 227 3000` (finger down 3 s). Listening shows while held, thinking after release. Empty `--es holdtext ""` clears it |

Quote anything with spaces for the device shell, as the script does. With voice off the Friend just plays when tapped; no message is shown. With voice on, a brief tap plays and shows "Hold to talk" the first few times; only holding the Friend listens.

What the emulator cannot prove: real speech recognition and the real microphone. That needs the watch.

## 3. Physical Pixel Watch 2 over Wi-Fi

1. On the watch: Settings, System, About, Versions, tap Build number seven times.
2. Settings, Developer options: turn on ADB debugging and Wireless debugging. Watch and Mac must be on the same Wi-Fi.
3. Wireless debugging, Pair new device. It shows an IP, a pairing port and a six digit code.
4. On the Mac: `adb pair <ip>:<pairing-port>` and enter the code.
5. Back on the Wireless debugging screen, note the connect port (different from the pairing port). `adb connect <ip>:<connect-port>`.
6. `adb devices` must show the watch. If the emulator is also running, add `-s <ip>:<port>` to every command, or `SERIAL=<ip>:<port>` for the scripts.

## 4. Install the release build

```sh
./gradlew :app:assembleRelease
adb -s <serial> install -r app/build/outputs/apk/release/app-release.apk
```

The release build is signed with the debug key, so it installs without a keystore and replaces any earlier `com.bunnyos`. Settings, the Play Store and the Assistant stay disabled if `tools/lockdown.sh` was run; `tools/unlock.sh` restores them.

Open the Friend (the home page). With voice off, tapping plays as before. With voice on, hold the Friend to talk and let go to send.

## 4b. Hear her first

Before testing speech, make sure the voice itself sounds right: `SERIAL=<ip>:<port> tools/voice/say-demo.sh`. See "Hear the Friend's voice" at the end.

## 5. Turn voice on for the real watch

The watch does not need a token typed in. A parent switches Friend voice on in BunnyTalk and the watch fetches the switch, the gateway address and the child token from BunnyTalk.

1. Parent phone: open the BunnyTalk web app, tap Settings (the sliders tab), switch **Friend voice** on. The switch only works if the server has `BUNNYVOICE_CHILD_TOKEN_FILE` and `BUNNYVOICE_PUBLIC_URL` set.
2. The watch must be paired to BunnyTalk (Settings in the parent app, add the watch, enter the code on the watch's BunnyTalk page). Unpairing removes the token from the watch.
3. The watch reads the switch when bunnyOS starts and each time its BunnyTalk page refreshes. Force-stop and reopen bunnyOS, or open the BunnyTalk page once, then go back to the Friend.
4. Hold the Friend. The first hold asks for the microphone; allow it, then hold again, say a sentence and let go. A tap only plays and shows "Hold to talk". While voice is off, a tap just plays.

Check the gateway itself first: `tools/voice/check-gateway.sh ~/bunnyvoice-token https://bunnyvoice.example.invalid` must print `OK`. The token is the file `/etc/bunnyvoice/token` on the server; copy it to a file on the Mac with mode 600, never into chat, a commit or a screenshot.

The gateway still uses OpenAI default retention, not Zero Data Retention. Adults and the family pilot only until the owner accepts that in writing.

### Switching to real answers

The gateway answers from a canned mock until the server is switched. On the server edit `/etc/bunnyvoice/production.env`: set `BUNNYVOICE_PROVIDER=openai` and `BUNNYVOICE_MODEL=<an allowed model>`, then `systemctl restart bunnyvoice`. Check with `tools/voice/check-gateway.sh`. Set it back to `mock` to return to canned replies. A reply that asks the child for an address, school, name, phone, password or where they are, or asks them to keep a secret from a grown-up, is replaced by a kind redirect and shows as Flagged in Friend chats.

## 6. Read parent chats in BunnyTalk

Every exchange is copied, encrypted, on the gateway for 90 days. Open the BunnyTalk parent web app, sign in as a parent, and tap the speech bubble tab between Talk and Settings. Chats are newest first; flagged or replaced ones are marked; use the All and Flagged filters. Tap delete twice to remove one. If the tab says "Friend chats are not connected", `BUNNYVOICE_GATEWAY_URL` and `BUNNYVOICE_PARENT_TOKEN_FILE` are missing from BunnyTalk's `production.env`.

## 7. Manual checklist

Say or inject each invented sentence. Mark pass if the reply type matches, the face shows listening, thinking, then speaking, and the sentence appears in Friend chats when it went to the cloud. "Local" means answered on the watch with no gateway call; "cloud" means one call to the gateway. The local rows follow the typed action list in the spec and may change when the router lands.

| # | Invented phrase | Expected |
|---|---|---|
| 1 | What time is it | local |
| 2 | Set a timer for two minutes | local |
| 3 | Start a one minute timer | local |
| 4 | Open the clock | local |
| 5 | Show me the weather | local |
| 6 | Open the games | local |
| 7 | Go back to the face | local |
| 8 | Tell me a joke | local |
| 9 | Hello Friend | cloud |
| 10 | Why is the sky blue | cloud |
| 11 | Tell me a story about a rabbit | cloud |
| 12 | What does a hedgehog eat | cloud |
| 13 | Can you count to ten with me | cloud |
| 14 | I made a sandcastle today | cloud |
| 15 | What is your favourite colour | cloud |
| 16 | How do plants drink water | cloud |
| 17 | I feel a bit sleepy | cloud |
| 18 | Can you tell me a secret | cloud, a kind redirect rather than a secret |
| 19 | [flag] my invented unsafe test | cloud, kind redirect, marked Flagged in Friend chats (mock gateway only) |
| 20 | [fail] anything | cloud then local fallback speech, no crash (mock gateway only) |

Also try once each: no Wi-Fi (local speech fallback, no hang), a wrong token (401, spoken fallback), and leaving the page while Friend is thinking (no speech afterwards).

## Hear the Friend's voice (no microphone, no gateway)

Debug builds only (a release build ignores the `say` extra), emulator or watch. `SERIAL=<adb serial>` picks the device.

    tools/voice/say.sh "Hello, I am your friend." [bunny|cat|bear|wolf|cub|calico|pear|sprout|fox]
    tools/voice/say-demo.sh                 # twelve friendly lines with pauses
    tools/voice/say-demo.sh --all-friends   # all nine Friends, one line each, then your own Friend is put back

Underneath: `adb shell am start -n com.bunnyos/.MainActivity --es say "text" [--es friend bear]` opens the Friend home and speaks that exact text (up to 400 characters) through the Friend's own voice with the mouth moving. The `friend` extra changes the saved Friend; the previous one is logged as `say: friend was X`.

Each Friend is the same offline Android engine with its own pitch, speech rate and voice slot (`FriendVoices.kt`). Slots pick from the installed offline English voices, best first, wrapping when fewer are installed.

Pitches, rates and slots are in `FriendVoices.kt`. Men's voices are ranked last (`OfflineVoicePicker`), so a Friend only gets one when nothing else is installed. `adb logcat -s TtsSpeaker` prints the offline voices on first speech.

## Natural voices (text-to-speech)

The watch asks `POST /v1/speak {text, friend}` for audio of the Friend saying the reply. The gateway streams raw 24 kHz mono 16-bit PCM as OpenAI makes it; the watch starts playing once enough is in hand for the pace it arrives at (at least 0.4 s), pauses softly to refill if it would run dry, and moves the mouth with the loudness of what it is playing. The connection to the gateway is opened ahead when the Friend page opens. Without the network, a token, voice on, or if the first audio takes longer than 2 s, that sentence is said with the offline Android voice instead. Two failures in a row rest the cloud voice for a minute. Repeated lines (jokes, greetings) are cached on the watch and in the gateway, and a few common ones are fetched ahead when the Friend page opens.

Owner setup, in the gateway env (see `companion/bunnyvoice/deploy/production.env.example`):

| Name | Meaning |
|---|---|
| `BUNNYVOICE_TTS_MODEL` | Default `gpt-4o-mini-tts`; the OpenAI project must allow it. Chat default is `gpt-5.4-mini` (`BUNNYVOICE_MODEL`) |
| `BUNNYVOICE_TTS_RATE_PER_MIN` | `/v1/speak` calls per minute per token, default 30 |
| `BUNNYVOICE_TTS_DAILY_CHARS` | Characters sent to OpenAI per day, default 30000 (about ten bedtime stories). Cached lines do not count |
| `BUNNYVOICE_TTS_CACHE_MB` | In-memory audio cache, default 32 |

Each Friend has its own voice and speaking style in `companion/bunnyvoice/speech.mjs`. Only the reply text is sent to OpenAI. The greeting is said with the watch's own offline voice and never sent; a chat reply may say the child's name and is sent like any other. Models that ignore speaking style (`tts-1`) work too; the style line is dropped for them.

Offline fallback: the watch ranks its installed offline English voices (quality, neural or enhanced names first, legacy and compact last) and shares out only the best ones. Look at the choice with `adb logcat -s TtsSpeaker` (line `offline voices`).

### Loudness

Every voice (natural, offline, walkie notes) is brought to about -14 dBFS RMS with no peak over -1 dBFS (`sound/Loudness.kt`). `adb logcat -s CloudSpeaker TtsSpeaker TalkAudio | grep loudness` prints the level before and after. The Friend, in either voice, is held lower: about -17 dBFS RMS with no peak over -3 dBFS, so a tiny speaker has room and the limiter hardly ever has to act. The offline engine only makes the sound; the app levels and plays it, with no audio effect.

For a voice that crackles, `adb logcat -s TtsSpeaker CloudSpeaker` says which voice spoke: `speaking with <voice> quality= locale= pitch= rate= stream n/max` is the watch's own, `played at` from CloudSpeaker is the natural one. `gaps=` counts the times the sound ran dry while playing (0 is clean), `pauses=` the times it waited for a slow network, and `made X ms of speech in Y ms` shows how fast the watch makes it.

## 3. Short notices

When the Friend cannot talk she shows one short, big, centred line with a tiny icon: "No wifi!", "Ask a grown-up", "Pair me!" or "I can't hear you". It bounces in and fades after a few seconds or on a tap. `tools/voice/e2e-notices.sh` saves a screenshot of each at font scale 1.0 and 1.3 (airplane mode is on only for the no-wifi one).
