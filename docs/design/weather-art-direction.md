# Weather — art direction

**Screen:** Pixel Watch 2, 450 px round OLED · **Module:** `com.bunnyos.weather` · **Date:** 2026-12-10

## The idea

The weather is a little clay friend sitting on the same cream dial as the bunnyOS compass. One glance: one word, one character, one number, and a ring round the edge coloured by temperature. Swipe up (or turn the crown) and the next days slide through the dial window one at a time.

Captain's words: "it should just be today, and cute, then swipe up for tomorrow, next day etc." and "weather should be same style as compass. not pixel." His reference is a sheet of soft plasticine weather icons.

## Mood

A pocket toy weather station: the compass's Teenage Engineering faceplate, with Mattel-soft clay weather pressed onto it. Matte, puffy, hand-squished, calm. Nothing glossy, nothing pixel.

## Family rules, shared with the compass

- A convex cream dial running to the screen edge, lit from the top left, with a soft rim shadow. No dark bezel.
- Charcoal ink and one orange. Numerals come from the compass letter strokes. The degree ring is the orange accent.
- The gauge ring frames the dial at the very edge; content stays clear of it.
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
| Dial / ink / orange | as compass: `#F2ECE1`, `#1E1B19`, `#FF5A1F` |
| Sun | `#FFE08A` → `#FFC53D` → `#EE9A1E` |
| Moon / stars | `#FFE6A0` → `#FFCB55` |
| Cloud | `#FFFFFF` → `#F1EFF2` → `#C4C1CC` |
| Rain cloud | `#F2F5FA` → `#D9DEE8` → `#A4ADC0` |
| Storm cloud | `#B9BCD6` → `#8E93B5` → `#636887` |
| Drops | `#B7DBFA` → `#78B6EE` → `#4A86C7` |
| Bolt | `#FFE89A` → `#FFCD3C` |
| Blush | `#FF8FA3` |
| Temperature scale | −5 `#2F5FE0`, 7 `#22BFE3`, 15 `#55C95B`, 22 `#FFD23F`, 29 `#FF8A1E`, 38 `#E8322A` |

## Screens

Captain's words after the first clay round: "simplify weather even more", "the weather icon should be in the middle of the screen", "what about bars around the edges".

- **Every page:** one word on top, one big clay character in the middle, one fat inflated temperature below it, flanked by the low chip (down arrow) and the high chip (up arrow). If a long reading such as −12 would bring the chips within 10 px of the ring, the number shrinks.
- **Today:** the word is the weather ("Sunny", "Rainy", "Peekaboo"); the number is the temperature now. When the data is old, the word slot shows when it was fetched ("At 14:10").
- **Day cards (swipe up or turn the crown):** the word is the day ("Tomorrow", "Saturday"); the number is the day's high.
- **The ring.** Captain: "if it was solid ring/line and started from the bottom", "it's normal temp gradient from blue to red", "the weather ring can go further out". A thick solid line with round caps sits about 5 px inside the screen edge, starting at six o'clock and sweeping clockwise on a scale that spans the whole week. It fills up to now (or the day's high), and every point is coloured by the temperature it stands for. The rest of the ring is a faint neutral track; a round white marker shows now in its own colour.
- **Temperature colours are absolute:** blue at −5 °C and below, cyan around 7, green around 15, yellow around 22, orange around 29, red from 38. The ring, the marker and each chip use them, so a 25 °C low is warm, never blue.
- **Page dots** sit in the gap at six o'clock where the ring starts.
- **Finding where it is.** While the watch looks for a fix (up to 20 seconds) the page says "Finding you". If it cannot find one it says why, honestly: "Where am I?" (location not allowed; tap to ask), "Location is off" (switched off on the watch), or "Can't find you" (no fix). Each offers a "Pick a town" button. It tries again whenever the page comes back on screen.
- **Towns.** A long press on any weather page, or the button above, opens a short town list (Bali, Singapore, London, Sydney, New York, Tokyo, or "My location"). A picked town pins the weather to it until changed, and its name takes the word slot so it is clear the weather is not from the watch.
- **Offline, nothing cached:** a grey sleeping cloud with floating z's, "Napping", "Needs Wi-Fi". **First load:** a plain cloud, "Looking".

## Numerals

The temperature uses the compass letter strokes (monoline, round ends), thickened and shaded as charcoal clay so it reads as a fat, inflated toy number. The degree sign is a small orange clay ring.

## Motion

1. **Gentle idle only.** Each character has one gentle loop: the sun's rays wobble and breathe, clouds drift, drops and snowballs fall and fade, stars twinkle, the moon rocks, the sun peeks from behind its cloud, the storm cloud shivers when the bolt flashes.
2. **Blinks.** Bead eyes blink every few seconds, with an occasional double blink.
3. **Physical paging.** The pager follows the finger and the crown inside the dial window; the gauge and chips switch to the day you land on.
4. **Cheap.** Each shaded clay piece is rendered once into a bitmap and reused, so a frame is only bitmap draws plus the face.

## Data and privacy

Live Open-Meteo data over Wi-Fi, no key, refreshed at most every 30 minutes. The location is a picked town if there is one (the watch's location is then not read at all), otherwise where the watch is: coarse location, asked for once, read only when the weather refreshes, with every enabled provider (fused, GPS, network) asked for a fresh fix at the same time, then the newest last-known fix. It is rounded to two decimals (about a kilometre) before it is stored or sent. If the watch cannot say, the last coordinates that worked are used, then a parent-set `WeatherConfig.PARENT_LOCATION` (unset by default). Nothing about the child is sent. The last good response is cached with its fetch time; offline shows the cache with its time, or the sleeping cloud if there is none. "Today" is the date where the forecast is for, not the watch's own clock.
