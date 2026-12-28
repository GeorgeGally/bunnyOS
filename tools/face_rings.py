"""The Rings face: stacked discs in the system colour, each a step higher than the one under it with a soft shadow, and
one thin radial mark on each that turns with the time: a dark line on the centre disc for the hour, a white mark across
the next ring for the minutes and one across the ring after it for the seconds (awake only). No numerals, no ticks.

The captain's reference is a red wall clock of four stacked discs in one hue, told apart by their shadows. Here every
disc is the system colour; one untinted layer of light and shadow gives the steps, each band clipped to its own ring so
a disc's shadow falls only on the one under it.

Everything takes the generator module, g, for its helpers: tools/generate-watchface-styles.py calls assets, awake,
ambient and previews.
"""
import face_dot

C = 225
RADII = [225, 178, 132, 84]        # the base (the whole screen), then each disc up the stack
MARK_W = 5
HOUR = (0, RADII[3] - 6)           # the hour line: from the middle out to near the centre disc's edge
MINUTE = (RADII[3] + 5, RADII[2] - 5)
SECOND = (RADII[2] + 5, RADII[1] - 5)


def box(span):
    _, outer = span
    return (C - 6, C - outer - 4, 12, outer + 8)


def shade_svg():
    """Light and shadow only (white and black at low opacity), laid over the system colour."""
    defs = ['<filter id="s" x="-20%" y="-20%" width="140%" height="140%"><feGaussianBlur stdDeviation="7"/></filter>',
            '<radialGradient id="l" cx=".36" cy=".32" r=".85"><stop offset="0" stop-color="#fff" stop-opacity=".12"/>'
            '<stop offset=".6" stop-color="#fff" stop-opacity="0"/><stop offset="1" stop-color="#000" stop-opacity=".14"/></radialGradient>',
            '<linearGradient id="e" x1=".15" y1=".1" x2=".85" y2=".9"><stop offset="0" stop-color="#fff" stop-opacity=".55"/>'
            '<stop offset=".45" stop-color="#fff" stop-opacity="0"/><stop offset="1" stop-color="#000" stop-opacity=".18"/></linearGradient>']
    body = []
    for k, outer in enumerate(RADII):
        inner = RADII[k + 1] if k + 1 < len(RADII) else 0
        # the band of this level that shows: from its own edge in to the edge of the disc on it
        defs.append('<clipPath id="b%d"><path clip-rule="evenodd" d="M %d %d m -%d 0 a %d %d 0 1 0 %d 0 a %d %d 0 1 0 -%d 0 %s"/></clipPath>'
                    % (k, C, C, outer + 30, outer + 30, outer + 30, 2 * (outer + 30), outer + 30, outer + 30, 2 * (outer + 30),
                       ("M %d %d m -%d 0 a %d %d 0 1 0 %d 0 a %d %d 0 1 0 -%d 0" % (C, C, inner, inner, inner, 2 * inner, inner, inner, 2 * inner)) if inner else ""))
        layer = ['<circle cx="%d" cy="%d" r="%d" fill="url(#l)"/>' % (C, C, outer)]
        if inner:
            # the disc on this one throws a soft shadow down and to the right
            layer.append('<circle cx="%d" cy="%d" r="%d" fill="#000" fill-opacity=".38" filter="url(#s)"/>' % (C + 3, C + 7, inner))
        if k:
            # its own edge catches the light on the upper left
            layer.append('<circle cx="%d" cy="%d" r="%.1f" fill="none" stroke="url(#e)" stroke-width="2"/>' % (C, C, outer - 1))
        body.append('<g clip-path="url(#b%d)">%s</g>' % (k, "".join(layer)))
    return '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 450 450"><defs>%s</defs>%s</svg>' % ("".join(defs), "".join(body))


def mark(span, colour="#fff", width=MARK_W):
    a, b = span
    return '<path d="M %d %d L %d %d" stroke="%s" stroke-width="%d" stroke-linecap="butt"/>' % (C, C - a, C, C - b, colour, width)


def mark_colour(g, i):
    """White as in the reference, or the colour's own ink where white would not show on it."""
    return "#ffffff" if g.contrast("#ffffff", g.COLOURS[i]) >= 1.5 else g.ink_on(g.COLOURS[i])


def hour_colour(g, i):
    """A dark line as in the reference, or white on a colour too dark for one to show."""
    dark = "#17120b"
    return dark if g.contrast(dark, g.COLOURS[i]) >= 3 else "#ffffff"


def assets(g):
    g.save_svg(shade_svg(), "rings_shade")
    for name, span in (("hour", HOUR), ("min", MINUTE), ("sec", SECOND)):
        g.save_svg(face_dot.in_box(box(span), mark(span)), "rings_%s" % name, size=box(span)[2:])
    for name, span in (("hour", HOUR), ("min", MINUTE)):
        g.save_svg(face_dot.in_box(box(span), mark(span, g.GREY, 3)), "amb_rings_%s" % name, size=box(span)[2:])
    g.save_svg(g.svg450("".join('<circle cx="%d" cy="%d" r="%d" fill="none" stroke="%s" stroke-width="1.6"/>' % (C, C, r, g.GREY)
                                for r in RADII[1:])), "amb_rings_rings")


def awake(g):
    t = face_dot.turning

    def option(i):
        ink = g.solid(mark_colour(g, i))
        return (g.bg(g.argb(i)) + g.img("rings_shade") + t("Hour", "rings_hour", box(HOUR), g.solid(hour_colour(g, i)))
                + t("Minute", "rings_min", box(MINUTE), ink) + t("Second", "rings_sec", box(SECOND), ink))
    return "\n".join([g.by_colour(option, 20), g.LAUNCH])


def ambient(g):
    """Asleep: the rings in thin outline and the hour and minute marks, no seconds."""
    t = face_dot.turning
    return "\n".join([g.img("amb_rings_rings"), t("Hour", "amb_rings_hour", box(HOUR)), t("Minute", "amb_rings_min", box(MINUTE))])


def scene_svg(g, i, hour=10, minute=10, second=32):
    """The face at a time, as one picture: for the app's chooser."""
    shade = shade_svg()
    defs = shade.split("<defs>", 1)[1].split("</defs>", 1)[0]
    shade_body = shade.split("</defs>", 1)[1].rsplit("</svg>", 1)[0]
    turn = lambda angle, body: '<g transform="rotate(%.2f %d %d)">%s</g>' % (angle, C, C, body)
    body = '<defs>%s</defs><rect width="450" height="450" fill="%s"/>%s' % (defs, g.COLOURS[i], shade_body)
    body += turn((hour % 12 + minute / 60) * 30, mark(HOUR, hour_colour(g, i)))
    body += turn(minute * 6, mark(MINUTE, mark_colour(g, i))) + turn(second * 6, mark(SECOND, mark_colour(g, i)))
    return '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 450 450">%s</svg>' % body


def previews(g):
    face_dot.previews(g, "rings", scene_svg)
