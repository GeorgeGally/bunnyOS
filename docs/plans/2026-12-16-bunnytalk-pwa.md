# BunnyTalk — product and implementation plan
**Date:** 2026-12-16 · **Status:** proposed, not implemented · **Companion:** [technical specification](../specs/2026-12-16-bunnytalk-pwa.md)

## 1. Goal and scope
A private, asynchronous family walkie-talkie built into bunnyOS, for a Wi-Fi-only Pixel Watch 2 at school and two parents on separate iOS and Android phones. The parents install one responsive home-screen PWA, not native apps. A child can send a voice note in two actions, parents receive a notification and can reply. No SIM, nearby paired phone, same LAN, always-on app connection or polling required. Normal offline bunnyOS play remains unaffected.

P0: two-way voice notes, parent-managed enrollment, individual parents or both, durable outbox, inbox/replay, visible sent/listened states, quiet notifications, revocation and deletion. P1 after physical proof: badge on existing face, configurable retention and school hours, parent device health/setup view. Not in v1: live audio, calls, WebRTC, public chat, text chat, speech recognition/transcription, AI analysis, location, emergency guarantees, third-party chat bots or app store release. No automatic playback or microphone access from notifications. No change to device root, system HOME or hardware key mapping.

## 2. Decisions
| Approach | Benefit | Drawback | Decision |
|---|---|---|---|
| Native parent apps + streaming | Real-time and native background hooks | Two builds, more battery/network complexity | Defer |
| Messaging bot | Fast prototype | Third-party child audio, additional identity and routing complexity | Reject |
| Native watch + PWA + small HTTPS API | One web experience, durable audio and best-effort OS push | Installation/permission friction on iOS, platform background limits | Adopt |
| Periodic polling | Simple server | Watch battery, background restrictions, stale inbox | Reject |

Use native FCM directly on Wear OS and standards-based Web Push with VAPID on phones; push is a hint, the authenticated API is the source of truth. No continuous heartbeat, foreground service, socket or periodic WorkManager job for messaging. Upload retries only while pending work exists. PWA reconciles on launch, resume, notification tap, reconnect and explicit retry; background upload is not guaranteed. Prefer a small standalone deployment on existing infrastructure if available; isolate from unrelated services. Default server-side canonical AAC-LC/M4A, after codec spike; no transcription. See spec for security model.

## 3. Experience
### Watch
New BunnyTalk page within the existing pager, proposed directly after clock/alarms (final order can be adjusted without changing key behavior). Round-screen calm cream/pastel style, minimal typography and friendly illustrated Mum/Dad avatars. Home: two large targets and Both, a small unread indicator and inbox entry. Tap recipient then hold a large mic target; release to send; accessible tap-to-start/stop alternative; visible mic state, elapsed time, haptic start/stop, cancel/discard affordance, max 30s. Record only after explicit gesture and granted permission. A cancelled or accidental press must not send. If interrupted, recover a completed valid draft or discard incomplete capture; never send without affirmative release/stop. Show "Sending", "Waiting for Wi-Fi", "Sent", "Listened" distinctly with icon + text; Both reports each parent separately. On incoming message a quiet vibration/notification and unread dot, not unsolicited audio. Tap notification opens the page and highlights message; tap play/reply. Alarm audio takes priority; stop recording/playback on lifecycle exit. Use existing parent settings/setup boundary; child cannot add recipients or configure URLs.

### Parent PWA
Install/setup wizard: invite redemption, add to home screen (especially iOS), sign-in, explicit enable notifications, send test notification, verify microphone and playback. Two-way inbox with private family recipients, chronologically ordered notes, duration, timestamp, sender and playback/receipt state. Single hold/tap recording control, preview/discard option for parents, send/retry. Offline drafts and pending sends survive ordinary reloads where storage persists; show unsent state and retry on reopen. Never claim delivery just because push was accepted. Device settings: notification permission status, re-subscribe, revoke devices, retention and manual deletion. Focus/Do Not Disturb respected; no claim of urgent bypass. Parents can use browser without push but are warned to install the PWA.

## 4. Implementation sequence and gates
| Slice | Tasks | Acceptance / gate |
|---|---|---|
| BT0 platform spike | Same HTTPS endpoint, FCM project, Web Push test page and service worker, codec round trip on physical hardware; test with paired Android off/out of range | Watch on independent Wi-Fi sends audio to iPhone + Android; both can reply; locked-screen alerts, watch asleep and resumed; documented permission and codec matrix. If school blocks FCM, retain pull-on-open and clearly disclose delayed alerts; don't ship as dependable school messaging until actual network test passes. |
| BT1 backend | Versioned API, SQLite migrations, enrollment, scoped credentials, private encrypted audio, normalization, transactional outbox, FCM/Web Push adapters, cleanup, deploy/test scripts | Authorization isolation, idempotent send, receipt semantics, retries and restart tested. No real child data in dev. |
| BT2 watch | Integrate PageRegistry, native recorder/player, local DB/files, one-shot constrained WorkManager, push service, permission and lifecycle handling, notification routes | All states render, send survives kill/reboot, audio never starts on push, no pager/crown/alarm/music regressions. |
| BT3 PWA | Responsive installable shell, auth and invite flow, recording and playback, IndexedDB outbox, Web Push subscriptions, notification click and reconciliation | Both physical phones installed; foreground and locked screen delivery verified, offline reopen/resend and permission revocation handled. |
| BT4 hardening | End-to-end tests, adversarial auth tests, battery comparison, encrypted backup/restore, cleanup, deployment runbook, feature flag/rollback | Tests pass and evidence is saved with no child details/recordings. |
| BT5 family pilot | Parent-supervised actual school Wi-Fi, pendant mic/speaker, quiet mode and retry test; child's usability trial | Three consecutive school-day trials with no lost accepted messages; parents understand offline and push limitations. Keep existing safety arrangements. |

BT0 first; BT1 establishes contract, BT2/BT3 parallel after contract fixtures. Implement small scoped PRs, keep main releasable. No broad refactors. If physical hardware unavailable mark tests blocked, not passed. Do not implement native apps or a streaming fallback unless the PWA approach fails a measured requirement. Christmas delivery can ship offline play without BunnyTalk rather than shipping unreliable communications.

## 5. Definition of done
- Both parents and watch can send/reply on different networks without nearby paired phone. Recipient isolation and revocation verified.
- Test 20 notes each direction across the two parents, including simultaneous sends, Both, repeated taps, killed apps, network switch, reboot, offline queue, server restart and duplicates. Zero lost server-accepted messages within retention and zero duplicate visible messages; note push latency/missing notifications separately. Proposed target on stable Wi-Fi: p95 send-to-visible-alert <= 10s in controlled trials, not a service guarantee.
- Watch idle 8-hour paired A/B test (same brightness/network/background workload); target <= 3 percentage points extra battery drain; report actual observations. No polling/job loops, persistent app socket or background mic.
- Record permission denial, low storage, invalid codec/oversized media, expired credentials, lost device revocation, notification denial, Focus and school restrictions; clear recoverable UX for each.
- Parent onboarding works without developer assistance after initial watch provisioning; no real invite codes, names, school addresses, push tokens, recordings or keys in this public repo. Parent-only setup, no open registration or arbitrary external contacts.
- Document build/lint/tests, physical device matrix and measured results; privacy and security review, deploy rollback, cleanup and backups. Feature disabled by default until pairing and pilot pass.

## 6. Key risks and open decisions
School Wi-Fi might use captive portals, client restrictions, blocked outbound FCM or aggressive idle disconnect. The watch already uses a custom HOME/lockdown experiment, so verify Wi-Fi setup with parent access restored and preserve Play services. Wi-Fi configured does not prove Internet access. Google FCM and Web Push are best effort, not an emergency channel. iOS home-screen installation, notification prompt and microphone permission behavior need real testing; no silent push or guaranteed background browser execution. A forced-stopped Android app may miss push until relaunched. Browser offline storage can be evicted. Server compromise exposes plaintext while processing; v1 is encrypted at rest and in transit, not E2EE (explicit guardian acceptance gate). Hosting/domain, Firebase project, exact notification behavior and actual school network are unverified; use placeholders, never secrets in git. See technical spec for controls and exact interfaces.

## 7. First task
Run BT0 with synthetic audio, three physical devices and separate networks. Commit a redacted evidence report in docs/benchmarks before building polished UI. A failed push test is a platform finding, not permission to add polling.
