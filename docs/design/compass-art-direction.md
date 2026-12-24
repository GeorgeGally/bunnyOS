# Compass — art direction

**Screen:** one compass on the Pixel Watch 2 round OLED (450 px, 320 dpi)
**Brief:** a toy-like precision instrument. A Teenage Engineering faceplate that fell into a Mattel toy box.

## Mood

A pocket compass a child would want to hold. It should look moulded, not rendered: a solid dial in the watch's system colour, one chunky candy-coloured needle, a few big confident letters. Precise enough to trust, soft enough to love. The screen is quiet until the child turns, then it moves like something with weight.

Reference cues we keep:

- **Teenage Engineering:** flat graphic shapes, tight grid, rounded bars, a single orange, dot-pattern detail, tiny numerals that feel engraved.
- **Mattel:** chunky, rounded, oversized parts, bright plastic, generous radii, a reward when you get it right.
- **Robot-pet references:** white-on-black dot-matrix detail, a tiny lit LED in the housing, soft rounded-rectangle forms.

## Palette

| Role | Colour | Use |
|---|---|---|
| Plate | the system colour, solid | the whole dial, full-bleed; no gradient |
| Ink | white on a dark plate (contrast with white 2.5 or more), warm charcoal `#1E1B19` on a light one | ticks, letters, dots, rivet ring |
| North | a candy colour picked per system colour (hand-chosen for the presets, the highest-contrast candy for any other) | north half of the needle, N marker, north glow, calibration dot |
| South | ink, or charcoal beside a pale north | south half of the needle |
| Accent | `#C5F23C` lime LED | the single housing LED, lit only when facing north |

It is a kids' watch, so the colours are fun: the candy set is blues, purples, pinks, lime, lemon and aqua, never a brown, olive or grey. Plate, ink and north are generated in `CompassPalette.kt`, which owns the exact values. No gradients on the plate.

## Form

- The solid dial is the hero: it fills the screen, with a thin dark housing ring with a fixed dot ring and one fixed pointer at 12 o'clock.
- The dial card rotates so its letters always point at the real directions. The letters stay upright so they read at a glance.
- Chunky rounded-bar ticks every 30 degrees, a tiny pixel-dot ring every 5 degrees. No hairlines.
- N E S W drawn as custom monoline glyphs with round ends, the same stroke family as the ticks. N turns the north colour when lit; E S W stay ink.
- One fat lozenge needle: candy north, ink south, each split into a lit facet and a shade facet so it reads as a ridge. It casts a soft shadow onto the dial. A rivet in the plate colour caps the pivot.
- The plate is flat. Depth comes from the needle's lit and shade facets and its drop shadow.

## Motion

- The needle and the dial are two springs chasing the same heading. The needle is light: quick, with a small overshoot. The dial is heavy: slower, barely overshoots. While turning they disagree for a moment, then settle together. That lag is what makes it feel liquid-damped and real.
- Heading input is low-pass filtered on the unit circle before the springs, so sensor noise never reaches the screen as jitter.
- Nothing moves when nothing changes. No idle animation.
- Calibration hint: when sensor accuracy is low, the dial dims and a figure-eight with a travelling north-colour dot shows the wrist motion. No words. It fades away as soon as accuracy recovers.

## What makes it sweet

Facing north is a small win. When the heading enters the north window, the N lights in the north colour, a soft ring in that colour pulses out from it once, the lime LED in the housing switches on, and the watch gives one tiny haptic tick. Turn away and it quietly switches off. It rewards play without asking for attention.

## Rules

- No labels, no helper text, no degree readout clutter. The compass explains itself.
- No declination setting. The needle shows the sensor's north.
- Sensors run only while the screen is visible.
- Every size is a fraction of the screen, so it scales from the emulator's 454 px to the watch's 450 px.
