# Robot face, clock, compass stack and watch face — art direction

**Date:** 2026-12-10 · **Surface:** Pixel Watch 2, 450 × 450 round OLED · **Family:** the approved compass screen (moulded dial, fat inflated forms; colours in `compass-art-direction.md`)

## Mood

A tiny creature living inside a toy instrument. It is awake, curious and a little cheeky: it notices you, it notices the time, it gets bored, it makes itself a coffee, it falls asleep when the house does. Every screen should feel like the same moulded plastic object as the compass: one precise dial, warm light, nothing decorative that does not move or mean something.

## The face

- The face page is pure black: no dial, bezel, ticks or marker. The eyes are the whole screen, big and centred, and black costs nothing on OLED.
- Eyes are fat, inflated warm-cream forms with a bevel and a soft top-left highlight. A tiny mouth and orange cheeks are the only other features.
- Eyes are always round: circles, ovals and pills. A heavy lid never cuts a flat edge; it shortens the eye into a pill that keeps its bottom and tilts with the lid.
- No props or symbols: no Zzz, !, ?, floating hearts, sparkles, tears, steam or swirls. The eyes (shape, size, lids, tilt, squash and stretch, blink, gaze) carry every feeling. Love turns the eyes themselves into orange hearts; dizzy turns them into spirals.
- 17 expressions: neutral, happy, laugh, love, wink, surprised, listening, thinking, curious, bored, sleepy, coffee, sad, angry, dizzy, shy, excited.
- The pupils feel gravity. Tilt the watch and they slide that way, lag a little, overshoot and settle, as if they had weight. A knock makes a quick startled blink; a shake (three knocks within 1.2 s) makes the creature surprised. A finger still wins over gravity, and crown and taps still change the expression.
- Only the screen-plane part of gravity counts, so it works however the watch is held. Flat on a table there is no pull. On the wrist, tipping it left, right, towards or away from you pulls the eyes that way. As a pendant, screen facing out, gravity points to 6 o'clock and swinging moves the eyes side to side. A pose held for a few seconds becomes the rest, and the steady pull fades to a 40% lean, so a pendant or the reading angle does not leave the creature staring at the floor. Small wobbles stay inside a dead zone of about 4°.
- The accelerometer runs at game rate only while the face page is on screen and the app is in front, and so does it, with the gyroscope, while the Water clock is. Ambient mode never runs them; the system watch face runs the accelerometer only while awake, for the Water face.
- Four bolder directions are on the board for the captain to choose from: glossy toy eyes, soft glow, line eyes with cheeks, big pupils.

## Palette

| Role | Colour | Use |
|---|---|---|
| Dial | cream `#F2ECE1`, lit `#FBF8F2`, shade `#DCD3C4` | the full-bleed plate under the clock and weather; the compass plate is the system colour |
| Face | pure black `#000000` with warm-cream eyes `#EEE6D8` | the face page |
| Ink | charcoal `#1E1B19` | numerals, hands, icons |
| Accent | orange `#FF5A1F` | cheeks, hearts, second hand, colon, primary buttons, rings, the walk line |
| Night | dial dimmed with a violet wash; face eyes a little softer | after 21:30 and before 06:30 |
| Ambient | grey outline `#8E877E` on black | always-on mode only |

Orange is a reward, not a theme: it appears where something is alive (a cheek, a heartbeat, a running timer).

## Clock

The clock plate is cream and runs full-bleed to the edge of the round screen: no dark bezel band, ticks, minute dots or marker. Rings sit on the cream just inside the edge as solid rounded-cap arcs. The page is a vertical stack, moved by the crown or a vertical swipe:

1. **Analog**: numerals 12/3/6/9, bar markers, faceted lozenge hands, an orange second hand that ticks on a spring, a cream rivet.
2. **Stopwatch**: big m:ss with a small orange tenths digit on the baseline, the last lap above, a seconds ring on the edge, and big touch buttons (lap/reset and start/stop).
3. **Timer**: preset chips 1, 3, 5, 10 minutes; tap the numerals to set minutes with the crown; an orange ring on the edge drains as time runs out. On finish the whole dial jiggles, the ring pulses, the numerals bounce, and the watch buzzes and chimes on an exact alarm, even dimmed or behind another page.

**Speaking clock.** Tap the clock and it announces, in a measured British voice, "When you hear the signal, it will be twelve twenty-five, and thirty-five seconds", then beeps on that second. It speaks 12-hour time ("three o'clock", "nine oh five", "precisely" on the minute). The announced second is the first whole five seconds the voice can reach. While it counts down, a small orange bead sits low on the dial and nudges each second; on the signal it bursts into a fading ring. Tap again to cancel. With a silent ringer, do not disturb or muted media it stays quiet and shows the announced time in orange instead. Face-page taps still change expressions, so the speaking clock lives on the clock page.

Audio: the voice is synthesized offline to a file first, at the engine's own rate (24 kHz), then played with the beep on one deep-buffered stream. Voice and beep fade in and out, and gain never goes above 1. The beep is written to start on the exact frame the output clock says is heard on the second (measured drift under 0.1 ms on the emulator). Letting the engine speak live underran on a busy device, which is what made the first version click.

Ticking readouts use tabular figures: every digit sits in the same slot, so nothing shifts when a 1 comes or goes. This is what made the stopwatch jerk. Everything playful is a spring kicked by an event and left to settle:

- buttons squash and spring back;
- numerals pop when they change or are set;
- starting crouches first, then goes;
- chips wobble when tapped;
- the ring eases as it fills and drains.

Nothing flashes.

## Compass stack

The compass keeps its approved look (spring needle, N lights up, lime LED at the top edge, calibration figure-eight; colours in `compass-art-direction.md`) but the dark tick bezel is gone: the plate runs to the screen edge like every other page, and the card inside is scaled up 1.15×. Below it, reached by crown or swipe:

1. **Where am I**: latitude and longitude in the fat numerals with orange N/S/E/W, and a small orange ring that tightens as the fix improves. While searching, soft pills hold the place and an orange arc chases round the edge.
2. **Drawing**: the walk is drawn live as a thick, slightly inflated orange line, auto-scaled to fit, with a moulded bead for "you are here" and the distance in metres, then kilometres. There are two buttons: reset (start again) and save (keep it; the drawing jiggles happily). Up to 10 drawings are kept privately on the watch.

For these pages, location comes from the watch only, is read only while one of them is on screen and the app is in front, and is neither sent nor shared; the drawings stay on the watch. Sending location to the family is separate and up to a parent: a Locate, or location tracking, which is off until a parent switches it on and shows only Android's ongoing notification while it runs ([location tracking](../plans/location-tracking.md)). The drawing filters GPS noise: fixes worse than 25 m are dropped, a small Kalman filter smooths each axis, and a point is only added after moving 3 m.

## Weather

The clay weather screen from its own branch, with the same full-bleed cream plate; the temperature gauge sits just inside the edge.

## Navigation

- **Pager:** endless. Past the last app comes the first, in both directions, with the same slide, for any number of registered apps. The indicator dots wrap too.
- **Side button:** see `docs/design/hardware-keys.md`. On the watch it reaches bunnyOS as HOME, which means next app. A key filter cannot safely own the short press, so bunnyOS never filters keys, and long presses always belong to the system.
- **Crown:** scrolls within the page (face: next expression; clock: analog → stopwatch → timer; compass: compass → coordinates → drawing; weather: days).
- **Swipes:** secondary. Horizontal moves between pages; vertical does what the crown does.

## Watch face

The system watch face is a Watch Face Format package (`watchface/`), because Wear OS 6 no longer runs code-based faces. Its layers are rendered by the app's own `FaceRenderer` and `ClockDial` (`tools/export-watchface-assets.sh`), so it matches the app exactly. Modes (face settings: Mode, Friend, Colour):

- **Friend** (default): the chosen Friend on the app's cream backdrop with puffy time, date and steps. It blinks every 5 s and bobs on a 4 s breath; tapping opens bunnyOS; ambient is the Friend asleep in dim grey with outline time. Ten Friends in six baked colours (Orange, Sorbet, Rose, Sky, Lilac, Honey) are pre-rendered WebP by the same export. A Watch Face Format face cannot read app state, so changing the system colour or Friend in the app does not change the face: pick them in the face's own settings.
- **Eyes**: the creature's moulded eyes from the face page, with the time under them in cream puffy numerals and an orange colon, on true black. In ambient the eyes close into two thin grey lids and the time becomes thin grey outline digits: about 1% of pixels lit.
- **Hands**: the moulded dial with springy hands and a night tint; ambient is an outline dial with about 2% lit.
- **Numbers**: the plain dial with h:mm:ss on one line in puffy numerals, and a seconds ring that fills clockwise just inside the edge, all in the system colour.
- **Water**: h:mm in the fat digits of the picture faces, in a glass half full of the system colour. In the app, which is what the watch shows, the water is a live simulation (`WaterSim`, drawn by `LiveWater`): 48 columns of water that flow into each other, 240 steps a second, driven by the accelerometer and the gyroscope. Leaning the watch heaps the water on the low side, rolling the wrist runs the level up or down, a flick sends a wave that turns round at the glass and comes back smaller, and a shake throws drops that fall back and leave rings. It runs only while the clock is on show; always-on is the outline digits over one still, level line. The digits are solid white things standing in the glass, and the water is never drawn over them: it is drawn first and the digits last, whole and opaque, with a dark rim that keeps them readable on pale water and a line of light along the surface. The simulation has their very shapes as walls, cut into cells once a minute: a column whose waterline is inside a digit is shut, no water goes in or out of it, and the water on its two sides gets past only slowly, as round a post. So a wave that meets a digit is thrown back, heaps up against it and drains round, splashes off its side, and drops bounce off it; water that rises over a digit's top runs in over it. The system face keeps a simpler Water made of formulas, for when the app is not in front. A face's formulas take the thousandths of a second from `[MILLISECOND]`: `[SECOND_MILLISECOND]` is the second with its fraction, and read as thousandths it stops every movement on the watch.
- **Egg, Bunny, Caterpillar, Fish**: flat pictures from the captain's sheet of four, drawn as shapes in `tools/face_pictures.py`, with the time in fat round digits (Caterpillar has hands). The backdrop is the system colour (a pale tint of it behind the caterpillar, so its greens show); the digits are ink, a deep shade of the colour, or white on a dark one; the fish turns yellow where orange would be lost. The yolk breathes and hums, the bunny blinks and twitches an ear, the caterpillar creeps, the fish blows bubbles. Ambient is the same pictures as thin grey outlines, still.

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

Generic emoji, a clone of an existing robot toy, a stock watch face, square eyes, props or symbols around the face, wide-tracked labels, coloured side stripes, a cluttered dial, or motion that never rests.
