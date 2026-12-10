# Robot face and watch face — art direction

**Date:** 2026-12-10 · **Surface:** Pixel Watch 2, 450 × 450 round OLED · **References:** two flat, soft rounded-rectangle eyes low on a big dark face; the expression range of dot-matrix robot-pet faces

## Mood

A tiny creature living behind glass. It is awake, curious and a little bit cheeky; it notices you, it notices the time, it gets bored, it makes itself a coffee, it falls asleep when the house does. The object should feel like a Teenage Engineering instrument that Mattel was allowed to play with: one precise display, one warm light, nothing decorative that does not move or mean something.

## Flat light

- Two flat, softly rounded rectangles of warm light, sitting low and close together on a black face, the way a character looks out of a helmet visor. Edges are crisp and anti-aliased, corners generous; no gradients, no glow, no texture.
- Everything else the creature draws — brows, mouth, hearts, a coffee cup, the numerals — is the same flat light, built from the same few vector primitives (signed distance fields), so it all reads as one material.
- Expressions change the shape of the light, not its style: lids cut the rectangles, a smile curves their lower edge, a laugh closes them into arches, love turns them into hearts.
- The dot-matrix reference supplies the expression range (cross, sad, bored dashes, coffee, happy), not the rendering. The captain chose the flat style; there is no dot-matrix mode.

## Palette

| Role | Colour | Use |
|---|---|---|
| Ink | `#000000` | the face; true black for OLED |
| Light | `#FFF6EA` | the eyes and everything the creature draws; a warm white, never blue |
| Night | `#AEB8FF` | Zzz and the ambient numerals only |
| Blush | `#FF8DB5` | cheeks and hearts, nothing else |

Colour is a reward, not a theme: it appears only when the creature feels something.

## Type

Numerals are built from the same rounded strokes as the brows and mouth: round terminals, an even stroke, 12-hour time with no leading zero, so a child reads "9:41" at a glance. No labels, no seconds hand, no date chrome.

## Motion principles

1. **Springs, not tweens.** Every facial parameter rides its own spring; expressions arrive with a slight overshoot and settle. Gaze uses a stiffer spring than lids so eyes dart and lids follow.
2. **Anticipate.** Before a new expression the face dips a few percent (squash), then releases into the new pose (stretch, then settle).
3. **Blink like a living thing.** Fast close (60 ms), slower open (120 ms), random 2–6 s intervals, an occasional double blink, a blink on expression change and on every new minute.
4. **Eyes lead.** Saccades jump to a new point every 0.8–3 s with micro-saccades between; the eyes look before the face reacts.
5. **Never still, never busy.** Idle motion is breathing scale and gaze. Big motion only means something happened.
6. **Ambient is asleep.** Once a minute, few lit pixels, dim numerals, eyes reduced to two resting lids, the whole composition drifting a few pixels to protect the panel.

## What makes it sweet

- It reacts to *you*: eyes follow a finger, a tap makes it giggle, a poke in the eye makes it squeeze shut, too many pokes make it dizzy, a double tap makes it fall in love, the crown flicks through its moods.
- It has a life when you are not looking: it gets bored, takes coffee breaks, chases a firefly across the screen, glances at the time when the minute turns.
- It keeps the household's hours: bright-eyed in the morning, sleepy after bedtime, snoring softly in Zzz.
- Small imperfections: one brow lifts a moment before the other, a wink lingers, a yawn ends in a happy squint.

## What it must never be

Generic emoji, a clone of an existing robot toy, a stock watch face, wide-tracked labels, coloured side stripes, a cluttered dial, or motion that never rests.
