# Music — art direction

**Screen:** the Music page of the bunnyOS pager on the Pixel Watch 2 round OLED (450 px, 320 dpi)
**Brief:** a little record player you could hold. Same moulded toy as the compass and clock: Teenage Engineering precision, Mattel warmth.

## Mood

A cream plastic turntable lid, one fat orange button, a tiny record that turns while the song plays. Calm enough for bedtime, squishy enough that pressing play feels like a reward. It is a remote control for music that lives somewhere else (YouTube Music, or the demo tunes), so it never pretends to be a library.

## Family rules (shared with compass and clock)

- A warm cream convex plate `#F2ECE1` (lit `#FBF8F2`, shade `#DCD3C4`) running full-bleed to the edge like the clock, charcoal ink `#1E1B19`, one orange `#FF5A1F`.
- Depth from three moves only: top-left light on the plate, a soft inner rim shadow, soft drop shadows under raised parts.
- Fat, slightly inflated type: Fredoka (OFL) at heavy weight, filled with a top-left lit gradient, a gloss line on the shoulders and a cast shadow, the same treatment as the clock's numerals.
- No eyebrow labels, no wide letter-spacing, no side-stripe accents, no decorative symbols. Black outside the dial.

## Layout (fractions of the radius r)

| Part | Where | Notes |
|---|---|---|
| Progress ring | just inside the edge, radius 0.915, width 0.052 (the clock's ring) | a solid orange moulded band on a faint track, starting just left of the bottom and growing clockwise, leaving a gap for the page dots. No ticks, no numbers. It steps aside while volume is open. |
| Record | centre (0, -0.37), radius 0.3 | artwork printed on a picture disc inside a thin charcoal vinyl edge, with a cream centre label and an orange spindle. No artwork: a charcoal record with grooves and an orange label with a little face. |
| Tonearm | pivot at the record's top right | charcoal arm with a counterweight, orange head, cream pivot. It rests on the record while playing and swings off when paused. |
| Title | (0, 0.1) | heavy rounded type, charcoal, one line; a long title rests whole at its start, glides sideways slowly with its ends fading into the plate, and rests again each time it comes round. |
| Artist | (0, 0.255) | smaller, warm grey, one line. |
| Transport | row at y 0.535 | big orange inflated play/pause (radius 0.175), cream previous/next (radius 0.118) at x ±0.43. Only the three transport icons. |

## Songs (crown)

The crown is the only way through the queue. The first detent, either way, slides the now-playing view up and off the plate and the whole queue rises as a wheel of rows, opened on the song that is playing: the centred row big and dark, the rows above and below smaller and faded. Each row is a small record plus the title; the playing song's record turns and wears an orange ring. Tap the centred row to play it; tapping the playing song goes back to now-playing without starting it again, and so does going past either end. Vertical swipes do the same as the crown. Turning through the songs is silent: the only tick is one light one when a song starts. The side button is never used inside music.

## Volume

Tap the record to reveal volume. A chunky moulded arc opens round the plate, orange up to the current level with a cream knob, and the clock's inflated numerals show the level from 0 to 10 in the middle. Drag round the arc, or tap it, to set it. Tap the record again, or wait three seconds, to hide it. The crown keeps scrolling tracks and simply closes volume first. Volume is the system media volume, the same one YouTube Music uses.

## Motion

- Playing: the record turns at a slow 10 rpm and floats on a two-second breathing bob. Paused: it eases to a stop and settles.
- Playing, the record sounds: the system colour blooms softly on the plate under it and under the play button, and three thin rings go out from the record, slowing and fading before they reach the progress ring or the title. A pale system colour uses its shade so it still shows on cream. All of it fades away with the record when the song pauses or the arm lifts.
- A paused song is still: once the record has stopped and a long title has come back to its start, the page is not drawn again until something changes.
- Play/pause is squishy: press squashes the button down 8 % with its shadow tightening, release overshoots on a spring.
- Track change: the tonearm lifts, the record slides out the way it was sent and the new one slides in with its title, then the arm drops back on.
- Progress ring grows smoothly, never steps, with a small bead of light on its leading end.
- Nothing flashes. Nothing moves faster than a child can follow.

## States

- **Playing / paused** as above.
- **Nothing playing:** the record sits still with a sleepy face drawn in its grooves, one big orange pill button reads *Play music*. It opens YouTube Music, or starts the demo tunes.
- **No permission:** the record sits still, the line reads *Ask a grown-up to switch on music*. A grown-up tap opens the notification-access settings when the system offers them.
- **Not installed:** the line reads *No music app / on this watch yet*.

## Honesty

The page always shows what is really happening. Artwork, queue and controls appear only when the source provides them. No pretend casting: a speaker picker only appears if the system gives a real route list.
