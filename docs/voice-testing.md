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

`--mode slow|fail|flagged|error` makes that the default. A wrong token returns 401, a bad body 400. The log shows method, path, status and mode, never text.

Check any gateway in one line (token file path first, URL optional):

```sh
tools/voice/check-gateway.sh /path/to/token-file http://127.0.0.1:8789
tools/voice/check-gateway.sh /etc/bunnyvoice/token https://bunnyvoice.example.invalid
```

Prints `OK healthz=200 talk=200 ...` or `FAIL`. The token is never printed.

## 2. Emulator

Start the Wear emulator, then:

```sh
tools/voice/e2e-emulator.sh
```

It builds and installs the release build over `com.bunnyos`, starts the mock gateway, points the app at it, injects a typed sentence, saves screenshots of listening, thinking, speaking and after, and checks logcat for crashes. Everything lands in a fresh folder it prints. Open the four PNGs and look at them. `--no-build` reuses the last APK.

The script checks that `com.bunnyos` has focus before each capture, because other lanes share the emulator.

**Debug extras are assumed.** The script sends `voicetext`, `voiceurl` and `voicetoken` as string extras to `MainActivity`. The real names come from the session and settings work. Run `git grep -n 'getStringExtra' app/src/main/java/com/bunnyos/MainActivity.kt` and set `VOICE_EXTRA_TEXT`, `VOICE_EXTRA_URL`, `VOICE_EXTRA_TOKEN` to match. Until they match, the script reports "gateway saw no talk request".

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

Open the face page and tap the Friend to talk. The microphone permission prompt appears once; allow it.

## 5. Point the app at the real gateway

Production gateway: `https://bunnyvoice.example.invalid`. The token is the file at `/etc/bunnyvoice/token` on the server; copy it to a file on the Mac with mode 600, never into chat, a commit or a screenshot.

1. `tools/voice/check-gateway.sh ~/bunnyvoice-token https://bunnyvoice.example.invalid` must print `OK`.
2. Set the URL and token in the app the way the settings work defines (VoiceSettings). The adb extras above work on debug-capable builds only; confirm the current method in the release notes of that change.
3. The gateway still uses OpenAI default retention, not Zero Data Retention. Adults and the family pilot only until the owner accepts that in writing.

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

Works on the release build, emulator or watch. `SERIAL=<adb serial>` picks the device.

    tools/voice/say.sh "Hello, I am your friend." [bunny|cat|bear|wolf|cub|calico|pear|sprout|fox]
    tools/voice/say-demo.sh                 # twelve friendly lines with pauses
    tools/voice/say-demo.sh --all-friends   # all nine Friends, one line each, then your own Friend is put back

Underneath: `adb shell am start -n com.bunnyos/.MainActivity --es say "text" [--es friend bear]` opens the Friend home and speaks that exact text (up to 400 characters) through the Friend's own voice with the mouth moving. The `friend` extra changes the saved Friend; the previous one is logged as `say: friend was X`.

Each Friend is the same offline Android engine with its own pitch, speech rate and voice slot (`FriendVoices.kt`). Slots pick from the installed offline English voices, American first, sorted by name, wrapping when fewer are installed.

| Friend | Pitch | Rate | Slot |
|---|---|---|---|
| Bunny | 1.45 | 1.00 | 0 |
| Cat | 1.30 | 0.95 | 1 |
| Bear | 0.80 | 0.85 | 2 |
| Wolf | 0.70 | 0.92 | 3 |
| Cub | 1.60 | 1.05 | 1 |
| Calico | 1.20 | 0.90 | 0 |
| Pear | 0.95 | 0.95 | 2 |
| Sprout | 1.75 | 1.10 | 3 |
| Fox | 1.10 | 1.12 | 1 |

The Wear emulator has seven American and six British offline voices, but only slots 0 to 3 are used, so it has four timbres (en-us-x-iob, iog, iol, iom) with pitch and rate making nine different Friends. The Pixel Watch 2 list may differ; `adb logcat -s TtsSpeaker` prints the offline voices on first speech.
