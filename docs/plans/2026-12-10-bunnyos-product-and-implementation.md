# bunnyOS — Product & Implementation Plan
**Status:** planning only · **Date:** 2026-12-10 · **Target:** Google Pixel Watch 2 (Wear OS) · **Owner:** George

## 0. Vision and non-negotiables

bunnyOS is a one-of-one, child-friendly digital companion for Charlotte, built from a Pixel Watch 2 with a damaged strap connector and re-housed as a custom 3D-printed pendant, bag charm, or pocket object. It should feel like a magical little object, **not** a smartwatch or an Android launcher. One coherent universe: a living character, generative artwork, small games, and music, with a playful voice layer and optional parent-controlled location features.

**We are using Wear OS, not AsteroidOS.** Keep Google's hardware support, Bluetooth, Wi-Fi, audio and YouTube Music. Make the *product experience* completely bespoke. Do not assume root is required; do not root or flash until a clear, tested blocker and recovery procedure exist.

**Quality bar**
- Delightful, editorial, distinctive visuals; no clone of Google's watch UI or an ordinary apps grid; no generic chatbot conversation as the home screen.
- Works offline for the essential play loop. Internet is an optional capability, not the premise.
- No public browser, social apps, messaging, ads, purchases, unsolicited notifications or open-ended external contact in the normal child experience.
- Child privacy by design: clear microphone state, parent-owned settings, local-first data, minimal retention. No passive recording.
- One-hand / one-tap interactions and forgiving touch targets on a circular screen. Pendant orientation and motion must be tested, not assumed to match wrist gesture conventions.
- Never claim tracking is reliable until field-tested. Do **not** replace an existing proven child tracker with this prototype.
- A Christmas gift is a **minimum lovable product** target, not a justification for unsafe flashing or an unfinished device.

## 1. Decisions and architecture

### Three implementation options considered
| Route | Impact | Effort | Risk | Reversibility |
|---|---|---|---|---|
| Normal Wear OS app + bespoke immersive UI | High | Low–medium | Low | High |
| App + custom watch face + controlled app restrictions | Very high | Medium | Medium | High if using user-level ADB |
| Rooted/modified Wear OS system shell | Maximum system control | High | High (boot, OTA, pairing, child security) | Conditional on recovery |

**Decision:** ship route 1, prototype route 2 once the core experience is working, consider route 3 only with documented evidence of a specific blocker. Never silently escalate to system modification.

### Target architecture
```
watch/
  app/                  Kotlin Android/Wear OS app, single immersive activity
  ui/                   Compose for Wear OS; custom Canvas scenes and interaction layer
  graphics/             OpenGL ES renderer for procedural effects if Canvas fails perf budget
  world/                Deterministic state machine, scene transitions, clock/steps/motion
  character/            Character state, animation, reactions, offline dialogue templates
  games/                Each game sandboxed as an independently testable scene
  audio/                Android Media3 playback + media session / licensed integrations
  voice/                Tap-to-talk, audio capture, ASR, TTS, routing, permission state
  ai/                   Pluggable command interpreter (rules -> local model -> optional cloud)
  connectivity/         Network controls, BLE, approved pairing and secure parent sync
  persistence/          Local preferences, child-safe saves, migration
  platform/             Wake/sleep, ambient, permissions, accessibility, diagnostics
companion/              Optional parent phone app/service; NOT required for offline play
hardware/               Enclosure drawings, charging clearance, clasp and safety tests
docs/                   Plans, ADRs, evidence, device logs, test matrix
tools/                  ADB scripts, build/benchmark helpers; default read-only
```
Structure is a target, not an instruction to generate empty boilerplate modules upfront. Add modules only when they become useful. Prefer Kotlin + Compose for Wear OS for scene UI, Canvas initially, OpenGL ES for effects that demonstrate a real need. Keep the AI behind an interface and *never* let model output directly call arbitrary Android APIs.

**State model:** finite scenes `HOME / CHARACTER / GAME / MUSIC / ART / SETTINGS_PARENT` with explicit foreground/background, ambient, offline and error states. Render from state; only typed actions mutate state. Every physical/voice gesture resolves into the same action schema. Use versioned local saves and deterministic replay traces for debugging.

## 2. Stage A — Device foundation, OS behavior & development access

**A0 — Safe inventory (no modifications)**
- Confirm Pixel Watch 2 identity, Wear OS version/build, free RAM/storage, battery health proxy, screen specs, audio output, Wi-Fi, BLE, GPS, charging and crown/button accessibility.
- Connect via Pixel Watch 2 data-capable charging cable, enable developer options and USB debugging, run `adb devices`, record `adb shell getprop` and package list **without publishing serials or tokens**.
- Record current pairing dependencies: watch normally pairs to Android, while parent uses an iPhone. Validate what provisioning, updates, permissions and app installations require an Android handset; do not promise an iPhone-only workflow.
- Test recovery *before* experimenting: exact matching Google factory image/build, bootloader/fastboot visibility, appropriate cable, backups. Record verified procedure and risks in `docs/device-recovery.md`.
- Capture stable baseline: boot time, idle drain, screen-on drain, temperature under media, Bluetooth speaker pairing and YouTube Music availability.

**A1 — Build and deploy**
- Android Studio/Gradle Kotlin project with pinned toolchain, reproducible debug APK, Wear OS emulator configuration, physical-watch deployment, lint/unit tests, CI build without hardware.
- One launchable full-screen activity draws a custom scene, handles tap and crown, survives sleep/wake and process restart.
- Developer-only diagnostics overlay: fps/frame times, scene, audio/mic/AI state, free memory, battery, errors; disable for gift build.

**A2 — Dedicated 'OS' experience**
- Investigate custom watch face using current Watch Face Format, app handoff, resumption, screen timeout, system back/navigation and ambient modes. *A fullscreen activity is not a genuine replacement for the system home UI.*
- Separate watch-face surface and interactive application when necessary; document the transitions and whether the device returns to Google's launcher.
- Experiment with disabling nonessential user-facing packages using reversible ADB user-level operations **only after** recording package names and dependencies; never disable Play services, pairing or media dependencies blindly.
- If an actual system HOME replacement/kiosk is needed, verify launcher roles and Wear OS restrictions on this firmware. Do not assume normal Android device-owner/kiosk semantics work on a watch.
- Root decision gate: demonstrate a user-visible failure which cannot be resolved without root; capture exact firmware match and tested restoration path; maintain rollback checklist, do not relock a modified image, avoid unattended privilege escalation.

**Exit criteria:** reliable build/install, one cohesive custom startup/home-to-world experience demonstrated on the physical device, reliable wake/ambient behavior, and documented non-destructive recovery. No loss of charging, audio, pairing, or YouTube Music from system changes.

## 3. Stage B — Visual OS and interaction language

**B0 — Design system**
- Round-screen layout grid; safe areas, typographic scale, color system, subtle materials, animated character silhouettes, day/night palette, no accidental edge clipping.
- Define motion rules: direct response; avoid animation on repetitive controls; no pointless transitions; short interaction feedback; reduced-motion mode.
- Develop an original identity: a living universe rather than cards, icons, lists and settings. Establish three visual directions as prototypes, then choose one.

**B1 — Vertical-slice world**
- Home scene: one expressive character, time subtly integrated, tap to talk, swipe or crown to move between worlds.
- World engine: deterministic animations, motion sensor input with low-pass filtering and pendant orientation calibration, touch hit-testing, haptics and audio.
- Ambient: simplified static/low-refresh state, burn-in considerations and proper wake/resume. No expensive continuous rendering when screen is off.
- Scenes: HOME, ART, MUSIC, GAME shell with shared navigation and back behavior; parent-only settings behind an intentional adult gate.
- Accessibility: legible type, reasonable audio levels, control labels where applicable, no dependence on fine motor precision.

**Performance targets (initial hypotheses; measure and revise):** responsive input under 100 ms when foreground, smooth interaction aiming at 30 fps minimum for procedural effects, no jank spikes from model loading; establish a screen-on battery budget from baseline instead of inventing hours of runtime.

**Exit criteria:** physical-watch demo showing polished scenes, reliable navigation, sleep/wake, no accidental Google UI during normal child journey *except documented system boundaries*, and video evidence plus frame-time/battery measurements.

## 4. Stage C — Voice, local intelligence, and safety

**C0 — The boring but essential voice pipe**
- Push/tap-to-talk first. Clear animated listening indicator, microphone permission gating, noise/timeouts, cancel/retry; never always-on recording.
- Test Android on-device speech recognizer availability *on this exact build*; provide deterministic offline small-vocabulary recognition if unavailable. Speech-to-text, LLM and text-to-speech are distinct subsystems.
- Evaluate on-device TTS voice availability, latency and output routing; optional prerecorded character sounds for expressiveness.
- Start with deterministic command grammar: `start_game`, `set_scene`, `set_palette`, `play_music`, `pause_music`, `character_emote`, `repeat`, `help`.

**C1 — Pluggable intent engine**
- Define schema-constrained `Intent -> ValidatedAction`. All actions allowlisted, typed, bounded, and check scene, parent rules and offline capability. Never give AI raw tool execution, network requests or unrestricted messaging.
- Baseline rules/keywords on test set; log non-sensitive intent/outcome counters, not raw child speech.
- Explore Google's LiteRT-LM modular runtime and quantized **270M-class** models, particularly function-calling tuned ones. Google has shown LiteRT-LM on Pixel Watch hardware for Smart Replies, **not** a public proof that Gemma/FunctionGemma runs responsively on Pixel Watch 2.
- Prototype text-in/text-out benchmark in isolation first; capture model filename/license/quantization, binary footprint, cold/warm start, TTFT, tokens/s, peak PSS/RSS, temp, battery and crash rate. Test 1, 2 and 5 minute idle; avoid background keep-alive by default.
- If local inference is too slow or memory-hungry, retain rules for offline commands and use an optional parent-managed phone/cloud model for creative conversation when online.
- A child-specific content boundary applies even to local models: no unbounded emotional dependence, secrecy demands, collecting personal details, contact with strangers, dangerous instructions, external links or purchases. Character clearly fictional; parent can inspect/reset memory, turn AI off, and control connectivity.

**C2 — Conversation and character**
- Character persona as explicit design artifact; bounded turn lengths, context, safe prompt/response system, interruptions and graceful offline response.
- Separate authored dialogue from generative responses; model cannot invent new permissions.
- Train/evaluate with 100 short child-style utterances spanning accents, misrecognition, requests to change scenes, music, off-topic and unsafe requests. Benchmark accuracy + rejection/fallback + latency.

**Exit criteria:** touch-to-talk on actual watch changes a scene and speaks back, works for core commands with network disabled, has visible listening state, survives interruptions, and publishes measured local-model decision (ship / defer) rather than assuming success.

## 5. Stage D — Capabilities and content on top

**D1 — Character / companion (first lovable feature)**
- Expressive creature with sleep/wake, curiosity, joy, reactions to steps/movement and time of day, not manipulative streaks or notifications.
- Tiny garden/world grows through play; local, resettable state; special Christmas reveal.
- Commands and touch/motion map to the same actions.

**D2 — Two games (small, finished, replayable)**
- Tilt maze (movement calibration, fallback touch steering for pendant).
- Star catcher / garden rhythm / memory game: choose one based on playtesting; short sessions, forgiving hitboxes, no monetization.
- Test pause/resume, battery, orientation, haptics, sound level, no data loss on app kill.

**D3 — Music**
- Preserve YouTube Music on Wear OS; verify installation, account/Premium requirements, downloads, controls and Bluetooth output on this watch. Do not assume undocumented APIs expose full browsing/control of the catalogue.
- Implement media-session aware now-playing controls where permitted; user can intentionally enter Google's YouTube Music UI if integration requires it, but note this breaks the fully enclosed experience.
- Alternative: a small *licensed/local* music player using Media3 with parental file transfer; offline playlist, volume, local artwork and reactive visuals; this is the reliable custom-UI path.
- Pair a Google/Nest speaker over Bluetooth A2DP and test actual media routing. Google Cast/YouTube Music remote requests are a separate feature, not automatically unlocked by Bluetooth.

**D4 — Tracking / find-me (optional, not a safety promise)**
- Evaluate GPS location with watch Wi-Fi/LTE availability and parent phone connectivity; document Wi-Fi-only vs LTE hardware, cellular provisioning and background location policies.
- Design **only authorized guardian access**, consent, encryption, retention/deletion and clear status. Test last-seen and latency in real environments. No covert surveillance.
- BLE proximity and last-seen are not crowdsourced tracking. Do not claim Find My/AirTag support. Retain existing trusted tracker for school/safety.

**D5 — Enclosure**
- CAD shell with exposed charging contact area / removable insert, crown access, speaker/mic ports, airflow, drop cushion, optional bag clip and breakaway necklace configuration.
- Avoid skin/neck risks, magnets that dislodge, sharp edges, overheating, inaccessible charging, trapped battery. Wearable form evaluated with real child comfort and adult supervision.
- Prototype in inexpensive print before finishing; track fit, mass, temperatures while charging/playing, cord breakaway behavior.

**Exit criteria:** one delightful character + two complete games + satisfying ambient art + functional local music, optional YouTube Music integration clearly documented, secure parent controls, safe enclosure. Tracking only ships with independently measured reliability.

## 6. Delivery plan: milestones, dependencies, gates

| Milestone | Slice | Depends on | Demo / proof |
|---|---|---|---|
| M0 | Hardware/dev/recovery inventory | Physical watch + Mac | ADB and baseline report |
| M1 | Wear OS application skeleton | M0 | APK on device; touch/crown + diagnostics |
| M2 | bunnyOS visual world | M1 | Home/character/art/music scene walkthrough |
| M3 | Offline voice commands | M1 + M2 | Spoken commands control visuals with Wi-Fi off |
| M4 | Tiny-model feasibility | M3 | Repeatable benchmark; explicit ship/defer |
| M5 | Playable companion + games | M2 + command schema | Child-playtested 2-game demo |
| M6 | Music integration | M1 + M2 | Local audio and Bluetooth speaker; YT Music test |
| M7 | Enclosure and gift release | M2/M3/M5/M6 | Physical pendant/charm ready, rollback documented |
| M8 | Optional tracker and rooted OS work | Proven need + recovery | Separate measured pilot, never critical path |

M2/M3/M5/M6 can be developed in parallel after basic contracts are stable. Enclosure exploration starts immediately using CAD/reference measurements, but final fit requires device access. Do **not** block the gift on M4, M8 or root.

### Priorities
- **P0:** boots, charges, safe enclosure, responsive visuals, two games, a lovable character, offline reliability.
- **P1:** tap-to-talk commands, local music + Bluetooth speaker; YouTube Music if integration proves practical.
- **P2:** local small LLM, richer conversational storytelling, custom watchface/OS takeover.
- **Exploratory:** LTE/GPS guardian tracking, wake word, root, crowdsourced network support.

### Definition of done, every milestone
Working code/build and repro steps; emulator tests plus **physical-watch** verification for hardware claims; screenshots/video proof; no silent failure; battery/memory impact logged; permissions reviewed; regression checklist updated. Do not mark a physical feature as delivered based on mock/emulator tests. Each milestone has a clear rollback. Project agents must run build, lint and tests on pull/merge; report what was actually run.

## 7. Risk register and mitigations

1. **Wear OS escapes our shell** (watch face timeout, launcher, buttons, system dialogs): document boundaries; use companion watch face/ongoing activities where valid; no unverified "kiosk" guarantees.
2. **Root/flash bricks watch or compromises privacy:** defer; verify exact build, matching factory image and USB fastboot restoration first; no blind removal of system packages.
3. **Pixel Watch 2 wants Android phone setup:** audit early; find an available Android device or supported provisioning path; no assumption iPhone app solves it.
4. **Local model consumes too much battery/latency:** benchmark and gate; rules-first interpreter, cold-load on demand, cloud optional under parental control.
5. **Voice ASR unavailable offline:** use small-vocabulary recognizer/pre-recorded prompts; all games fully operable without speech.
6. **YouTube Music integration constrained by app/API/DRM:** keep official app installed and use system media controls when supported; fallback to properly licensed local media.
7. **Child tracking fails out of range:** don't market or rely on it; use existing tracker; separate feature and independent field tests.
8. **Pendant heat, charging or safety issues:** measure, protect contacts, drop-test, use breakaway design; default bag charm if necklace fails safety assessment.
9. **Scope explosion before Christmas:** no full platform rebuild; cut cloud chat, local LLM and system replacement before cutting quality of core experience.

## 8. Repository conventions and immediate next actions

- Main branch stays releasable. Plan/code changes through small scoped PRs with explicit verification.
- No credentials, child recordings, device serials, personal location or proprietary firmware blobs in git.
- Write short ADRs for renderer choice, OS shell strategy, ASR, model runtime, music and enclosure.
- Create CI for Gradle build, formatting, static analysis, unit tests once source exists.
- Record device evidence in `docs/device-inventory.md` and `docs/benchmarks/`; redact secrets and IDs.
- Start now with M0 and M1: confirm ADB physical link; inspect build/permissions; create bare app that draws one original bunnyOS scene and responds to touch/crown. **Do not unlock, root or flash as part of M0/M1.**

## Primary references (verified 2026-12-10)
- [Wear OS UI guidance](https://developer.android.com/training/wearables/user-interfaces)
- [Wear OS always-on and ambient behavior](https://developer.android.com/training/wearables/always-on)
- [Wear OS Watch Face Format setup](https://developer.android.com/training/wearables/wff/setup)
- [Official Pixel Watch factory images / unlock warning](https://developers.google.com/android/images-watch)
- [LiteRT-LM source](https://github.com/google-ai-edge/LiteRT-LM)
- [Google's Pixel Watch LiteRT-LM Smart Replies engineering article](https://developers.googleblog.com/en/on-device-genai-in-chrome-chromebook-plus-and-pixel-watch-with-litert-lm/)
- [Google AI Edge samples, including offline voice assistant](https://github.com/google-ai-edge/litert-samples)

## Explicitly not yet proven
Actual current watch build, pairing status, installed apps, support for Android on-device recognition, local Gemma inference/latency on Pixel Watch 2, continuous system-shell takeover, YouTube Music control depth, enclosure fit and child tracking reliability. All require device-level tests; do not turn hypotheses into claims.
