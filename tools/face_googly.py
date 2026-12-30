"""The Googly face: two big plastic googly eyes on the system colour, with loose black pupils that roll and bounce the
way the watch is held and rattle when it is shaken, and the time under them.

The captain: "make another googly eye watch face, where eyes move with watch movement", then "googly eyes should be more
loose" and "can u style the googly eyes a little better". Each eye is a domed clear lens on a white backing: a thin dark
rim, a soft shadow on the colour, the dome a little shaded towards its edge, and a big curved highlight with a speck of
light on top that stays put while the pupil rolls under it. The pupils are black with a sheen of their own. The eyes are
not quite the same size, as a pair of real ones never is.

The pupils fall the way gravity pulls in the face's own plane, easing there with a little swing past; the two eyes
follow on slightly different times, so they never move as one. In the app they are rolled by real physics (LiveGoogly). A shake rattles them in a layer of their own, never out of the white. Asleep: the eyes in thin outline,
the pupils resting in the middle, the time in outline.

Everything takes the generator module, g, for its helpers: tools/generate-watchface-styles.py calls assets, awake,
ambient and previews.
"""
import face_dot

C = 225
# where each eye sits and how big it is (face units): the left a little bigger and higher, as a pair of real ones are
EYES = ((140, 184, 92), (318, 198, 80))
RIM = 3.5
PUPIL = 0.44                       # a pupil's radius, as a share of its eye's
GAIN = 7.0                         # a little lean (about 8 degrees off flat) already takes a pupil to its farthest
# The swing: (share of the way, seconds, curve) for each layer. The captain found four strongly swinging layers "erratic
# and not smooth": the watch restarts every curve at each reading, and a curve that throws hard throws again each time.
# So one layer that eases out with a little swing past, smooth however often it is restarted. (In the app the pupils
# are rolled by real physics instead, LiveGoogly.) The farthest it rests is REST of its room, so the swing past and the
# rattle never take it through the rim.
LOOSE = ((1.0, 0.6, "0.3 1.0 0.5 1.1"),)
SWING_PAST = 1.15                  # how far past its rest the swing runs a pupil at most, flung from side to side
RATTLE = 0.06                      # how far a shake rattles it, as a share of its room
REST = (1 - RATTLE) / SWING_PAST
OUT_OF_STEP = (1.0, 1.15)          # the right eye follows a little slower than the left
TIME = (376, 70)                   # the digits' middle and height, under the eyes


def pupil_r(r):
    return round(r * PUPIL)


def room(r):
    """How far a pupil's middle can go from its eye's: the white inside the rim, less the pupil."""
    return r - RIM - pupil_r(r)


def lens_svg(ink):
    """The two eyes under their pupils: the shadow on the colour, the thin rim, and the white backing seen through the
    dome, a little shaded towards its edge and at the bottom, where the dome curves away."""
    defs = ('<radialGradient id="w" cx=".42" cy=".36" r=".72"><stop offset="0" stop-color="#fdfdfe"/>'
            '<stop offset=".5" stop-color="#f1eff4"/><stop offset=".85" stop-color="#dcd8e1"/><stop offset="1" stop-color="#c2bbc8"/></radialGradient>'
            '<radialGradient id="d" cx=".5" cy=".18" r=".9"><stop offset=".7" stop-color="#000" stop-opacity="0"/>'
            '<stop offset="1" stop-color="#2b2232" stop-opacity=".16"/></radialGradient>'
            '<filter id="s" x="-30%" y="-30%" width="160%" height="160%"><feGaussianBlur stdDeviation="7"/></filter>')
    body = ""
    for cx, cy, r in EYES:
        body += '<circle cx="%d" cy="%d" r="%d" fill="#1a1020" fill-opacity=".32" filter="url(#s)"/>' % (cx + 3, cy + 9, r)
        body += '<circle cx="%d" cy="%d" r="%g" fill="%s"/>' % (cx, cy, r, ink)
        body += '<circle cx="%d" cy="%d" r="%g" fill="url(#w)"/>' % (cx, cy, r - RIM)
        body += '<circle cx="%d" cy="%d" r="%g" fill="url(#d)"/>' % (cx, cy, r - RIM)
    return '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 450 450"><defs>%s</defs>%s</svg>' % (defs, body)


def shine_svg():
    """The dome's shine, over the pupils and still while they roll: a big soft curve of light round the upper left, a
    bright speck in it, and a faint light along the lower right of the rim where the dome turns."""
    defs = ('<linearGradient id="h" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#fff" stop-opacity=".95"/>'
            '<stop offset="1" stop-color="#fff" stop-opacity=".15"/></linearGradient>')
    body = ""
    for cx, cy, r in EYES:
        inner = r - RIM - 5
        # a crescent: the arc of the dome's edge, and a flatter arc inside it
        a0, a1 = (cx - inner * .94, cy - inner * .2), (cx + inner * .2, cy - inner * .94)
        body += ('<path d="M %.1f %.1f A %.1f %.1f 0 0 1 %.1f %.1f Q %.1f %.1f %.1f %.1f Z" fill="url(#h)"/>'
                 % (a0[0], a0[1], inner, inner, a1[0], a1[1], cx - inner * .5, cy - inner * .52, a0[0], a0[1]))
        body += '<circle cx="%.1f" cy="%.1f" r="%.1f" fill="#fff"/>' % (cx - r * .16, cy - r * .48, r * .1)
        body += '<circle cx="%.1f" cy="%.1f" r="%.1f" fill="#fff" fill-opacity=".9"/>' % (cx - r * .02, cy - r * .52, r * .045)
        body += ('<path d="M %.1f %.1f A %.1f %.1f 0 0 1 %.1f %.1f" fill="none" stroke="#fff" stroke-opacity=".7" stroke-width="3.5" stroke-linecap="round"/>'
                 % (cx + inner * .92, cy + inner * .3, inner, inner, cx + inner * .3, cy + inner * .92))
    return '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 450 450"><defs>%s</defs>%s</svg>' % (defs, body)


def pupil_svg(r):
    """A black pupil with a sheen of its own: lighter towards the upper left, and a soft speck."""
    return ('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 %d %d"><defs><radialGradient id="p" cx=".36" cy=".32" r=".8">'
            '<stop offset="0" stop-color="#4a4252"/><stop offset=".55" stop-color="#16121a"/><stop offset="1" stop-color="#050407"/>'
            '</radialGradient></defs><circle cx="%d" cy="%d" r="%d" fill="url(#p)"/>'
            '<ellipse cx="%.1f" cy="%.1f" rx="%.1f" ry="%.1f" fill="#fff" fill-opacity=".35" transform="rotate(-30 %.1f %.1f)"/></svg>'
            % (2 * r, 2 * r, r, r, r, r * .62, r * .55, r * .22, r * .13, r * .62, r * .55))


def outline_svg(grey):
    body = ""
    for cx, cy, r in EYES:
        body += '<circle cx="%d" cy="%d" r="%g" fill="none" stroke="%s" stroke-width="2.4"/>' % (cx, cy, r - 2, grey)
        body += '<circle cx="%d" cy="%d" r="%g" fill="none" stroke="%s" stroke-width="2.4"/>' % (cx, cy, pupil_r(r) - 2, grey)
    return '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 450 450">%s</svg>' % body


def pupil(g, k):
    """Eye k's pupil, in its layers: those that each lean a share of the way on their own loose swing, one inside them
    that rattles on a shake, and the pupil itself."""
    cx, cy, r = EYES[k]
    reach = room(r) * REST
    pull = "sqrt([ACCELEROMETER_X] * [ACCELEROMETER_X] + [ACCELEROMETER_Y] * [ACCELEROMETER_Y] + 0.09)"
    lean = lambda axis, sign, share: ("%s[ACCELEROMETER_%s] / %s * %g * clamp(%s * %g, 0, 1) * %s%s"
                                      % (sign, axis, pull, reach * share, pull, GAIN / 9.8, g.FELT, g.AGAIN))
    rattle = lambda speed, shift: "%g * %s * sin(%s * %g + %g)%s" % (room(r) * RATTLE, g.SHAKE, g.MS, speed, shift, g.AGAIN)
    p = pupil_r(r)
    inner = ('<Group name="rattle" x="0" y="0" width="450" height="450">%s%s%s</Group>'
             % (g.moved("x", rattle(0.0377 + .006 * k, 2.1 * k)), g.moved("y", rattle(0.0341 - .005 * k, 1.7 + k)),
                g.img("googly_pupil_%d" % k, cx - p, cy - p, 2 * p, 2 * p)))
    for share, seconds, controls in reversed(LOOSE):
        swing = ("%.3f" % (seconds * OUT_OF_STEP[k]), controls)
        inner = ('<Group name="swing" x="0" y="0" width="450" height="450">%s%s%s</Group>'
                 % (g.moved("x", lean("X", "0 - ", share), swing), g.moved("y", lean("Y", "", share), swing), inner))
    return '<Group name="pupil" x="0" y="0" width="450" height="450">%s</Group>' % inner


def assets(g):
    g.save_svg(lens_svg(g.INK), "googly_whites")
    g.save_svg(shine_svg(), "googly_glints")
    for k, (_, _, r) in enumerate(EYES):
        p = pupil_r(r)
        g.save_svg(pupil_svg(p), "googly_pupil_%d" % k, size=(2 * p, 2 * p))
    g.save_svg(outline_svg(g.GREY), "amb_googly_eyes")


def time_font(g, i):
    """The time in the colour's own deep shade, like the eyes a toy's, and in white on a dark colour."""
    return "fat_white" if g.is_dark(g.COLOURS[i]) else "fat_%d" % i


def awake(g):
    def option(i):
        return g.bg(g.solid(g.COLOURS[i])) + g.fat_digits(*TIME, time_font(g, i))
    return "\n".join([g.by_colour(option), g.img("googly_whites"), pupil(g, 0), pupil(g, 1), g.img("googly_glints"), g.LAUNCH])


def ambient(g):
    return "\n".join([g.img("amb_googly_eyes"), g.fat_digits(*TIME, "fat_line")])


def scene_svg(g, i):
    """The face at rest, the pupils fallen as on a wrist held up, for the app's chooser (no digits: the chooser shows the
    looks, not the time)."""
    def inner(svg):
        return svg.split(">", 1)[1].rsplit("</svg>", 1)[0]
    body = '<rect width="450" height="450" fill="%s"/>' % g.COLOURS[i] + inner(lens_svg(g.INK))
    for k, (cx, cy, r) in enumerate(EYES):
        p = pupil_r(r)
        px, py = cx + (9 if k == 0 else -7), cy + room(r) * REST * .6
        body += '<svg x="%.1f" y="%.1f" width="%d" height="%d" viewBox="0 0 %d %d">%s</svg>' % (px - p, py - p, 2 * p, 2 * p, 2 * p, 2 * p, inner(pupil_svg(p)))
    body += inner(shine_svg())
    return '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 450 450">%s</svg>' % body


def previews(g):
    face_dot.previews(g, "googly", scene_svg)
