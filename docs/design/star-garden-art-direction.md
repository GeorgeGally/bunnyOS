# Star Garden — art direction

**Screen:** Pixel Watch 2, 450 px round OLED · **Module:** `com.bunnyos.game` · **Date:** 2026-12-11
**Brief:** the companion's first game. A 45-second star catcher that Charlotte can play with one thumb, one crown, and no pressure. It should feel like a pocket toy from the same box as the compass and clock.

## Mood

A tiny night garden on a black housing. The companion wears a little orange basket like a hat and stands under three soft lanes of falling light. Seeds and stars drop like warm sweets; sleepy clouds drift in and bump the basket without ever hurting. Everything is moulded, fat and matte, lit from the top left. Calm, playful, a little proud when it catches something.

## Family rules, shared with the compass and clock

- Pure black page, like the face page. Black is free on OLED, and the glowing things need it. This makes Star Garden a cousin of the face rather than of the cream compass and clock dials.
- Cream `#F2ECE1`, charcoal `#1E1B19`, one orange `#FF5A1F`, plus the lime LED `#C5F23C` for seeds and leaves.
- Fat, inflated, moulded forms with a soft top-left light and a warm shade pooling underneath (the weather clay, reused). No gradients except light on plastic.
- Numerals are the compass monoline strokes, thickened into cream clay.
- A solid orange ring on the outer bezel with round caps, like the weather and timer rings. It leaves a gap at six o'clock for the page dots. It fills during the count-in, drains during the round, and on home and the end card shows how far the current garden has grown.
- No eyebrow labels, no wide letter-spacing, no coloured side stripes, no icons beyond the button glyphs, no words at all on the playing screens. Generous space above and around every button.

## The companion

The existing face is the character: the same `FaceBrain`, `FaceScene` and `FaceRenderer` that draw the face page, scaled down and parked under the basket. Nothing new is invented. It reacts only with what the face already has:

| Moment | Expression |
|---|---|
| Waiting at home, playing, paused | content: round eyes, a small smile, a little blush (new `Expression.CONTENT`, not on the crown wheel) |
| 3, 2, 1 | excited, bounces once per count |
| Eyes follow the next item down the lane | gaze (`attend`) |
| Seed caught | happy squint |
| Star caught | love (orange heart eyes) |
| Cloud bump | sleepy lids and a soft wobble |
| Round done | laugh, then content |
| Tapped at rest | laugh, love, wink or excited in turn |

The basket tilts into each move and squashes when something drops in.

## Pieces

- **Seed:** a plump lime clay seed with a soft glow and a short tail. Lime is the colour of leaves, so a caught seed is what the garden grows.
- **Star:** the weather star in glowing yellow-orange clay, with a twinkle.
- **Sleepy cloud:** the weather cloud shape in warm grey, with tiny closed eyes.
- **Basket:** an orange clay bowl with a cream rim, worn on the head.
- **Lanes:** three soft charcoal columns on black, 0.25 of the screen wide each. The lane under the basket is a little lighter. A moulded pad sits at the foot of each lane: orange where the basket is, a cream ring where the crown is pointing.
- **Garden plants:** seven little clay plants along the bottom arc. A plant goes sprout, then bud, then bloom (orange, cream, pink in turn). Leaves are lime clay.

## Screens

1. **Home.** Companion with its basket at the top centre, one big orange play button, the garden along the bottom arc. Nothing else.
2. **Ready (3 s).** Lanes dim, a fat cream 3, 2, 1 pops in the middle, the companion bounces on each count, the ring fills clockwise.
3. **Play (45 s).** Seed count in fat numerals at the top centre (also the pause target). Items fall in three lanes. The ring drains from twelve o'clock.
4. **Pause.** The companion glides back to its home pose, the field dims behind it with no falling things, one wide orange resume button below, one small cream stop button lower still. Appears by itself when the screen sleeps or the app is left, and survives the app being killed.
5. **End card.** `+N` in orange-and-cream numerals, the companion laughing, a cream home button and a wide orange replay button, and the garden growing along the bottom arc: plants rise and a few lime sparkles show which are growing. Home returns to the game's own home screen (garden and play); leaving the game is the side button's job.

## Input

- Tap a lane to move the basket there. Hit zones are the whole lane height.
- Crown: each detent moves a focus ring one lane; the basket follows 0.4 s later, or at once on any tap. On pause and end cards the crown moves focus between the two buttons and a tap on empty dial confirms.
- Side button is the pager's and is never used here. Swipes are the pager's.
- Tap the seed count to pause.

## Fair play

- Hit boxes are generous: a lane is 0.25 of the screen and the basket catches within 0.15 of a lane centre.
- Clouds only cost a 0.7 s wobble: lane changes are slower. Nothing is lost, there is no game over.
- No best score, no streak, no "you missed". The end card only shows what grew.
- Seeds bank locally. 20 seeds grow one plant; 140 seeds bloom the whole garden, then the colours turn over and it grows again.

## Motion

Everything playful is a spring kicked by an event: the basket's slide and tilt, the squash when it catches, the numeral pop, the count-in bounce. Items fall at a steady calm speed and twinkle gently. Reduced motion (system animation scale 0) removes the bounce, tilt, wobble, twinkle and bursts; the cues become colour and expression only.

## Self-critique (2026-12-11, emulator only)

Round 1 scored charm 7.5, craft 7.5, polish 7, motion 7. Its three worst flaws against the compass and clock sheets, and the fixes:

1. Not enough family resemblance: black and dim next to the cream dials. Fix: a cream moulded garden plate (lit from the top left, like the clock dial) under the plants on home and the end card, and the compass's ring of tiny dots inside the bezel ring on every screen.
2. A quiet playfield. Fix: the dot ring, cream-edged lane pads, a ring flash at Go.
3. Flat end card. Fix: `+N` counts up in a few steps; the play button breathes gently (both off under reduced motion).

Round 2 scores: charm 8, craft 8, polish 8, motion 7.5. Not 9. Why it stops here:

- Motion can only be judged from emulator frames. Squash, tilt, the count-in bounce and the crown commit delay need a wrist; no further emulator round can move that score.
- The play screen stays black-housed by the brief ("black backgrounds where possible"), so it is the face's cousin, with cream only in pads, numerals, rim and plate. More cream on the playfield would trade away the glow on seeds and stars.
- The plate's left and right ends are cut sharply by the bezel circle.

## Out of scope

Tilt, sound, networking, accounts, scores shared anywhere.
