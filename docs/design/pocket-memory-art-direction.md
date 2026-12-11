# Pocket Memory — art direction

**Screen:** Pixel Watch 2, 450 px round OLED · **Module:** `com.bunnyos.game` · **Date:** 2026-12-11
**Brief:** the companion's second game. Six moulded tiles, three hidden pairs, 30 to 60 seconds, nothing to lose. It should feel like a pocket toy from the same box as the compass, the clock and Star Garden.

## Mood

A tiny tray of toy tiles on a black housing. Every tile is a fat, inflated piece of clay with a rivet in the middle, like the hub of the compass. Turn one over and a star, a flower or a tulip is printed on a cream face. The companion sits above the tray and watches the tiles with its eyes, gasps a little at each flip, and goes soft-eyed with orange hearts when a pair clicks. Calm, tactile, a little proud. Never a clock to beat.

## Family rules (shared with Star Garden, the compass and the clock)

- Pure black page. Black is free on OLED and lets the orange and cream read as lit plastic.
- Cream `#F2ECE1`, charcoal `#1E1B19`, one orange `#FF5A1F`, butter `#FFD96A`, pink `#FF8FA3`, lime `#C5F23C` for leaves. Nothing else.
- Fat moulded forms lit from the top left, a warm shade pooling underneath: the weather clay, reused. Numerals are not needed at all.
- The compass's ring of tiny dots just inside the bezel, and a solid orange ring on the bezel with round caps and a gap at six o'clock for the page dots.
- No eyebrow labels, no wide letter-spacing, no coloured side stripes, no words and no icons beyond the three button glyphs. Generous space above and around every button.

## The companion

The existing `FaceBrain` and `FaceRenderer`, parked small above the tray (large on home and the end card). Nothing new is invented. Expressions come from the face's own set:

| Moment | Expression |
|---|---|
| Waiting at home, playing, paused | happy: round eyes, a small smile and a blush |
| Tiles dealt | excited, one bounce |
| A tile turns over | the eyes look at it |
| Pair found | love (orange heart eyes) and a hop |
| Not a pair | thinking, a gentle shake of the two tiles |
| Last pair | love, then laugh on the end card |
| Tapped at rest | laugh, love, wink or excited in turn |

## Pieces

- **Tray:** a socket in the black housing for each tile, shadowed wall on the upper left and a lit lip on the lower right, the same language as Star Garden's lanes.
- **Tile back:** orange clay, a cream rivet with a charcoal dot in its centre, sitting in a shallow pressed-in dish.
- **Tile face:** cream clay with one clay symbol, centred.
- **Star:** butter clay, the weather star. **Flower:** five round pink petals around a butter core. **Tulip:** an orange bulb on two lime leaves. The three differ by outline as well as colour.
- **Ring:** progress, not time. It fills a third (or a half in easy mode) for each pair found, and is full on the end card.
- **Plate:** the clock's cream dial rising from the bottom on home and the end card, lit from the top left. Little tiles sit on it: orange backs that turn over to dark chips carrying the symbols, so they read against the cream.

## Screens

1. **Home.** The companion big at the top, one wide orange play button, and a cream plate along the bottom arc where three little tiles turn over in turn. Nothing else.
2. **Play.** The companion small at the top, the tray of tiles below it, 3 × 2. In easy mode a 2 × 2 tray of bigger tiles. The ring fills as pairs are found.
3. **Pause.** The tray steps out of the way (nothing to peek at), leaving only the ring to show how far the round got. The companion at its home pose, one wide orange resume button, one small cream stop button lower. Appears by itself when the screen sleeps or the app is left, and survives the app being killed. Tap the companion during play to pause.
4. **End card.** The companion laughs, a cream home button and a wide orange replay button, and the found pairs pop in on the cream plate along the bottom arc as dark chips. No number, no best, no time.

## Input

- Tap a tile to flip it. The hit zone is the whole cell around the tile, gap included, so no tap falls between tiles. Flipping happens on lift, so a horizontal swipe to the next app never turns a tile.
- Crown: the first detent shows a cream focus ring on a face-down tile and each one after moves it to the next; a tap anywhere on the dial that is not a tile flips the focused tile (the crown's own press belongs to the system and the pager). On pause and the end card the crown moves focus between the two buttons and a tap on the empty dial confirms.
- Side button is the pager's and is never used here. Swipes are the pager's.

## Fair play

- A pair that does not match turns back after 1.1 s, or at once when the next tile is tapped. Nothing is counted against anyone.
- No timer on screen, no score, no streak, no best time, no "you missed".
- Fresh shuffle every round, never the same layout twice in a row. After two slow rounds in a row (over 50 seconds of play each) the next round is the easy one, 2 pairs; the round after returns to 3.
- A round is saved after every flip and when the screen sleeps or the app is left. A killed app comes back on the pause card, with unmatched tiles face down and the pairs found kept.

## Motion

Everything playful is a spring kicked by an event: the flip (a card turn with a little overshoot), the hop of a matched pair, the shake of a mismatch, the pop of the deal, the squash under a finger, the breathing of the play button. Reduced motion (system animation scale 0) turns flips into instant swaps and removes the deal, hop, shake, breathing and bursts; the cues become colour and expression only.

## Out of scope

Tilt, sound, networking, accounts, scores shared anywhere.

## Self-critique (2026-12-11, emulator only)

Round 1 (orange tiles on black, a tiny companion, home and end card all black): charm 7.5, craft 7.5, polish 7, motion 7. Worst flaws against the compass and clock sheets, and the fixes:

1. Flat orange slabs that floated on the black. Fix: a socket for every tile and a pressed-in dish under each rivet, in Star Garden's lane language.
2. No cream anywhere, so no family resemblance to the dials. Fix: the cream plate on home and the end card; the little tiles flip to dark chips so they read on it.
3. A lost companion and a cluttered pause card. Fix: companion up from 0.40 to 0.56 of its home size, tray shortened to make room; the tray leaves the pause card.

Round 2 scores, honestly: charm 8.5, craft 8.5, polish 8, motion 8. Not 9. Why it stops here:

- Motion was judged from emulator frames grabbed after taps (deal pop, flip through the edge-on frame, match hop and burst, mismatch shake, ring ease). How it feels under a thumb, the haptics and the crown's focus step can only be judged on the wrist.
- The pause card is plain by choice (same as Star Garden's); the end card's laughing face is the face's own pale arcs.
- The play screen is black-housed by the brief, so it is a cousin of the face rather than the cream dials; the plate carries the family on the card screens only.
