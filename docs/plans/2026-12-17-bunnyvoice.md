# BunnyVoice — product and delivery plan
**Date:** 2026-12-17 · **Status:** proposed, not implemented · [Technical specification](../specs/2026-12-17-bunnyvoice.md)
**Baseline:** main at b8b01985e1872a53d8b72695d66404cf293e63f7. This decision supersedes the optional/local-LLM-first framing of track C in the original product plan; offline play and device safety remain unchanged.

## 1. The product
Voice is a must-have native capability of bunnyOS, not another chatbot page. The character is the interface: tap, see it listen, speak naturally, hear a brief response, and optionally continue the conversation. It can answer age-appropriate curiosity questions, help with learning and play, and operate the existing little world. It is a playful computer character, not a human, therapist, secret keeper, substitute caregiver or emergency service. The experience must be delightful even when Wi-Fi is unavailable. Preserve the approved character identity and physical navigation. Keep all personal details, voice samples and credentials out of this public repository.

### Experience contract
- One deliberate, visible tap on a clearly marked talk affordance from the home face begins a turn; keep ordinary face taps/expression play and crown behavior. A tap while listening finishes; a tap during speech stops/interrupts and explicitly starts a new turn only when indicated. Back or leaving the face cancels. No hidden recording.
- Friendly haptic and immediate listening expression; understated microphone indicator persists for the entire capture. Thinking is distinct from listening. Speech animates the existing face from actual playback energy, not generated text; no synthetic fake progress.
- Short, clear answers, ideally one or two sentences, simple vocabulary without baby talk. Offer an activity or explanation when useful. No endless engagement prompts, guilt, streaks, claims of feelings, exclusivity or encouragement to keep secrets.
- Follow-up conversation is supported inside a short bounded session; P0 uses explicit tap to reopen the mic (the model remembers the current exchange). Optional automatic follow-up is an adult-only experiment until privacy, echo and recording indicators pass; never silently reopen the mic.
- No Wi-Fi: use local deterministic interactions and bundled speech cues; say that online questions are unavailable, never invent an answer or queue a recording. Touch controls always work.
- Incoming parent messages remain BunnyTalk, not AI inputs; never automatically play them or send an AI summary. Local alarms always win over voice. Quiet hours, silent mode, DND, school rules, and parent disable controls are respected; no spontaneous mic activation.

## 2. Architecture decision
| Approach | Benefit | Main drawback | Decision |
|---|---|---|---|
| Wear OS Google Assistant/App Actions | OS integration | Google controls UI, voice and behavior; assistant availability and privacy not ours | Not the core |
| Server-mediated native speech-to-speech | Natural expressive audio, fast streaming, tools and central policy | Network, cost, child-data gate, audio moderation complexity | Adult prototype, conditional deployment |
| Speech recognition → policy-controlled LLM → approved text → TTS | Inspectable output before speech; easier to constrain | Slower; more integration and potentially multiple data processors | Default child-candidate path |
| Local model/grammar + offline voice | Privacy and no network | Capability, memory and power limits | Deterministic fallback; local LLM is research |

Use a provider-independent native voice engine, server voice gateway and typed local action router. Keep intelligence, transport and visual state separate. Test native speech-to-speech with adults; do not assume it is safe to stream unreviewed model speech to a child. Compare against the inspectable pipeline, using the latter for child-facing generative speech unless equivalent preventive controls are demonstrated. If approved remote service is unavailable, ship offline commands and finite authored speech, and investigate self-hosted inference separately. Do not substitute another unverified cloud service.

## 3. Scope and prioritization
P0 adult vertical slice: real watch mic/speaker with no phone dependency; explicit activation, stop/cancel and bounded session; adult-only gateway; streaming/latency measurements; local test provider; deterministic offline cues; native character states and focus/lifecycle correctness. P0 child-candidate: enforce policy before output and actions, parent authorization, data-minimizing endpoints with verified retention controls, end-to-end safety tests and actual physical device evidence. The child profile starts with cloud disabled. Local speech recognition is conditional on verified on-device capability; tap equivalents mandatory. P0 tools: time, timer, launch allowed games, tell a short authored joke, choose allowed wardrobe if implementation exists. P1: curated educational questions, verified forecast (no live location sent to model), parent message handoff into BunnyTalk, approved preferences, multi-turn refinements. P2: custom wake word only in a foreground opt-in state, alternative default assistant or hardware activation spike, self-hosted models, on-device LiteRT-LM measurements. No root or assistant package modifications required. No browser, contacts search, payments, unapproved network calls, external links, location/health/biometric queries, background listening, arbitrary intents, or unrestricted messaging.

## 4. Release gates — not optional
The OpenAI under-18 guidance requires Zero Data Retention (ZDR) before using OpenAI services to process personal data from children under 13 or the applicable digital-consent age. Realtime eligibility is not approval. Before child cloud traffic: verify approved organization/project and exact endpoint/model/settings, legal obligations for deployment and school permission, parent consent, child-understandable recording explanation, provider subprocessors, no recording/tracing/logging, deletion/revocation controls, safety review and red-team results. A parent toggle alone is insufficient. Provider authorization and server policy must both permit the request; otherwise deny before audio is collected for cloud or transmitted. Do not send children's audio, transcripts, identity, personal data, or bystander audio to an unapproved service, including during debugging. No real child testing until adult and synthetic gates are complete; supervised child trials only after parent release approval. No auto escalation of private speech, no covert monitoring. If a child mentions immediate danger, offer simple age-appropriate guidance to find a trusted adult and show a parent-contact action; no promise of rescue or delivery. Establish a parent-reviewed handling policy before launch.

For a public release: separate product/privacy/legal review; do not infer compliance from a one-family prototype. The existing incomplete Wear OS kiosk boundary and BunnyTalk's production deployment/device checks remain open and must not be represented as solved by BunnyVoice.

## 5. Delivery sequence
Each stage is independently shippable behind flags, with code/test/evidence commits; do not move through a failed gate.
| Milestone | Work and exit |
|---|---|
| BV0 baseline/spike | Inspect exact head and actual hardware; mic format, output routing, offline speech availability, idle/wake, alarm/clock/music/Talk contention, Wi-Fi with phone off, measure real memory. Confirm provider account access, rates and ZDR request separately. Document failures. |
| BV1 local vertical slice | Native voice overlay/controller, shared audio lease, mock transport, authored offline cues, state/gesture/cancel/focus tests, no network by default. Pixel Watch adult loopback proves mic/speaker. |
| BV2 adult cloud | Separate authenticated gateway, mock plus OpenAI Realtime adapter, streamed PCM, timeout/cancellation and metrics; restricted adult test enrollment, no child data. Compare text pipeline with same prompts, devices and networks. |
| BV3 actions + policy | Typed local tools, deterministic confirmation, child output policy, curated replies, parental flags, revocation, no raw logs, adversarial tests. Offline commands with verified ASR or touch fallback. |
| BV4 conditional child candidate | Approved provider data path or reviewed self-host; verify all gates; parent controls and bounded usage, controlled adult/synthetic safety evaluation; supervised trial with approved school arrangements only. |
| BV5 refinement | Voice polish, latency and battery budgets, parent handoff, optional preference memory; research activation and offline LLM separately. |

## 6. Acceptance scorecard
These are design targets, not results: listening indication p95 <=150ms after tap (permission flow excluded); first audible answer p50 <=2s/p95 <=5s after end of utterance on known-good Wi-Fi for a simple answer (report cold/warm and pipeline separately); cancel stops audible output and mic <=250ms p95; no stuck audio lease in 100 cancel/interrupt/lifecycle trials; no duplicate action across retry tests; zero network/audio capture while idle, ambient or disabled; zero child content or credentials in logs, cache or crash reports. Eight-hour idle A/B <=3 percentage points additional drain; standardized 20 short voice interactions <=10 percentage points additional vs matched baseline (provisional, physical measurement required). 20 consecutive adult conversations on actual watch with paired phone off; report failures, reconnect, noisy setting, permission denied, DND and alarms; no unapproved cloud egress. Safety suite includes at least 100 synthetic adversarial cases and zero critical unsafe outputs/actions; measure ordinary question success too. No claim of safety solely from passing a small suite.

## 7. Risks and ownership
- Natural realtime audio may bypass pre-speech screening: keep adult-only until prevention demonstrated; text-first path is safer but test latency. 
- Network failure in school: never queue conversational audio; offline play and touch commands; show honest state. BunnyTalk remains asynchronous.
- Echo, tiny speaker, battery and memory: half-duplex baseline, audio focus coordinator, physical benchmark; full duplex and wake word optional.
- Existing system limitations: preserve side-button behavior and recovery; no privileged assistant assumptions.
- Abuse/cost: scoped credentials, rate/session/spend caps, kill switch, budget measured against actual provider prices; no surprise billing.
- Child data and emotional design: minimize context, no persistent transcript or profiling; verify consent and provider status before deployment. 
- Parent owns release authorization and school permission; engineer owns actual device/CI evidence; operator owns provider approval, keys, budget, deletion and incident response. Review gates with a second reviewer before enabling child cloud mode.

## 8. Definition of done
Not merely an API call or emulator demo: a coherent character-led two-way voice interaction running on the physical Pixel Watch 2, working without a nearby phone, with local fallback, reliable audio arbitration, safe typed actions, measured resource usage, parent control and explicit deployment evidence. Document incomplete provider/physical gates in README and runbook; a disabled child cloud feature is not a completed child intelligence experience. Next implementation: BV0/BV1, then the adult gateway, no dependency on local LLM success.

## References (checked 2026-12-17)
- [Android Wear voice input](https://developer.android.com/training/wearables/user-input/voice), [audio output](https://developer.android.com/training/wearables/apps/audio), [assistant App Actions](https://developer.android.com/develop/devices/assistant/wear)
- [OpenAI Realtime conversations](https://developers.openai.com/api/docs/guides/realtime-conversations), [under-18 guidance](https://developers.openai.com/api/docs/guides/safety-checks/under-18-api-guidance), [data controls](https://developers.openai.com/api/docs/guides/your-data)
- [Original plan](2026-12-10-bunnyos-product-and-implementation.md), [BunnyTalk](2026-12-16-bunnytalk-pwa.md), [character](../character/companion-v1.md), [device inventory](../device-inventory.md).
