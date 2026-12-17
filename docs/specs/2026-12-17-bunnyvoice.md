# BunnyVoice — technical specification v2
**Date:** 2026-12-17 · **Status:** proposed; no implementation or device verification claimed · [Product plan](../plans/2026-12-17-bunnyvoice.md)
**Baseline:** main at 0f34bb7500dce9cde8f33d14a3725208040f00cf; re-inspect latest main before coding.
v2 replaces v1 and its R2 addendum in full. Corrections are folded into the body; there is no override appendix. Removed since v1: the speech-to-speech path, the WebSocket/PCM wire protocol, the Realtime adapter, cloud TTS and provider voices, viseme frames, the all-owner audio lease arbiter, signed offline config and spend-reservation accounting. Added: on-device recognition and speech as the only audio path, the Friend renderer approach, transcripts, memory, and the BV0 probe.

## R4 normative implementation amendments (2026-12-17)
Read with product plan R4; this section overrides conflicting v2 details. No change to core on-device audio choice.
1. ASR has two declared capabilities: COMMAND_GRAMMAR and FREE_DICTATION; the latter is a hard prerequisite of open questions. Test both separately in airplane mode, with lockdown; no cloud fallback, no implicit model download during child sessions. Main manifest needs RecognitionService visibility for production ASR (debug query alone insufficient). Result callbacks must be generation guarded; stop waits for terminal result, cancel/destroy on pause/focus/timeout, no duplicate starts; explicit 10 s cap and permission failure paths. See Android SpeechRecognizer reference. Probe: foreground, explicit offline mode, mutually exclusive recognition and mic capture, no disk recordings/logged content, timeout, stop/cancel/destroy. Synthetic/adult data first; collect numbers only. 
2. Keep TTS local and verify offline voice; use app-private unique temp file if platform requires it, delete on all exits including crash recovery; disable debug playback dumps for any child path. No network fallback. AudioFocus is not an in-process lock: shared lease/coordinator for voice, TalkAudio, SpeakingClock, music and alarm preemption (incremental adapters + regression tests). Do not pause/resume media based on stale state. Use actual playback position and zero mouth on cancel or completion. 
3. R3 partial raster is a hypothesis. Build simple geometry baseline first using quantized mouth poses and fixed front view; measure model build/raster and allocation separately before optimizing. Cache static geometry/depth; partial restore must remove old mouth and preserve near-depth occluders; double-buffer with explicit ownership, never mutate a bitmap still drawn. No per-frame full mesh creation in release. Use existing Wardrobe persistence shared store; make crown callbacks read latest store and picker, not captured stale composition. Typed set selection distinct from tap toggle.
4. Gateway: adult/synthetic build can proceed without waiting for provider approval, but child flag defaults off. Distinct enrollment role, explicit deployment gate plus fresh parent enable, verified private home endpoint/network, no trust in SSID alone. Request idempotency and generation, expiring action proposal IDs tied to device/session/turn; schema validation twice, explicit confirmation for mutations, verify result before success. Reserve worst-case spend atomically from verified rates, enforce turn/deadline/budget, fail closed on unknown costs and provider/validator failure. No raw provider logs. Local curated replies remain fallback, not definition of full AI.
5. Transcript storage OFF by default. Opt-in only home after parent authorization and child-understandable notice; no away-from-home capture to disk, no real child ADB export, no push by default. WorkManager must verify current authorized network and policy before any upload; no SSID-only trust. Separate encrypted keys, role-scoped endpoints, idempotent record IDs, deletion tombstones, retention and encrypted backup expiry; never use for cloud model context. Debug probe does not persist anything. Memory card signed/versioned, revocation/retirement survives offline/reinstall sync, never silently resurrect deleted facts; no public APK personal data. No name sent upstream. 
6. Accessible tap-to-talk control independent of hold, cancellation of short presses, gate microphone on visible readiness. Native action confirmation must be affirmative, no automatic commit after countdown. Navigation may end session after verified settlement. Child release must not be debug-signed or expose debug activities/extras. Keep all nine characters release gate, physical performance/safety checks mandatory. No claim of compiled APK or device pass until verified.

## 1. Existing code this builds on
Verified at baseline. `app/` is Kotlin + Compose, Java 17, minSdk 30, compile/target 35. Device: Pixel Watch 2 (`aurora`), build `BW1A.250605.004` = Wear OS 5.1 / Android 15 (API 35), 384 px, ~1.78 GB RAM with ~640 MB available at one sample.

| Area | What exists | Consequence |
|---|---|---|
| Home face | `FacePage` owns tap, double tap, long press, finger-follow; `FaceBrain.longPressStart/End` already shows LISTENING → THINKING | Hold-to-talk hooks here; other gestures untouched |
| Friends | `Wardrobe` (immutable, `current` + per-animal `looks`, `load/save` on `bunnyos_friends` prefs) is local to `FriendsPage`; `FriendModel(look).build()` makes a `ToyMesh`; `rememberToy` re-rasters the whole figure on `Dispatchers.Default` into `IntArray`/`FloatArray` and allocates a new `Bitmap` per pose; the mouth is a static `smile()` stroke | Needs a shared store, a reusable renderer, and a dynamic mouth |
| Speech | `SpeakingClock` picks the best offline TTS voice, synthesises to WAV, plays PCM through one `AudioTrack`, reads `AudioTimestamp`, and has `quiet()` for DND/silent/muted | Reuse the synth-to-PCM path and `quiet()` |
| Timer | `Chrono`: `setMinutes`, `timerToggle`, `resetTimer`, `timerLeftMs`; whole minutes only | Timer actions are in minutes |
| Music | `MusicSource`: `playPause()`, `next()`, `previous()`, `state` | Wrap, don't reimplement |
| Games | `GamesWorld` constants `STAR_GARDEN … ORBIT` | Enum for `game.open` |
| Pager | `PageRegistry` stable ids; `MainActivity` owns page requests, ambient, alarm overlay | Navigate by id |
| BunnyTalk | Watch credential in Keystore (`TalkStore`), encrypted outbox, one-shot WorkManager upload, Node + SQLite server, parent PWA; **not yet deployed** | Transcript and memory sync reuse this channel and depend on its deployment |
| Audio owners | `SpeakingClock`, `LocalSource`, `DemoSource`, `TalkPage`, alarms each manage audio independently | No shared arbiter in this spec (§4.4) |

Release builds are signed with the debug key; that is not a trust boundary and nothing here relies on it.

## 2. Process boundaries
- **Watch** owns capture, recognition, speech synthesis, playback, rendering, the capability registry, the local transcript store and the memory card. Tiers S, 0 and 1 run entirely here.
- **BunnyTalk server** (existing) gains two tables and routes: transcripts and memory. Same process is acceptable; separate tables and separate encryption key from voice notes.
- **Voice gateway** (tier 2 only, new, small): text in, approved text or one action out. Runs beside BunnyTalk behind the same reverse proxy under a separate process user with its own secrets; holds the provider key; authenticates the watch with the existing BunnyTalk device credential and honours its revocation.
- **Provider** (tier 2 only): receives recognised text plus the few approved memory facts relevant to the turn. Never audio, device ids, outfit, location or raw transcripts.

No audio leaves the watch in any tier. No provider key, SDK or endpoint in the APK.

## 3. New code
Proposed, not assertions that they exist.
- `friends/FriendStore.kt` — application-scoped single writer, `StateFlow<Wardrobe>`, built on existing `Wardrobe.load/save` and the same preference keys. `FriendsPage` and the assistant both collect it. No second selection field.
- `friends/FriendRenderer.kt` — extracted from `rememberToy`; adds static/dynamic split (§5). `friends/FriendSpeechPose.kt` — mouth and eye parameters. `friends/FriendAssistantSurface.kt` — the talk surface.
- `voice/VoiceController.kt`, `VoiceState.kt`, `Recognizer.kt` (interface + on-device and bundled implementations), `Speech.kt` (synth-to-PCM + envelope), `Grammar.kt`, `AnswerBank.kt`, `CapabilityRegistry.kt` + domain adapters, `TranscriptStore.kt`, `MemoryCard.kt`, `VoiceGatewayClient.kt` (tier 2).
- `app/src/debug/.../voice/VoiceProbeActivity.kt` — BV0 probe, added with this revision.
- `companion/bunnyvoice/` — gateway: `main`, `auth`, `policy`, `providers/{mock,text}`; Node conventions as BunnyTalk. Transcript and memory routes live in `companion/bunnytalk/production`.

## 4. Watch voice engine
### 4.1 State
`StateFlow<VoiceState>`: `Disabled / Idle / Listening / Thinking / Speaking / Offline / Error`. One controller per active activity, structured scope, a `generation` counter checked by every callback so late results after cancel are dropped. State changes on Main; recognition callbacks arrive on Main by platform contract; synthesis and file work on a bounded worker. Never resumes capture after process death.

- `Idle` → hold begins → permission check → `Listening` (Friend surface shown in listening pose, haptic, mic indicator).
- Release → recogniser `stopListening()` → `Thinking` → result → route (§4.3) → `Speaking` → `Idle`.
- Hold shorter than 300 ms, or sliding off: cancel, nothing recognised. Capture cap 10 s. Recognition deadline 4 s after release, then an authored "say that again" line.
- **Cancel on:** ambient entry, `onPause`, loss of window focus, home face no longer the settled page, Back, alarm start, DND/ringer change to quiet, Friend selection change, audio focus loss. Cancel stops the recogniser, flushes and releases the `AudioTrack`, returns the mouth to neutral and clears pending results. No automatic restart.
- Foreground only. No foreground service, no background mic.

### 4.2 Recognition
Interface: `start(locale)`, `stop()`, `cancel()`, result `{text, confidence?, alternatives}` or error.
- **(a) Platform on-device:** only if `Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)`; created with `createOnDeviceSpeechRecognizer`. Must pass in airplane mode with `tools/lockdown.sh` applied.
- **(b) Bundled constrained-vocabulary recogniser:** grammar limited to the command phrases and answer-bank keywords; fed from `AudioRecord` 16 kHz mono PCM; model shipped in the APK or pushed over ADB. Peak RSS and latency measured before adoption.
- `SpeechRecognizer.createSpeechRecognizer` (the default) is **never** called anywhere in the app: it may send audio to Google. A lint rule or unit test asserts this.
- Low confidence, empty result or no grammar match → "say that again" once, then the touch choices. Never guess a mutating action.

### 4.3 Routing a recognised turn
1. Normalise text (lowercase, strip filler).
2. `Grammar` match → capability request (§7).
3. Else `AnswerBank` match above threshold → authored answer.
4. Else, if tier 2 is enabled and the watch is on allowlisted home Wi-Fi → gateway (§9).
5. Else authored "I don't know that one yet".
Every turn, whichever branch, is appended to the transcript store (§10).

### 4.4 Speech and audio
- One TTS engine instance, best offline voice as `SpeakingClock.bestVoice`. Per-Friend preset = `(pitch, rate)` pair from a local table; default preset for all until variants are reviewed.
- Reply text is synthesised to PCM first (`synthesizeToFile` to a cache file, read, delete; 20 s cap), then played through `AudioTrack` `MODE_STREAM`, `USAGE_ASSISTANT`/speech content. The cache file is deleted before playback begins; no reply audio persists.
- Focus: `AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE` for the whole listen→speak span; denial or loss cancels.
- Alarms: `AlarmPlaybackService`/`AlarmReceiver` call `VoiceController.cancel("alarm")` directly before starting. Alarm timing and volume are never touched.
- `quiet()` true → no audio; reply shown as one or two lines of text on the Friend surface.
- Music playing when a turn starts: paused through `MusicSource`, resumed after the turn only if it was playing and the user did not issue a music command.
- A shared lease across all audio owners is out of scope; revisit only with regression tests for the speaking clock's beep timing and alarms.

## 5. Friend rendering and mouth
- Identity: the surface renders `FriendStore.value.current` with its `Look`. A selection or outfit change rebuilds the mesh off-main behind a generation guard; during a session, a selection change cancels the session first.
- **Pose:** fixed front yaw while the talk surface is shown. No spin or zoom there; the Friends page keeps its existing behaviour.
- **Static/dynamic split:** build the mesh once; raster the full figure once into colour and depth buffers at surface resolution and keep both. Dynamic groups are the mouth and the eyes, each with a bounding rectangle in screen space. Per frame: restore the saved colour/depth inside the two rectangles, raster the dynamic geometry for the current pose against the saved depth, upload only if changed. The mouth is therefore real geometry with correct occlusion by muzzle, glasses and accessories, at a small fraction of a full-figure raster.
- Draw target: one reused mutable `Bitmap` (or two, swapped) rather than `Bitmap.createBitmap` per frame; no per-frame allocation on the audio path.
- **Mouth rig:** one parametric mouth (openness 0–1, roundness 0–1) generated from a per-animal anchor table: centre, depth, width, neutral curve. Source anchors from `FriendModel`: bunny z≈.824, wolf z≈.93, most others z≈.853, Sprout's smile at z≈.707; these are starting values to calibrate visually. Neutral must match today's silhouette. Nose, whiskers, eyes, glasses and markings do not move with the mouth. No teeth or tongue.
- **Eyes:** blink and a small gaze shift, same partial-raster mechanism.
- **Body motion:** breathing, lean for listening, bob while speaking are 2D transforms (scale/translate, a few pixels) of the composed image in Compose, not re-rasters.
- **Sync:** when a reply's PCM is ready, compute a 20 ms envelope for the whole utterance: RMS → openness through an adaptive floor and ceiling, attack ~40 ms, release ~100 ms; spectral centroid below a threshold raises roundness. At each frame read `AudioTrack.getTimestamp` (fallback `playbackHeadPosition`), convert to an envelope index, and pose from that. If the timestamp stalls, hold; never extrapolate. Not `Speaking`, cancelled, or quiet → neutral immediately.
- No phoneme timing is available from the platform TTS; nothing here claims viseme accuracy.
- Degrade order under load: mouth-rectangle resolution, then mouth frame cadence (not below 15 fps), never audio or cancel latency.
- No render loop in ambient, background, or when the surface is not shown.
- Release criterion: all nine animals with representative hats, glasses and accessories pass a snapshot review (neutral, listening, open, round, closed). Until then the feature flag is off.

## 6. Talk surface and navigation
- Hold on the home face summons `FriendAssistantSurface` over `FacePage` inside `MainActivity`; not a pager page, not a system overlay. Side button and swipes keep working; Back dismisses the surface before any page navigation.
- Elements: the Friend, a small persistent mic indicator while listening, a stop target while speaking, up to two lines of text when quiet or on a miss. No transcript view, no keyboard.
- Tap-to-start / tap-to-stop alternative: a mic target on the surface, reachable by a single long-press that is released without speaking.
- Navigation actions: stop capture, request the page by id through the existing page request path, wait for the settled page or 2 s timeout, then give the result cue if policy allows audio and dismiss the surface.

## 7. Capability registry
`CapabilityRegistry` holds descriptors: `id`, input schema (closed, enums and bounded ints only), `availability()`, effect class (`read` / `navigation` / `reversible` / `mutation`), confirmation policy, timeout, `execute()` returning a verified result. Touch UI and voice call the same executor. No simulated taps, reflection, shell or arbitrary intents. Limits such as the volume ceiling are build-time constants until a parent settings surface exists.

| Capability | Input → result | Backed by | Notes |
|---|---|---|---|
| `clock.time` | `{}` → hh:mm | system clock | read |
| `timer.start` | `minutes` 1..60 → scheduled state | `Chrono.setMinutes` + `timerToggle` | Friend repeats the duration; proceeds unless cancelled within 2 s |
| `timer.cancel`, `timer.status` | `{}` | `Chrono.resetTimer`, `timerLeftMs` | |
| `page.open` | id ∈ {clock, weather, games, music, friends, face} | `PageRegistry` | not while a game is `locked()` without confirmation |
| `page.home`, `page.back` | `{}` | `MainActivity` | |
| `game.open` | game ∈ `GamesWorld` constants | public wrapper to add | no debug entry points |
| `music.play`, `music.pause`, `music.next` | `{}` → state | `MusicSource` | local source only; never launches another app |
| `volume.set` | percent 0..ceiling | `AudioManager` media stream only | never alarm or ringer |
| `weather.today` | `{}` → cached fields | `WeatherRepository` cache | no location lookup triggered by voice |
| `joke.tell` | `{}` → authored joke id | bundled list | |
| `friend.select` | animal enum | `FriendStore` | cancels session; new Friend shown on next hold |
| `wardrobe.select` | slot enum, item enum valid for slot | `FriendStore` | same update path as the picker |
| P1 `alarm.create/change/delete` | bounded time, repeat enum | existing alarm store | native confirmation required |
| P1 `parent.message` | recipient enum | opens BunnyTalk compose | no text, audio or transcript passed across |

Execution rules: validate arguments and availability at dispatch and again immediately before a mutation; serialise on the domain owner; commit once; read back authoritative state; report `ok / denied / cancelled / unavailable / failed`. The Friend's spoken result comes from the verified outcome, never from the request. An action whose outcome is unknown is never retried automatically. Excluded regardless of pages existing: location, heart, steps, system settings, other apps.

Each capability ships only after its backing API has been audited; anything not wrapped is absent from the grammar, not stubbed.

## 8. Grammar and answer bank
- `Grammar`: a table of phrase patterns → capability + arguments, with synonyms and number words. Deterministic, unit-tested against the scripted phrase list and, once recorded, against the child's BV0 takes.
- `AnswerBank`: bundled JSON, each entry `{id, questions[], keywords[], answer}`; answers ≤2 sentences. Matching is keyword/token overlap with a threshold tuned on a held-out list; no model. Updated by rebuilding or by syncing a signed bundle over the BunnyTalk channel (P1).
- Authored lines may contain memory slots (`{favourite_game}`); a line with an unfilled slot is skipped in favour of a slot-free variant.

## 9. Tier 2 gateway
Not built until the provider gate in the plan has an answer.
- `POST /voice/v1/turn`, `Authorization: Bearer <device credential>`, JSON `{v:1, session, turn, text, facts:[…]}`; `text` ≤ 300 chars, `facts` ≤ 5 approved memory lines chosen on the watch. Response `{v:1, kind:"say", text}` or `{kind:"action", capability, args}` or `{kind:"fallback", reason}`; `text` ≤ 240 chars.
- Session context (≤6 turns, ≤90 s idle) held in gateway RAM only.
- Pipeline: authenticate and check revocation and kill switch → input moderation → model call with fixed system prompt, tool schemas for the capability subset, and the supplied facts → candidate reply → output checks (moderation, length, no URLs, no request for personal details, no dependency/secret-keeping language, no unsupported claims of feelings) → respond. Any validator error or timeout → `fallback`; the watch speaks an authored line.
- Action proposals are validated against the gateway's allowlist and again by the watch registry.
- Limits: daily turn cap per device, one in-flight turn, 8 s total deadline, provider-side hard monthly budget. No payload logging at proxy, gateway or provider; metrics are counts and timings only.
- Provider and model are configuration. Child traffic is refused unless the deployment flag for an approved data path is set; adult testing uses adult text only.
- The watch calls the gateway only when connected to an allowlisted home network.

## 10. Transcripts
- **Record:** `{id, time, tier, heardAs, confidence?, reply, action?, result?, friend}`. Text only.
- **Watch:** appended to `TranscriptStore`, encrypted with an Android Keystore key (pattern of `TalkStore`), bounded to 500 turns / 14 days, oldest dropped with a count kept. Never logged.
- **Upload:** one-shot WorkManager job with a network constraint, over the BunnyTalk authenticated channel, idempotent by `id`; removed from the watch after acknowledgement.
- **Server:** own table, own encryption key, retention default 30 days, parent delete; excluded from push payloads — a push may say only that there is a new conversation.
- **Parent app:** chronological view labelled "heard as", filter for misses ("couldn't answer"), delete.
- Until BunnyTalk is deployed, transcripts remain on the watch and are exported with a debug command.

## 11. Memory
- **Wiki (server):** facts as rows `{id, page, text, status: proposed|approved|retired, source: parent|event|child|distill, transcriptId?, created, decided}`. Pages: about her, Friends, things we've done, curious about. Parent app lists, edits, approves, retires.
- **Card (watch):** approved facts flattened to one JSON file with a version and signature, target ≤4 KB, synced over the BunnyTalk channel; stored in app-private storage. Tiers S–1 read it for slots; tier 2 selects up to five facts by keyword overlap with the turn.
- **Writes:** parent edits (v1); verified watch events aggregated as counts (`event`); "remember that …" creates a `proposed` fact carrying the recognised text; later, distilled proposals from a model on our own hardware. Nothing from speech is `approved` without a parent action. Proposals expire after 14 days.
- **Child controls:** "what do you remember about me" speaks the live card; "forget that" retires the most recently spoken fact locally at once and reports it on next sync.
- **Never stored:** moods, worries, health, secrets, statements about other people.
- **Gift build:** a parent-written card bundled in the APK or pushed over ADB; no sync.

## 12. Privacy and storage summary
| Data | Where | Lifetime |
|---|---|---|
| Mic audio | RAM on the watch | ends with the turn; BV0 probe recordings are debug-only and manual |
| Reply audio | RAM (cache file deleted before playback) | ends with the turn |
| Transcript text | encrypted on watch → server table | 14 days on watch, 30 days on server |
| Memory facts | server wiki, card on watch | until retired |
| Provider | text of the turn + ≤5 facts, tier 2 only | zero retention required |

No analytics, no crash-report payloads containing turn text, nothing in this repository.

## 13. Tests
- Unit: state reducer with fake clock (cancel paths, late callbacks, concurrent holds); grammar table; answer-bank thresholds; envelope from synthetic PCM (silence, plosives, vowels); registry per capability (success, unavailable, invalid args, confirmation cancel, timeout, lifecycle cancel); transcript store bounds and idempotent upload; memory card parse, slot fill, retire.
- Static: no reference to `SpeechRecognizer.createSpeechRecognizer`; no network client in tiers S–1 code paths other than the BunnyTalk channel.
- Snapshot: nine animals × five mouth poses × representative wardrobe.
- Gateway: auth, revocation, kill switch, validator fail-closed, caps, ≥100 synthetic adversarial cases plus ordinary questions, sentinel check that no payload is logged.
- Physical, lockdown applied: BV0 probe results; airplane-mode command set with adult and child; mouth sync by high-frame-rate capture against a test tone; 100 cancel trials including alarm during listen and during speech; ambient; relaunch identity; battery A/B. Targets are in the plan; nothing is reported as passed without device results.
- CI runs unit, static and snapshot tests with no provider secrets.

## 14. Open items
- On-device recognition on this build, with lockdown applied: unknown until BV0.
- Bundled recogniser choice and its memory cost: decided after BV0 if needed.
- Partial-raster frame time during playback: unmeasured.
- Offline TTS voice presence under lockdown: `SpeakingClock` logs suggest yes; confirm in airplane mode.
- How the watch reaches the server from home if the server is only on a private network.
- Provider approval for tier 2; self-hosting as the alternative.
- BunnyTalk deployment, on which transcript and memory sync depend.
- The kiosk boundary remains incomplete and is not addressed here.

## References (checked 2026-12-17)
- Android [Wear voice input](https://developer.android.com/training/wearables/user-input/voice), [SpeechRecognizer](https://developer.android.com/reference/android/speech/SpeechRecognizer), [Wear OS 5.1](https://developer.android.com/training/wearables/versions/5-1)
- OpenAI [under-18 guidance](https://developers.openai.com/api/docs/guides/safety-checks/under-18-api-guidance), [data controls](https://developers.openai.com/api/docs/guides/your-data)
- Repo [BunnyTalk spec](2026-12-16-bunnytalk-pwa.md), [production runbook](../../companion/bunnytalk/production/README.md), [device inventory](../device-inventory.md)
