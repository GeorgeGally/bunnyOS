# Weather — art direction

**Screen:** Pixel Watch 2, 450 px round OLED · **Module:** `com.bunnyos.weather` · **Date:** 2026-12-10

## The idea

The weather is a little clay friend sitting on the same cream dial as the bunnyOS compass. One glance: one word, one character, one number, and a bezel that glows from cold to warm. Swipe up (or turn the crown) and the next days slide through the dial window one at a time.

Captain's words: "it should just be today, and cute, then swipe up for tomorrow, next day etc." and "weather should be same style as compass. not pixel." His reference is a sheet of soft plasticine weather icons.

## Mood

A pocket toy weather station: the compass's Teenage Engineering faceplate, with Mattel-soft clay weather pressed onto it. Matte, puffy, hand-squished, calm. Nothing glossy, nothing pixel.

## Family rules, shared with the compass

- Warm black rubber housing with moulded grip ribs; a convex cream plate lit from the top left, a rim shadow and a thin gleam on its upper edge.
- Charcoal ink and one orange. Numerals come from the compass letter strokes. The degree ring is the orange accent.
- LEDs and gauge marks live in the housing, never on the plate.
- No labels above headings, no wide letter-spacing, no coloured stripes, no credits on the face.

## Clay

Every weather piece is a soft clay object drawn in code:

- A broad light from the top left, shade pooling inside the lower-right rim, a faint sheen where the light rolls over the top edge, and a fine matte grain like fingertip-pressed plasticine.
- Each piece floats a little above what is behind it and drops a soft warm shadow onto it, so a cloud in front of the sun reads as in front.
- Shapes are chubby: puffy three-lobe clouds with a flat base, a round sun with ten soft triangular rays, a fat crescent moon, plump teardrops, snowballs, a chunky rounded bolt, rounded fog bars, little stars.
- The hero piece wears the companion's face: two glossy bead eyes, pink blush, a tiny smile. Rain is happy, snow giggles, the moon sleeps, the storm only blinks at the flash.

## Palette

| Role | Colour |
|---|---|
| Housing / plate / ink / orange | as compass: `#0E0D0C`, `#F2ECE1`, `#1E1B19`, `#FF5A1F` |
| Sun | `#FFE08A` → `#FFC53D` → `#EE9A1E` |
| Moon / stars | `#FFE6A0` → `#FFCB55` |
| Cloud | `#FFFFFF` → `#F1EFF2` → `#C4C1CC` |
| Rain cloud | `#F2F5FA` → `#D9DEE8` → `#A4ADC0` |
| Storm cloud | `#B9BCD6` → `#8E93B5` → `#636887` |
| Drops | `#B7DBFA` → `#78B6EE` → `#4A86C7` |
| Bolt | `#FFE89A` → `#FFCD3C` |
| Blush | `#FF8FA3` |
| Gauge and chips | cool `#4F9BE8` → pink `#F58BC4` → warm `#FF6A26` |

## Screens

Captain's words after the first clay round: "simplify weather even more", "the weather icon should be in the middle of the screen", "what about bars around the edges".

- **Every page:** one word on top, one big clay character dead centre, one fat inflated temperature below it. Nothing else on the plate.
- **Today:** the word is the weather ("Sunny", "Rainy", "Peekaboo"); the number is the temperature now. When the data is old, the word slot shows when it was fetched ("At 14:10").
- **Day cards (swipe up or turn the crown):** the word is the day ("Tomorrow", "Saturday"); the number is the day's high.
- **The bezel is a gauge.** Captain: "if it was solid ring/line and started from the bottom, then maybe more interesting". A sunken track runs round the bezel from six o'clock, clockwise, on a scale shared by the whole week. A soft inflated line fills it from the start up to the current temperature (on later days, up to the day's high), turning from blue through pink to orange as it goes; a faint tail continues to today's high. A round white clay marker sits at now. Two small inflated chips at the bottom hold the low (blue, down arrow) and the high (orange, up arrow).
- **Page LEDs** sit in the gap at six o'clock where the gauge starts; the current day is lit.
- **Offline, nothing cached:** a grey sleeping cloud with floating z's, "Napping", "Needs Wi-Fi". **First load:** a plain cloud, "Looking".

## Numerals

The temperature uses the compass letter strokes (monoline, round ends), thickened and shaded as charcoal clay so it reads as a fat, inflated toy number. The degree sign is a small orange clay ring.

## Motion

1. **Gentle idle only.** Each character has one gentle loop: the sun's rays wobble and breathe, clouds drift, drops and snowballs fall and fade, stars twinkle, the moon rocks, the sun peeks from behind its cloud, the storm cloud shivers when the bolt flashes.
2. **Blinks.** Bead eyes blink every few seconds, with an occasional double blink.
3. **Physical paging.** The pager follows the finger and the crown inside the dial window; the gauge and chips switch to the day you land on.
4. **Cheap.** Each shaded clay piece is rendered once into a bitmap and reused, so a frame is only bitmap draws plus the face.

## Data and privacy

Open-Meteo over Wi-Fi, no key. The location is a parent-set constant in `WeatherConfig` (default Singapore). The watch GPS is never read and nothing about the child is sent. The last good response is cached with its fetch time; offline shows the cache with its time, or the sleeping cloud if there is none.
