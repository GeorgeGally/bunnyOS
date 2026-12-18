# bunnyOS 🐰

A one-of-one little digital universe for one child, built on a **Google Pixel Watch 2 / Wear OS** and eventually housed in a custom 3D-printed pendant, bag charm or pocket enclosure.

Not a conventional watch launcher: an original character, living graphical world, small games, music, and optional local voice intelligence.

## Roadmap

| Track | Scope | First proof |
|---|---|---|
| **A. Device + OS experience** | ADB, Wear OS lifecycle, safe system boundaries, physical hardware testing | Custom app installs and survives wake/sleep |
| **B. Visual interface** | Design system, scenes, Compose Canvas / optional OpenGL ES, touch/crown/motion | Delightful interactive character on watch |
| **C. Voice + LLM** | Offline commands, ASR/TTS, LiteRT-LM feasibility and child safety | Voice changes a scene without Wi-Fi |
| **D. Play + utility** | Character, two games, art, local music, YouTube Music integration, optional tracking and enclosure | Child-playtested playable gift |

**Full plan:** [docs/plans/2026-12-10-bunnyos-product-and-implementation.md](docs/plans/2026-12-10-bunnyos-product-and-implementation.md)

## Principles

- **Wear OS underneath; bunnyOS everywhere the child interacts.** AsteroidOS is not part of the plan.
- **Offline-first fun**, parent-controlled connectivity and no public messaging/browser/social app surface.
- **No flash or root in early stages.** Use non-destructive ADB tests first; no system-package removals without dependency assessment and rollback.
- **YouTube Music is an integration, not an unrestricted streaming API.** Native local playback is the fallback for a unified music UI. Adding songs and pairing: [docs/music.md](docs/music.md).
- **The local LLM is experimental.** Google demonstrates LiteRT-LM on Pixel Watch hardware, but our exact Pixel Watch 2 inference model and performance must be measured.
- **Tracking is optional**, not a replacement for a tested child safety tracker.
- **Physical-device evidence matters**: emulator passing does not prove microphone, media, ambient, crown, charging, battery, or location behavior.

## First build

1. Record watch model/build, available memory, pairing situation and recovery path.
2. Connect the Pixel Watch 2 to a Mac over a data-capable USB charging cable; verify ADB without changing the bootloader.
3. Create a minimal Kotlin Wear OS app with an original full-screen character scene, tap input, crown support and a diagnostics overlay.
4. Demonstrate wake/sleep/relaunch reliably on the physical watch before adding AI.

M1 now has a pinned Kotlin/Compose Wear OS app, a debug APK build, and an ADB HOME/lockdown experiment. The OS-lockdown experiment is incomplete: Wear OS protects its Recents/app-list activity from user-level ADB disabling, so the side button can still open Google's list. See [device inventory](docs/device-inventory.md) and [recovery limits](docs/device-recovery.md) before treating this as a child-ready device.

## Build

```sh
./gradlew --no-daemon --max-workers=2 :app:assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`. The release variant omits the diagnostics overlay.

### Server address

The Friend's voice server is not in the repository. Set it in `local.properties` (ignored by git):

```properties
bunnyos.server.url=https://bunnyvoice.example.invalid
```

It must be a plain https origin. `-Pbunnyos.server.url=...` or the environment variable `BUNNYOS_SERVER_URL` work too, in that order after `local.properties`. Without it the app builds and runs, and the Friend says a grown-up has to finish setting up, unless BunnyTalk gives the watch an address.

## References

- [Wear OS UI](https://developer.android.com/training/wearables/user-interfaces)
- [Wear OS ambient](https://developer.android.com/training/wearables/always-on)
- [Pixel Watch factory images](https://developers.google.com/android/images-watch)
- [LiteRT-LM](https://github.com/google-ai-edge/LiteRT-LM)
