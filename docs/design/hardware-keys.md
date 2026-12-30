# Hardware keys: what the buttons send, and how bunnyOS uses them

Tested on the Wear OS emulator (`emulator-5554`, Wear OS 6, API 36) on 2026-12-11. Nothing here was installed on the real watch.

## What reaches whom

| Input | Key | Who handles it | What happens |
|---|---|---|---|
| Side button, short press | `KEYCODE_STEM_PRIMARY` (264) | System window policy (`PhoneWindowManager`), before any app or accessibility filter | Opens the system Recents screen (`sysui …globallauncher.RecentsActivity`) |
| Side button, long press | `KEYCODE_STEM_PRIMARY` (264), held | System window policy: `stemPrimaryLongPress` | Launches the assistant (the emulator has none, so nothing visible) |
| Crown press, short | `KEYCODE_POWER` (26) | System: `powerPress` | Screen off / ambient |
| Crown press, long | `KEYCODE_POWER` (26), held | System | Power menu (needs a real hold, see below) |
| Crown turn | rotary `AXIS_SCROLL` | bunnyOS `MainActivity.dispatchGenericMotionEvent` | One scroll step inside the current page per detent |
| `KEYCODE_STEM_1/2/3` (265–267) | not on the Pixel Watch 2 | Fall through to the focused app | Nothing in bunnyOS |
| `KEYCODE_HOME` (3) | sent by the system | bunnyOS is the home app | Next app while bunnyOS is in front |

The emulator exposes one hardware key device, `gpio-keys`, with only `KEY_POWER`; the stem keys exist only in the key layout (`Generic.kl`: 264–267 = `BUTTON_9…12`). Which toolbar button sends which key can only be read with a real click: run `adb -s emulator-5554 shell getevent -lt` and press **Button 1**, **Button 2** and **Palm** in the emulator's extended controls, or enable the debug key probe below and watch `adb logcat -s bunnyOS.keys`.

## Why a key filter cannot own the short press

`input keyevent` and emulator-console events never reached an accessibility key filter here: the debug `KeyProbeService` (bound, `FLAG_REQUEST_FILTER_KEY_EVENTS`, logs everything, consumes nothing) logged no key at all, even `KEYCODE_A`. Separately, Android runs the window policy (`interceptKeyBeforeQueueing`) **before** the accessibility input filter, and Wear's stem-key behaviours (short press → Recents, long press → assistant / power) live in that policy. So:

- consuming the short press in a filter would not stop Recents from opening;
- consuming the key down would be the only way to change anything, and that is exactly what risks the long press. This is what locked the watch with `StemKeyAccessibilityService`, which consumes every stem event.

**Conclusion: consuming a short press without risking the long press is not possible with a key filter. bunnyOS does not filter keys.**

## The safe prototype: watch Recents, never touch a key

`SideButtonService` (debug builds only, **off by default**) asks for no key events at all. It only listens for window changes. When the system's short-press action opens Recents while bunnyOS was on screen, it sends bunnyOS to the next app (the same as swiping left). Pressed over any other app or screen, the button does what the watch normally does. Every key, and every long press, still goes to the system untouched.

Emulator results with the service enabled:

- **Short press** (`input keyevent 264`): Recents opens, the service sees it and bunnyOS moves to the next app about 20 ms later (`bunnyOS.keys: recents opened by the side button: next app`).
- **Long press** (`input keyevent --longpress 264`): the system logs `stemPrimaryLongPress` and runs its assistant action. The service does nothing.
- **Crown long press:** `input keyevent --longpress 26` is reported by the system as a short power press, with or without the service. A true power-menu hold has to be tested by holding the button in the emulator toolbar (or on the watch). The service cannot affect it, because it receives no keys.
- **Turning it off** works: `Enabled services:{}`.

Turn it on and off (emulator only):

```sh
adb -s emulator-5554 shell settings put secure enabled_accessibility_services com.bunnyos/com.bunnyos.keys.SideButtonService
adb -s emulator-5554 shell settings put secure accessibility_enabled 1
# off again (quote the empty value inside the device shell, or adb drops it):
adb -s emulator-5554 shell "settings put secure enabled_accessibility_services ''"
adb -s emulator-5554 shell settings put secure accessibility_enabled 0
```

The debug key probe uses the same switch with `com.bunnyos/com.bunnyos.keys.KeyProbeService`.

## What ships

- **Crown press, short** (the Pixel Watch 2 sends it as `KEYCODE_STEM_PRIMARY`; "side button" above): slides to the next app, exactly like a swipe to the left, and from the last app to the first.
  - `StemKeyAccessibilityService` (enabled by `tools/lockdown.sh`) sees the system open Recents and brings bunnyOS back over it with the request to turn the page. It does not use HOME for this: once Recents has stopped bunnyOS, HOME starts it again on the first page.
  - Pressed over another screen, it only comes back to bunnyOS. While an alarm or timer rings nothing turns behind it.
  - Without that service enabled, a short press opens the system Recents.
  - Because bunnyOS is the home app, `KEYCODE_HOME` (keyevent 3) while bunnyOS is in front also moves to the next app.
- **Crown:** scrolls inside the page, also while a song plays. It is the volume only during a short sound (a Friend reply, a walkie message) and for a moment after a change; the song's own volume is on the player.
- **Swipes:** horizontal moves between apps (endless), vertical does what the crown does.
- **Which button is which, on the watch (2026-12-25):** a press of the crown reaches bunnyOS as a HOME from the system (`KEYCODE_POWER`, short press = go home); its double press is the system's (`MULTI_PRESS_POWER_LAUNCH_TARGET_ACTIVITY`) and never reaches bunnyOS. The top button is `KEYCODE_STEM_PRIMARY`, which `StemKeyAccessibilityService` receives. (Earlier notes here called the stem key the crown.)
- **Crown press:** the next app.
- **Top button, once, over bunnyOS:** Music, straight to the player (no splash) while a song plays. Over anything else it comes back to bunnyOS.
- **Top button, three times within 0.4 s of each other:** the parent's PIN pad (`parent/`), once a PIN is set. The second press of a quick run does nothing more.
- **Long presses:** always the system's.

Checked on 2026-12-20 with a virtual button (`uinput`, so the system takes it for hardware): real presses do reach `StemKeyAccessibilityService`, and as it consumes them the system's own actions (Recents, switching to the last app) do not run. Only `input keyevent` goes past the filter; the Recents watcher covers that.

The debug `SideButtonService` and `KeyProbeService` stay off; do not enable `SideButtonService` together with `StemKeyAccessibilityService`, or one press turns two pages.
