# BunnyVoice BV0/BV1a debug verification
2026-12-17 · PR #19 / R4. **Implementation started; Android compilation and physical evidence outstanding.**
No real child audio/text in logs, screenshots, regression fixtures or Git. Test adult/synthetic first.

## Build and inspect
Run `./gradlew --no-daemon --max-workers=2 :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease`.
Install debug APK on the actual watch via ADB. Preserve existing lockdown/recovery configuration; do not update OS, root, or re-enable assistant without explicit review. Confirm release manifest excludes both debug activities.

## BV0 recognition
Set airplane mode, turn Wi-Fi/Bluetooth off, confirm no active network. Launch:
```sh
adb shell am start -n com.bunnyos/.voice.VoiceProbeActivity
```
Probe shows availability, installed offline voice count and transient recognized text, never writes recordings or logs. Test permissions, focus loss, cancel, 10s timeout, stop, no service; report only aggregate counts/timing. Use adult scripted 20-command set twice and separate 20 arbitrary questions to assess free dictation; score exact intent separately from transcript usability. Child trials only after verifying privacy/offline and parent approval; no audio corpus required. If unavailable, evaluate bundled constrained grammar for commands AND separately dictation for open questions; no default recognition service fallback. 
## BV1a speech
Choose a Friend and outfit in Friends page, then:
```sh
adb shell am start -n com.bunnyos/.voice.FriendSpeechDemoActivity
```
Wait for four cached front pose frames and offline voice. Tap Speak. Authored phrase only; no microphone. Stop interrupts playback; pause/focus loss cancels. Verify neutral, small/open/rounded mouth and same outfit. Repeat all nine, representative hats/glasses, DND, silent, muted media and alarm interruption; report device build, startup time, mouth sync, rendering and audio performance. Quantized full mesh pre-render is a baseline, not partial raster or production rig; visual anchors uncalibrated. Measure before implementing optimized dynamic mesh path. Debug uses playback head (not yet calibrated against actual acoustic output). If TTS unavailable, document and use bundled reviewed cue in next slice.

## Evidence in this change
- R4 plan/spec amendments, FriendStore wired into picker, experimental 3D mouth variants, PCM envelope and JUnit cases, debug probe and speech activity.
- Pure Kotlin standalone check of copied SpeechEnvelope source passed nine synthetic assertions (silence, voiced sample, stop, range, cap). This is not Android Gradle CI or device verification.
- No Android SDK/ADB device available in authoring environment; no APK/device pass asserted. Shared audio coordinator, release UI/controller, ASR grammar/actions, optimized renderer and open-ended text intelligence still to implement. Do not enable child cloud before exact provider approval or reviewed self-hosted alternative.
