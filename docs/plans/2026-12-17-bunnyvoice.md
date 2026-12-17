# BunnyVoice — product and delivery plan
**Date:** 2026-12-17 · **Status:** R3 — owner's R2 Friend decision merged with feasibility review; proposed, not implemented · [Technical specification](../specs/2026-12-17-bunnyvoice.md)
**Baseline:** main at 0f34bb7500dce9cde8f33d14a3725208040f00cf. Supersedes the optional/local-LLM-first framing of track C in the original product plan; offline play and device safety remain unchanged. The specification is v2 and matches this plan.

**Context that sizes everything below:** this is a product for one child, built by her parent, who is owner, operator and consenting guardian. Parent consent is given. Gates that existed to obtain permission from the parent are removed. Gates that protect her from bad output, or that belong to third parties (provider terms, other children), stay.

## R4 review — binding decisions (2026-12-17)
R4 takes precedence over conflicting R3 statements below. PR #19 improves feasibility; keep local ASR/TTS, same Friend, hold-to-talk, native actions and measured mouth optimization. **Open-ended safe intelligence remains a required product outcome**, not a scripted substitute. S/0/1 are independently useful gift/fallback tiers, not fulfillment of the original AI requirement. Begin adult-only text gateway in parallel once local slice is stable, not after waiting 30 days for ZDR; child traffic remains blocked until verified approved provider configuration or independently reviewed self-hosted path. A constrained grammar recognizer can serve tier 0, but cannot power arbitrary questions: measure free-dictation offline ASR separately; evaluate an offline dictation model, latency/RAM and accuracy before tier 2. Do not silently use cloud ASR or claim open questions work with command-only recognition.
- Keep parent authorization separate from provider approval, school permission and bystander privacy. Do not infer approval of recording or transcript retention from consent to build. Default raw transcript storage OFF; explicit parent opt-in with child-facing notice, home-only, 30-day maximum server retention proposed. Away-from-home transcripts OFF; no raw logs/ADB exports of real child speech. Use adult scripted/synthetic tests first, then supervised child trials with verified offline path and permission. Debug probe must not persist recordings or log recognized text; collect only aggregate scores, timings and levels. No child recordings used as regression assets without separate explicit consent and private encrypted handling. Home Wi-Fi SSID is not a trustworthy authorization boundary; default offline outside a separately verified parent-controlled network/endpoint; fail closed if network identity unavailable/spoofed. No upload on generic WorkManager CONNECTED constraint.
- Memory: parent-approved, non-sensitive facts only, locally visible/deletable, no name or free text bundled in public repo/APK. “Forget” creates a durable deletion/retirement tombstone across sync; no silent parent restore. Verified event counts local/optional; no cloud profiling by default. Raw transcripts never provider input; no provider processing of proposed memory.
- Restore a *small* shared audio coordinator, not a full audio rewrite. Alarm preempts; family recording/playback and voice mutually exclusive; coordinate speaking clock and music; exact alarm timing unchanged. A direct cancel hook alone races with existing independent owners. Explicit confirmation for uncertain or mutating actions (not timeout-to-accept); local deterministic action verification and idempotency. No guessed commands.
- Restore provider budget reservation/limits, independent server validation, session/turn-bound expiring action IDs and verified outcome semantics. No arbitrary network or OS privileges. Child-facing release signing distinct from debug, disable debug entrypoints.
- One Friend mouth + authored speech first, with full-raster benchmark baseline; partial raster only after comparing cost and occlusion, preserve neutral mesh. All nine remain release criteria. Front pose during talk; preserve existing picker and home gestures. Gift freeze proposed Dec 23, subject to physical evidence; do not ship broken voice or label tier S as the full goal.
- Hold behavior: explicit press/hold threshold then microphone permission/ready state, release stops; short release before ready cancels, no late capture. Dedicated accessible tap-to-start/stop affordance must be reachable independently of a short cancelled hold. Cancel on focus/ambient/pause/navigation/alarms; foreground only.
- Correct Wear OS 5.1 mapping retained (Google March/June 2025 release notes). Child-data gate per https://developers.openai.com/api/docs/guides/safety-checks/under-18-api-guidance . 

## R3 review — what changed and why

### Kept from R2 (binding)
- **The selected Friend is the assistant.** Friends selector and wardrobe are the single identity; nine animals, each with its saved outfit; no second selector, profile or asset set. Selecting a Friend makes it the assistant in its exact outfit. The home face keeps its abstract eyes and gestures; talking summons the selected Friend in a minimal surface inside the existing OS, not a new pager page.
- **The Friend speaks with a real mouth**, driven by audio actually played, on the existing 3D figure, not a sticker or video.
- **The Friend operates BunnyOS** through a native capability registry; touch and voice call the same domain APIs; model proposes, native code decides, never claims success before the state changed.

### Corrected in R3
1. **R2 added scope on top of unresolved R1 problems.** Per-animal provider voice IDs and a viseme control frame both deepen the streaming speech-to-speech path. That path is cut (points 3–4), so both go with it.
2. **The child cloud gate depends on an approval we do not control.** OpenAI's under-18 guidance requires Zero Data Retention before processing under-13 personal data, and ZDR is approval-only through their sales team. Parent permission does not substitute for the provider's own rule. A one-family project may never get an answer, so the product must be complete without it (tiers 0–1).
3. **Speech-to-speech is cut, not deferred.** Its output cannot be screened before she hears it, and it would give each Friend a cloud voice online and a different voice offline.
4. **One on-device voice; audio never leaves the watch.** Recognition and speech both run locally, so the gateway (tier 2 only) is a single HTTPS text request. Per-Friend character comes from local pitch/rate presets on the same reviewed voice, not provider voices.
5. **Lip sync is simpler than R2 assumes.** With local synthesis the whole reply exists as PCM before playback (the `SpeakingClock` path), so the mouth envelope is precomputed and sync is a lookup against the `AudioTrack` timestamp. No jitter timeline. Android TTS provides no phoneme timing, so P0 is amplitude plus coarse spectral shape (open / round / closed); no claim of viseme accuracy.
6. **The Friends renderer is the real performance risk.** It is a CPU software rasteriser that re-rasters the whole figure and allocates a new Bitmap for every pose. It has never been measured alongside audio. R3 approach: while talking, the Friend holds a fixed front pose; the figure is rendered once; only the mouth and eye rectangles are re-rastered against the saved depth buffer (still real geometry, correct occlusion); body motion is a transform of the finished image. Measured in BV0 before anything is promised.
7. **"Friend speaks" needs no microphone.** It is independent of the recognition risk, useful by itself (time, jokes, timer done, spoken by her dressed Friend), and is therefore built first and is the gift candidate.
8. **Nine animals is a release criterion, not a first-slice criterion.** One parametric mouth plus a per-animal anchor table (muzzle depth, width, Sprout's smile). First slice proves it on one Friend; the feature stays flagged off until all nine pass the visual check, so a wrong or mouthless avatar never ships.
9. **Recognition of a child's voice is still unmeasured and still make-or-break.** On-device recognition may not exist on this watch; `tools/lockdown.sh` disables the Assistant package, which may provide it; children are recognised worse than adults; the mic sits in a pendant. BV0 is a go/no-go with a bundled small-vocabulary recogniser as planned fallback.
10. **Talk gesture: hold.** `FaceBrain.longPressStart/End` already shows listening then thinking; tap, double tap, finger-follow and crown are taken. Hold the home face → the Friend appears listening; release ends the turn. No trailing-silence detection.
11. **Capability registry trimmed.** Native registry and R2's P0 action list are kept. Gateway-mirrored schemas and fixture-hash contracts wait until tier 2 exists. No parent settings surface exists in the app, so limits (volume ceiling, allowed actions) are build-time constants for now.
12. **Cloud answers at home only.** A hold-to-talk mic at school captures other children, whose parents have not agreed to anything. Tiers 0–1 work anywhere; tier 2 is home Wi-Fi only.
13. **Facts corrected.** Build `BW1A.250605.004` is Wear OS 5.1 / Android 15, not Wear OS 6 (inventory and spec corrected in this revision). Wear voice actions / Assistant App Actions are not supported outside China, so that option is removed. Local LLM on ~640 MB available RAM is dropped. `docs/character/companion-v1.md` still describes a different "approved" assistant character and must be marked superseded (D4).
14. **A date.** R1/R2 had none, eight days before the gift (§5).
15. **Transcripts: owner decision, reverses R1.** R1 and the spec say no persistent transcript and no parent feed. The owner wants transcripts in the existing parent app. R3 adopts that with limits: text only, never audio; stored on our own server beside BunnyTalk, not in a Google database; never inside a push payload (Firebase is used for push only and its messages pass through Google); she is told that grown-ups can read what she and her Friend say.

16. **Memory: owner decision, reverses R1/R2.** R1 says no persistent memory; R2 says no independent memory. The owner wants the Friend to remember. R3 adopts a small governed memory (§2a): a wiki of parent-approved facts distilled from transcripts, synced to the watch as a compact card. It borrows flyd's governance (raw archive → status-tagged facts → human approval on every write) and none of its machinery, because a few dozen facts about one child need no retrieval layer, resolver or agent.

## 1. The product
Hold the home face; her chosen Friend appears in her chosen outfit, listens, and answers briefly in its own voice with its mouth moving to the sound. It can run the little world, answer a curated set of curiosity questions, and — only if the cloud gate opens — answer open questions at home. It is a playful computer character, not a human, therapist, secret keeper or emergency service. Tiers 0–1 need no network. No personal details, voice samples or credentials in this public repository.

### Capability tiers
| Tier | What it does | Leaves the watch | Gate |
|---|---|---|---|
| S — Friend speaks | Selected Friend speaks authored lines for touch-triggered things (time, joke, timer done) with mouth animation. No mic | Nothing | BV0 render + TTS measurements |
| 0 — world commands | Finite grammar → capability registry actions and authored replies | Nothing | BV0 recognition go/no-go |
| 1 — curated answers | Question matched on-watch against a parent-written answer bank; honest "I don't know that one yet" on a miss | Nothing | Tier 0 working |
| 2 — open answers | Recognised text → gateway → policy-checked short text → on-device speech | One sentence of text, home Wi-Fi only | §4 |

Tier 1 is the product if tier 2 never unlocks: every sentence a Friend can say was written or approved by her parent.

### Experience contract
- **Hold to talk, release to finish.** Listening pose and haptic within 150 ms; mic indicator for the whole capture; 10 s cap; sliding off or Back cancels; a tap during speech stops it. Tap-to-start/stop alternative for accessibility. No hidden recording, no automatic mic reopen, no wake word.
- **Identity.** Always the currently selected Friend and saved outfit, including after relaunch. Changing Friend mid-session cancels the session; never the old voice on the new avatar. An optional local name stays on the watch.
- **Mouth.** Moves only while audio is audibly playing; closes in pauses, on interruption and at the end. Listening, thinking, speaking, blink and idle states are distinct. No render loop in ambient or background.
- **Answers.** One or two short sentences, simple words, no baby talk. No engagement prompts, guilt, streaks, claimed feelings, exclusivity or secrets.
- **Actions.** Result cue only after the state actually changed; if it can't, it says so and points to the touch control.
- **Offline / not home:** tiers S–1 only; the Friend says open questions aren't available. Never invents an answer, never queues a question.
- **Transcripts.** Each turn is kept as text: what the watch recognised, what the Friend said, any action and its result, the tier, and the time. Shown to parents in the parent app. She is told in plain words. Never audio. Raw transcripts are never fed to a model or back to the Friend; only approved memory facts are (§2a).
- **Memory.** The Friend knows a short list of true things about her and what they have done together, and uses one only when it changes the answer or the choice, not to show that it remembers. She can ask "what do you remember about me?" and hear the list, and say "forget that" to retire a fact on the spot. Memory belongs to her, not to one animal: all nine Friends share it. No stored moods, worries, health, secrets or anything said about other people; no "I missed you", no counting days apart.
- Parent messages remain BunnyTalk, never AI inputs. Alarms always win. DND, silent ringer or muted media: shown text, no sound.

## 2. Architecture decision
| Approach | Decision |
|---|---|
| Wear OS Assistant / App Actions | Removed: unsupported for third-party Wear apps outside China |
| Server-mediated speech-to-speech (Realtime), provider voices, viseme frames | **Cut** |
| On-device recognition → grammar / answer bank → on-device TTS → Friend mouth | **Core (tiers S, 0, 1)** |
| On-device recognition → text gateway → policy-checked LLM text → on-device TTS | **Tier 2**, gated; one HTTPS request per turn |
| Cloud ASR, cloud TTS, local LLM on watch | Not used |

- **Recognition**, chosen by BV0 measurement: (a) `createOnDeviceSpeechRecognizer` if available with lockdown applied and working in airplane mode; (b) bundled offline recogniser with constrained vocabulary; (c) neither → tiers 0–2 do not ship, tier S still does. Never the default `createSpeechRecognizer`, which can send audio to Google.
- **Speech:** existing on-device voice, synthesised to PCM then played. Per-Friend pitch/rate preset, local only. Verify an offline voice works in airplane mode under lockdown; otherwise bundled recorded cues.
- **Friend rendering:** `FriendStore` (single writer, extracted from `FriendsPage`, same preference file); renderer refactored out of `rememberToy`; static figure + dynamic mouth/eye regions as in review point 6.
- **Capabilities:** `CapabilityRegistry` with typed inputs, availability, confirmation and verified result; touch and voice share executors.
- **Transcripts:** written on the watch to an encrypted store (Android Keystore, same pattern as the BunnyTalk outbox), bounded in size, uploaded over the existing authenticated BunnyTalk channel when home Wi-Fi is available, then removed from the watch. Server keeps them in its own encrypted table, separate from voice notes, with a retention period and parent delete. Parent app gets a transcript view with a "couldn't answer" filter that feeds the answer bank. Push may say "new conversation", never the words. This needs BunnyTalk deployed; until then transcripts stay on the watch and are read over ADB.
- **Gateway (tier 2 only):** small text endpoint beside BunnyTalk, separate process user and secrets, reusing BunnyTalk's watch credential and revocation. No provider key or endpoint in the APK.

## 2a. Memory
Three layers, one job each.
1. **Raw archive** — the transcripts, on our server. Immutable, never shown to a model.
2. **Wiki** — a handful of small pages on the server (about her; her Friends' names and looks; things we've done; things she's curious about). Each fact is one line with a status (`proposed` / `approved` / `retired`), a date and a link to the transcript it came from. Only `approved` facts are live.
3. **Memory card** — the approved facts flattened into one small signed file (target under 4 KB, under ~150 facts) synced to the watch. Tiers S–1 fill authored lines from it offline ("want to play the maze again?"); tier 2 sends the gateway only the handful of facts relevant to the turn.

How facts get in, in order of trust:
- **Parent writes them** in the parent app. This is the whole of v1 and needs no model.
- **Verified events** from the watch (game played, outfit changed, timer used) are counted automatically, because they come from what actually happened, not from speech.
- **"Remember that…"** from her creates a `proposed` fact in the words the watch heard. It is not live until a parent approves it: recognition mishears, and a misheard fact repeated back as truth is worse than no memory.
- **Distilled proposals** from transcripts come later, generated by a model running on our own hardware overnight (latency does not matter here). A cloud model may do this only under the same provider gate as tier 2. Proposals never write themselves.

"Forget that" from her retires a fact immediately on the watch and on next sync; a parent can restore it. Contradictions are resolved by a parent, never automatically.

## 3. Scope and prioritization
**P0-S (gift candidate):** `FriendStore`; Friend surface; mouth/eye rig on the selected Friend, then anchor table for all nine; envelope-from-PCM sync; authored lines for time, joke, timer done; exclusive transient audio focus and a direct cancel hook from the alarm path (no wider audio refactor).
**P0-0:** recognition; hold gesture; `VoiceController` with cancel on ambient/pause/page change/alarm; registry actions from R2 — open safe pages/games, back/home, time, timers, local music play/pause/next, volume within a fixed ceiling, cached weather, Friend and wardrobe changes — each only after its domain API is audited and wrapped.
**Gift (tiny):** a parent-written memory card bundled at build or pushed over ADB — her name for the Friend, favourite game, colour and a few facts — used in authored lines. No sync, no server.
**P1:** memory wiki, parent-app editor, card sync, "what do you remember", "forget that", "remember that…" proposals, verified-event counts; transcript store on the watch, sync, server table and parent-app view; answer bank, on-watch matcher, 150–300 entries; alarms create/change/delete with confirmation; BunnyTalk handoff (opens compose; no AI access to messages).
**P2 (tier 2):** text gateway, policy pipeline, safety suite, home-Wi-Fi allowlist, kill switch, daily turn cap, provider hard budget.
**Later:** distilled memory proposals from transcripts (own hardware); side-button long-press trigger (assistant-role spike), parent PWA controls, viseme-quality lip sync, making the Friend the permanent home face.
**Never:** browser, contacts, payments, links, location/health queries, background listening, arbitrary intents, system settings, cloud audio.

## 4. Release gates
Parent consent, release authorisation and supervised testing with her are granted by the owner; they are no longer gates. What remains:

**Tiers S–1:** the only network use is transcript upload to our own server (packet capture with a synthetic sentinel: nothing goes anywhere else); no audio stored anywhere; transcript text exists only in the encrypted store and the server table, never in logs, crash reports, push payloads or this repository; every spoken line parent-approved.

**Tier 2**, before any of her words are sent, including in debugging:
- **Provider terms.** ZDR granted and confirmed on the exact organisation, project, endpoint and model — or a self-hosted model. This is the provider's rule, not the family's; endpoint eligibility is not approval. Text still counts: she may say her name or school and the gateway cannot reliably strip it.
- **Output safety.** Moderation on input and on the full candidate reply; deterministic checks (length, no URLs, no asking for personal details, no dependency or secret language); fail closed to an authored line on any validator error or timeout.
- ≥100 synthetic adversarial cases with zero critical unsafe outputs or actions, plus ordinary-question success. A small suite is evidence, not proof.
- Memory sent to the provider is limited to approved facts relevant to the turn, never the whole card and never raw transcripts; first name only if a parent marks it sendable.
- Home Wi-Fi allowlist enforced; kill switch tested; no payload logging on the path. The transcript is written by our gateway to our table; the provider side stays zero-retention.
- Danger disclosures: authored reply pointing to a trusted adult plus a parent-contact action; no promise of rescue.

Not solved here: the incomplete kiosk boundary and BunnyTalk's deployment/device checks. If this is ever offered beyond the family, it needs its own privacy and legal review.

## 5. Delivery sequence
| Milestone | Work | Exit |
|---|---|---|
| **BV0 measure** (about a day, real watch, lockdown on) | Mouth-region re-raster time and full-figure frame time during audio playback; offline TTS voice; on-device recogniser availability in airplane mode; 30 scripted commands by an adult and by her; RAM with a bundled recogniser if needed; mic level through the enclosure; Wi-Fi wake time | Written decisions in `docs/benchmarks/`: render approach, recogniser (a)/(b)/none |
| **BV1 Friend speaks** | `FriendStore`, surface, rig on one Friend, sync, authored lines; then all nine + representative hats/glasses/muzzles | Scorecard S rows measured on watch; nine pass visual check |
| **BV2 tier 0** | Recognition, hold gesture, controller, registry actions | Airplane-mode commands pass with her voice |
| **BV3 tier 1** | Answer bank, matcher, content | Wrong-match and miss rates measured |
| **BV4 tier 2 build** | Gateway, policy, safety suite, adult text only | Engineering gates pass with the child flag off |
| **BV5 tier 2 enable** | Provider approval evidence | On for home Wi-Fi, or off with the blocker recorded |

**Gift build — owner decision: voice input is required, not optional.** Tier S and tier 0 are both gift scope. Wanting it does not make recognition work, so the order is fixed: BV0 tonight decides *how*, not *whether*.
- **Tonight (BV0 with her):** install the debug build, run `VoiceProbeActivity` in airplane mode with lockdown applied. Record the availability line, then have her say the 20 command phrases twice each into Listen, and once each into Record (the saved takes become the regression set, kept off this repository).
- **If on-device recognition is available and ≥80% of her phrases are heard usably:** build tier 0 on it.
- **If unavailable or worse:** go straight to the bundled constrained-vocabulary recogniser and score it against her recorded takes before touching UI. A 20-phrase grammar is far easier than free dictation, so this is the likely path.
- **If both fail on her voice:** the gift ships tier S plus large touch targets on the Friend surface for the same commands, and voice input follows as the first post-gift update. This is the only case in which voice input slips.
- Tiers 1–2 are post-gift. Submit the ZDR request now; after 30 days without approval, tier 1 is the product and self-hosting on our own server becomes the tier 2 route to evaluate.

## 6. Acceptance scorecard
Design targets, not results.
- **Identity:** all nine selectable and speaking in the current outfit; correct avatar after recreation and relaunch; one persistence source.
- **Mouth:** onset and offset within 100 ms p95 of audible speech (high-frame-rate capture against a test tone); no motion on unheard audio; mouth-region updates ≥20 fps during speech with no audio glitches; CPU, memory and temperature recorded.
- Listening indication ≤150 ms p95 after hold begins. Cancel stops mic, audio and mouth ≤250 ms p95.
- **Recognition:** ≥90% of 50 scripted commands produce the correct action for her voice; wrong-action rate ≤2%; low confidence asks again. Adult and child reported separately.
- Tier 0/1 release-to-first-audio p50 ≤1.5 s, p95 ≤3 s in airplane mode. Tier 2 on warm Wi-Fi p50 ≤4 s, p95 ≤8 s; cold Wi-Fi reported separately, give up honestly at 10 s.
- Every advertised action passes a deterministic test and a physical smoke test; unsupported ones are not exposed. No duplicate action on retry.
- No stuck mic or audio focus in 100 cancel/lifecycle trials including alarm during listen and during speech.
- Zero network and zero capture while idle, ambient or disabled. Nothing she says in logs, cache or crash reports; transcript text only in the encrypted store and server table.
- Memory: the Friend never states a fact that is not `approved`; a retired fact is never spoken again after the next sync, and immediately on the watch that heard "forget that"; the card survives restart and offline weeks; "what do you remember" lists exactly the live card.
- Transcripts: every completed turn appears once in the parent app after the next home sync; none lost or duplicated across watch restart, offline days and server restart; a deleted transcript is gone from server and backups within the retention window.
- Battery: 8 h idle A/B ≤3 points extra; 20 short interactions ≤10 points extra (provisional).
- Tier 1: wrong-match rate ≤5% on a held-out question list.

## 7. Risks
- **Renderer too slow with audio running:** partial re-raster first; then lower mouth-region resolution or cadence; never trade away audio or cancel. If even that fails, record it and reconsider a GPU path as separate work.
- **No usable on-device recognition:** fallback (b); if that fails, tier S still ships and voice input waits.
- **Her speech recognised poorly:** small grammar, confirm on the Friend for mutating actions, "say that again" over guessing, touch equivalents.
- **Lockdown breaks speech services:** test with lockdown applied; if the Assistant package is required, record the trade-off rather than silently re-enabling it.
- **ZDR refused or unanswered:** tier 1 is the product; 30-day time box; self-host evaluated after.
- **Mouth rig looks wrong on some animals or outfits:** flag stays off until all nine pass; Sprout and protruding muzzles checked explicitly.
- **Stale OS (June 2025 build):** re-run BV0 after any update; do not update just before the gift.
- **Audio contention:** exclusive transient focus plus alarm cancel hook; shared lease across all owners deferred until it can be regression-tested.
- **Transcripts are recognised text, not what she said.** Misrecognitions will read oddly or wrongly; the parent view labels them as "heard as". Away from home the mic can pick up another child's words, which would then be stored: capture stays hold-to-talk and short, and D5 decides whether away-from-home turns are kept.
- **Memory becomes an attachment mechanic.** Facts only, used when they change the answer; no emotional recall; reviewed against the list in §1 before each content update.
- **Memory fills with wrong facts.** Nothing derived from speech is live without parent approval; every fact links to its source transcript.
- **Memory becomes a chore for the parent.** If approvals pile up, the design has failed: keep proposals few, batch them, and let unapproved ones expire after 14 days.
- **Transcripts change what a server breach exposes.** The server becomes a store of a child's questions. Same host hardening as BunnyTalk, encrypted table, short retention.
- **Cost (tier 2):** daily turn cap, provider hard budget, kill switch.

### Decisions for the owner
- **D1 — transcript retention.** Recommended 30 days, matching BunnyTalk, with manual delete.
- **D5 — away-from-home turns.** Keep transcripts of everything, or only of turns made on home Wi-Fi. Recommended: keep everything, since commands are short, but review after the first school week.
- **D2 — ZDR request** now, 30-day time box.
- **D3 — gift freeze date** after which voice is in or out.
- **D4 — character doc.** Mark `companion-v1.md` superseded as the assistant identity, or reconcile it with the Friends.
- Decided: Friend is the assistant (R2); hold-to-talk; supervised testing with her; consent; parents see full text transcripts and she is told; the Friend has a parent-governed memory.

## 8. Definition of done
Tier S: on the physical watch, lockdown applied, airplane mode — her selected Friend, in its outfit, speaks authored lines with a mouth that follows the sound, for all nine animals, alarms and existing audio unaffected, scorecard measured. Tier 0: the same Friend carries out spoken commands with verified results. Tier 1: answer bank with measured match quality. Tier 2: only with every §4 gate evidenced; a disabled cloud feature is described as disabled.

## References (checked 2026-12-17)
- [Android Wear voice input](https://developer.android.com/training/wearables/user-input/voice), [SpeechRecognizer](https://developer.android.com/reference/android/speech/SpeechRecognizer), [Wear OS 5.1](https://developer.android.com/training/wearables/versions/5-1)
- [OpenAI under-18 guidance](https://developers.openai.com/api/docs/guides/safety-checks/under-18-api-guidance), [data controls](https://developers.openai.com/api/docs/guides/your-data)
- [Original plan](2026-12-10-bunnyos-product-and-implementation.md), [BunnyTalk](2026-12-16-bunnytalk-pwa.md), [character](../character/companion-v1.md), [device inventory](../device-inventory.md)
