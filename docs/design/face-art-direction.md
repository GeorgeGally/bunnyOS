# Robot face, clock and watch face — art direction

**Date:** 2026-12-10 · **Surface:** Pixel Watch 2, 450 × 450 round OLED · **Family:** the approved compass screen (cream dial, dark ribbed bezel, tick rim, orange accent, fat moulded forms)

## Mood

A tiny creature living inside a toy instrument. It is awake, curious and a little cheeky: it notices you, it notices the time, it gets bored, it makes itself a coffee, it falls asleep when the house does. Every screen should feel like the same moulded plastic object as the compass: one precise dial, warm light, nothing decorative that does not move or mean something.

## Moulded eyes on the dial

- The face sits on the same plate as the compass and clock: cream dial, dark ribbed bezel, dot ring, orange LED at twelve.
- Eyes are fat, inflated charcoal forms with a bevel, a soft top-left highlight, a dark inner edge and a small cast shadow, as if pressed out of the dial. Everything the creature draws (brows, mouth, props) uses the same moulding.
- Eyes are always round: circles, ovals and pills. A heavy lid never cuts a flat edge; it shortens the eye into a pill that keeps its bottom and tilts with the lid. Happy squints are moons cut by a large circle.
- Expressions change the shape, never the style: lids shorten and tilt the pills, a laugh closes them into arches, love turns them into orange hearts, dizzy turns them into spirals.
- 17 expressions: neutral, happy, laugh, love, wink, surprised, listening, thinking, curious, bored, sleepy, coffee, sad, angry, dizzy, shy, excited.

## Palette

| Role | Colour | Use |
|---|---|---|
| Dial | cream `#F2ECE1`, lit `#FBF8F2`, shade `#DCD3C4` | the plate under every screen |
| Ink | charcoal `#1E1B19` | eyes, brows, mouth, numerals, hands |
| Accent | orange `#FF5A1F` | cheeks, hearts, second hand, colon, primary buttons, timer ring |
| Bezel | near-black `#1F1C1A` with `#2A2724` ribs | the ribbed rim |
| Night | dial dimmed with a violet wash | after 21:30 and before 06:30 |
| Ambient | grey outline `#8E877E` on black | always-on mode only |

Orange is a reward, not a theme: it appears where something is alive (a cheek, a heartbeat, a running timer).

## Clock

The clock page is a vertical stack, moved by the crown or a vertical swipe:

1. **Analog** — the main clock. Compass numerals 12/3/6/9, bar markers, faceted lozenge hands, orange second hand that ticks on a spring, cream rivet.
2. **Digital** — fat inflated numerals in the compass letter style, orange colon that breathes with the seconds.
3. **Stopwatch** — big m:ss with a small orange tenths digit on the baseline, last lap above, large touch buttons: lap/reset (cream) and start/stop (orange).
4. **Timer** — preset chips 1, 3, 5, 10 minutes; tap the numerals to set custom minutes with the crown; a soft orange ring drains as time runs out. On finish the numerals bounce, the ring pulses and the watch buzzes and chimes on an exact alarm, even with the screen dimmed or another page in front.

Numerals keep a clear gap between digits (wider than their stroke) so "12" and "10" never touch. No seconds readout, labels or date chrome.

## Navigation

- **Side button**, short press: next page, wrapping (face → clock → weather → compass → face). The page indicator pulses. Long press is never touched; it always reaches the system power menu.
- **Crown**: scrolls within the page (face: next expression; clock: analog → digital → stopwatch → timer; weather later: days).
- **Swipes** are secondary: horizontal moves between pages, vertical does what the crown does.

## Watch face

The system watch face is a Watch Face Format package (`watchface/`), because Wear OS 6 no longer runs code-based faces. Its layers are rendered by the app's own `ClockDial` (`tools/export-watchface-assets.sh`), so it matches the in-app clock exactly: analog or digital (user setting), night tint, and an ambient outline dial with about 2% lit pixels.

## Motion principles

1. **Springs, not tweens.** Every parameter rides its own spring; expressions arrive with a slight overshoot and settle. Gaze is stiffer than lids, so eyes dart and lids follow.
2. **Anticipate.** Before a new expression the face dips a few percent (squash), then releases (stretch, settle).
3. **Blink like a living thing.** Fast close, slower open, random 2–6 s intervals, an occasional double blink, a blink on expression change.
4. **Eyes lead.** Saccades every 0.8–3 s with micro-saccades between; the eyes look before the face reacts.
5. **Never still, never busy.** Idle motion is breathing and gaze. Big motion only means something happened.
6. **Ambient is asleep.** Once a minute, outline hands, few lit pixels, drifting a few pixels to protect the panel.

## What makes it sweet

- It reacts to you: eyes follow a finger, a tap makes it giggle, a poke in the eye makes it squeeze shut, a double tap makes it fall in love, spinning the crown fast makes it dizzy.
- It has a life when you are not looking: it gets bored, takes coffee breaks, chases a firefly, yawns.
- It keeps the household's hours: bright in the morning, sleepy after bedtime.

## What it must never be

Generic emoji, a clone of an existing robot toy, a stock watch face, square eyes, wide-tracked labels, coloured side stripes, a cluttered dial, or motion that never rests.
