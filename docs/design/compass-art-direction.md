# Compass — art direction

**Screen:** one compass on the Pixel Watch 2 round OLED (450 px, 320 dpi)
**Brief:** a toy-like precision instrument. A Teenage Engineering faceplate that fell into a Mattel toy box.

## Mood

A pocket compass a child would want to hold. It should look moulded, not rendered: a warm cream plastic dial sitting in a dark rubber housing, one chunky orange needle, a few big confident letters. Precise enough to trust, soft enough to love. The screen is quiet until the child turns, then it moves like something with weight.

Reference cues we keep:

- **Teenage Engineering:** flat graphic shapes, tight grid, rounded bars, a single orange, dot-pattern detail, tiny numerals that feel engraved.
- **Mattel:** chunky, rounded, oversized parts, bright plastic, generous radii, a reward when you get it right.
- **Robot-pet references:** white-on-black dot-matrix detail, a tiny lit LED in the housing, soft rounded-rectangle forms.

## Palette

| Role | Colour | Use |
|---|---|---|
| Housing | `#0E0D0C` warm black | OLED surround, rubber bezel |
| Dial | `#F2ECE1` warm cream, lit `#FBF8F2`, shade `#DCD3C4` | moulded convex dial plate |
| Ink | `#1E1B19` warm charcoal | ticks, letters, south needle |
| Orange | `#FF5A1F`, lit `#FF8247`, shade `#D9430E` | north needle, N marker, north glow |
| Accent | `#C5F23C` lime LED | the single housing LED, lit only when facing north |

Three colours plus one LED. No gradients other than the light that falls across moulded plastic.

## Form

- The cream dial is the hero: it fills the screen, inset in a thin dark housing ring with a fixed dot ring and one fixed pointer at 12 o'clock.
- The dial card rotates so its letters always point at the real directions. The letters stay upright so they read at a glance.
- Chunky rounded-bar ticks every 30 degrees, a tiny pixel-dot ring every 5 degrees. No hairlines.
- N E S W drawn as custom monoline glyphs with round ends, the same stroke family as the ticks. N is orange; E S W are charcoal.
- One fat lozenge needle: orange north, charcoal south, each split into a lit facet and a shade facet so it reads as a ridge. It casts a soft shadow onto the dial. A cream rivet caps the pivot.
- Depth comes from three moves only: a light top-left highlight on the dial, a soft inner shadow at its rim, a drop shadow under the needle.

## Motion

- The needle and the dial are two springs chasing the same heading. The needle is light: quick, with a small overshoot. The dial is heavy: slower, barely overshoots. While turning they disagree for a moment, then settle together. That lag is what makes it feel liquid-damped and real.
- Heading input is low-pass filtered on the unit circle before the springs, so sensor noise never reaches the screen as jitter.
- Nothing moves when nothing changes. No idle animation.
- Calibration hint: when sensor accuracy is low, the dial dims and a figure-eight with a travelling orange dot shows the wrist motion. No words. It fades away as soon as accuracy recovers.

## What makes it sweet

Facing north is a small win. When the heading enters the north window, the N lights orange-hot, a soft orange ring pulses out from it once, the lime LED in the housing switches on, and the watch gives one tiny haptic tick. Turn away and it quietly switches off. It rewards play without asking for attention.

## Rules

- No labels, no helper text, no degree readout clutter. The compass explains itself.
- No declination setting. The needle shows the sensor's north.
- Sensors run only while the screen is visible.
- Every size is a fraction of the screen, so it scales from the emulator's 454 px to the watch's 450 px.
