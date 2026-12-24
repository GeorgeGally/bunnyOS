# Music — art direction

**Screen:** the Music page of the bunnyOS pager on the Pixel Watch 2 round OLED (450 px, 320 dpi)
**Brief:** a little record player you could hold. Same moulded toy as the compass and clock: Teenage Engineering precision, Mattel warmth.

## Splash

Every arrival on the page opens on a splash (`MusicSplash.kt`) for the same time as the other sections' splashes, on the system colour: the Friend in its headphones, big, nods to the beat while three candy notes pop out round it, over the word *Music*. A tap hurries it on; leaving the page brings it back.

## Mood

The system colour edge to edge, one fat candy button, a tiny record that turns while the song plays. Calm enough for bedtime, squishy enough that pressing play feels like a reward. It is a remote control for music that lives somewhere else (YouTube Music, or the demo tunes), so it never pretends to be a library.

## Family rules (shared with compass and clock)

- The plate is the system colour, solid and full-bleed, like every screen. Words and marks are white, or charcoal `#1E1B19` where white would not reach a 2.5 contrast; buttons and the progress ring are the system's candy colour, never darkened (black turns a lemon or lime olive brown), only lightened for shading.
- Depth from soft drop shadows under raised parts and a top-left light on the buttons.
- Fat, slightly inflated type: Fredoka (OFL) at heavy weight, filled with a top-left lit gradient, a gloss line on the shoulders and a cast shadow, the same treatment as the clock's numerals.
- No eyebrow labels, no wide letter-spacing, no side-stripe accents, no decorative symbols. Black outside the dial.

## Layout (fractions of the radius r)

| Part | Where | Notes |
|---|---|---|
| Progress ring | just inside the edge, radius 0.915, width 0.03 | a thin candy band on a faint track, starting just left of the bottom and growing clockwise. No ticks, no numbers, no page dots round the edge. It steps aside while volume is open. |
| Record | centre (0, -0.37), radius 0.3 | artwork printed on a picture disc inside a thin charcoal vinyl edge, with a cream centre label and an orange spindle. No artwork: a charcoal record with grooves and an orange label with a little face. |
| Title | (0, 0.1) | heavy rounded type, one line; a long title rests whole at its start, glides sideways slowly with its ends fading into the plate, and rests again each time it comes round. |
| Artist | (0, 0.255) | smaller, softer, one line. |
| Transport | row at y 0.535 | big inflated candy play/pause (radius 0.175), cream previous/next (radius 0.118) at x ±0.43. Only the three transport icons. |

## Songs (crown)

The crown is the only way through the queue. The first detent, either way, slides the now-playing view up and off the plate and the whole queue rises as a wheel of rows, opened on the song that is playing: the centred row big, the rows above and below smaller and faded. Each row is a small record plus the title; the playing song's record turns and wears a candy ring. Tap the centred row to play it; tapping the playing song goes back to now-playing without starting it again, and so does going past either end. Vertical swipes do the same as the crown. Turning through the songs is silent: the only tick is one light one when a song starts. The side button is never used inside music.

## Volume

Tap the record to reveal volume. A chunky moulded arc opens round the plate, candy up to the current level with a cream knob, and the clock's inflated numerals show the level from 0 to 10 in the middle. Drag round the arc, or tap it, to set it. Tap the record again, or wait three seconds, to hide it. The crown keeps scrolling tracks and simply closes volume first. Volume is the system media volume, the same one YouTube Music uses. Starting a song brings back a muted media stream, or one turned right down to 0.

## Motion

- Playing: the record turns at a slow 10 rpm. Paused: it eases to a stop and settles.
- A paused song is still: once the record has stopped and a long title has come back to its start, the page is not drawn again until something changes.
- Play/pause is squishy: press squashes the button down 8 % with its shadow tightening, release overshoots on a spring.
- Track change: the record slides out the way it was sent and the new one slides in with its title.
- Progress ring grows smoothly, never steps.
- Nothing flashes. Nothing moves faster than a child can follow.

## States

- **Playing / paused** as above.
- **Nothing playing:** the record sits still with a sleepy face drawn in its grooves, one big candy pill button reads *Play music*. It opens YouTube Music, or starts the demo tunes.
- **No permission:** the record sits still, the line reads *Ask a grown-up to switch on music*. A grown-up tap opens the notification-access settings when the system offers them.
- **Not installed:** the line reads *No music app / on this watch yet*.

## Honesty

The page always shows what is really happening. Artwork, queue and controls appear only when the source provides them. No pretend casting: a speaker picker only appears if the system gives a real route list.
