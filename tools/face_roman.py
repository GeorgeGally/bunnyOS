"""The Roman face: I to XII round a dial in the system colour, upright so a child can read every one, with lollipop hands.

The numerals are drawn here as rounded strokes with small serifs, not set in a font, so they look the same on every
machine that runs the generator. Numerals and hands are in the colour's own ink (white on a dark colour, near-black on
a light one); the dots in the hands' tips and the second hand are the Friend's candy, where it can be seen.

Everything takes the generator module, g, for its helpers: tools/generate-watchface-styles.py calls assets, awake,
ambient and previews.
"""
import math
import os
import tempfile

NUMERALS = ["XII", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X", "XI"]
H = 38          # letter height, face units
STROKE = 7.0    # letter stroke
SERIF = 4.2     # serif stroke
GAP = 6.0       # between letters
WIDTH = {"I": 12, "V": 25, "X": 25}
RADIUS = 160    # numeral centres from the face centre
DOTS_R = 212    # the minute dots
NUMERALS_PX = 450  # the numeral layer is drawn at the screen's own size: it is the only full-dial picture of the face

# name: (tail below the pivot, where the bar ends, disc radius, disc centre, bar width, candy dot radius)
HANDS = {"hour": (18, 82, 16, 94, 15, 9), "min": (24, 124, 12, 132, 10, 6)}  # the minute tip stops short of the numerals
SECOND = (34, 194)  # tail and tip


def width(numeral):
    return sum(WIDTH[c] for c in numeral) + GAP * (len(numeral) - 1)


def glyph(c, x, y):
    """The strokes of letter c with its left edge at x and its middle at y: (main strokes, serifs) as SVG path data."""
    w, t, b = WIDTH[c], y - H / 2, y + H / 2
    if c == "I":
        return ("M %.1f %.1f L %.1f %.1f" % (x + w / 2, t, x + w / 2, b),
                "M %.1f %.1f L %.1f %.1f M %.1f %.1f L %.1f %.1f" % (x, t, x + w, t, x, b, x + w, b))
    if c == "V":
        return ("M %.1f %.1f L %.1f %.1f L %.1f %.1f" % (x + 3, t, x + w / 2, b, x + w - 3, t),
                "M %.1f %.1f L %.1f %.1f M %.1f %.1f L %.1f %.1f" % (x - 1, t, x + 8, t, x + w - 8, t, x + w + 1, t))
    return ("M %.1f %.1f L %.1f %.1f M %.1f %.1f L %.1f %.1f" % (x + 3, t, x + w - 3, b, x + w - 3, t, x + 3, b),
            "M %.1f %.1f L %.1f %.1f M %.1f %.1f L %.1f %.1f M %.1f %.1f L %.1f %.1f M %.1f %.1f L %.1f %.1f"
            % (x - 1, t, x + 8, t, x + w - 8, t, x + w + 1, t, x - 1, b, x + 8, b, x + w - 8, b, x + w + 1, b))


def numerals_svg(g, colour="#fff", stroke=STROKE, serif=SERIF, dots=True):
    """Every numeral, upright at its hour, and a dot for each minute between them."""
    main, serifs = [], []
    for hour, numeral in enumerate(NUMERALS):
        a = hour * math.pi / 6
        cx, cy = g.C + RADIUS * math.sin(a), g.C - RADIUS * math.cos(a)
        x = cx - width(numeral) / 2
        for c in numeral:
            m, s = glyph(c, x, cy)
            main.append(m)
            serifs.append(s)
            x += WIDTH[c] + GAP
    body = ('<path d="%s" fill="none" stroke="%s" stroke-width="%.1f" stroke-linecap="round" stroke-linejoin="round"/>'
            '<path d="%s" fill="none" stroke="%s" stroke-width="%.1f" stroke-linecap="round"/>'
            % (" ".join(main), colour, stroke, " ".join(serifs), colour, serif))
    if dots:
        body += "".join('<circle cx="%.2f" cy="%.2f" r="2.3" fill="%s"/>' % (
            g.C + DOTS_R * math.sin(m * math.pi / 30), g.C - DOTS_R * math.cos(m * math.pi / 30), colour)
            for m in range(60) if m % 5)
    return body


def hand_box(name):
    tail, _, disc_r, disc_at, bar, _ = HANDS[name]
    w = 2 * (disc_r + 4)
    top = disc_at + disc_r + 4
    return g_C - w // 2, g_C - top, w, top + tail + 4


g_C = 225  # the face centre; the same as the generator's C


def hand_svg(name, part, ink="#fff", dot="#fff", ambient=False, grey="#8c8c8c"):
    """A hand pointing at 12 in its own box: part "body" (the ink), "dot" (the candy) or "all"."""
    tail, bar_end, disc_r, disc_at, bar, dot_r = HANDS[name]
    out = []
    if part in ("body", "all"):
        if ambient:
            out.append('<path d="M %d %d L %d %d" stroke="%s" stroke-width="%.1f" stroke-linecap="round" fill="none"/>'
                       % (g_C, g_C + tail, g_C, g_C - bar_end, grey, bar))
            out.append('<path d="M %d %d L %d %d" stroke="#000" stroke-width="%.1f" stroke-linecap="round" fill="none"/>'
                       % (g_C, g_C + tail, g_C, g_C - bar_end, bar - 4))
            out.append('<circle cx="%d" cy="%d" r="%.1f" fill="#000" stroke="%s" stroke-width="2"/>' % (g_C, g_C - disc_at, disc_r - 1, grey))
        else:
            out.append('<path d="M %d %d L %d %d" stroke="%s" stroke-width="%.1f" stroke-linecap="round" fill="none"/>'
                       % (g_C, g_C + tail, g_C, g_C - bar_end, ink, bar))
            out.append('<circle cx="%d" cy="%d" r="%.1f" fill="%s"/>' % (g_C, g_C - disc_at, disc_r, ink))
    if part in ("dot", "all") and not ambient:
        out.append('<circle cx="%d" cy="%d" r="%.1f" fill="%s"/>' % (g_C, g_C - disc_at, dot_r, dot))
    x, y, w, h = hand_box(name)
    return ('<svg xmlns="http://www.w3.org/2000/svg" viewBox="%d %d %d %d" width="%d" height="%d">%s</svg>'
            % (x, y, w, h, w, h, "".join(out)))


def second_box():
    tail, tip = SECOND
    return g_C - 8, g_C - tip - 4, 16, tip + tail + 12


def second_svg(colour="#fff"):
    tail, tip = SECOND
    x, y, w, h = second_box()
    body = ('<path d="M %d %d L %d %d" stroke="%s" stroke-width="3" stroke-linecap="round"/>'
            '<circle cx="%d" cy="%d" r="6" fill="%s"/>' % (g_C, g_C + tail, g_C, g_C - tip, colour, g_C, g_C + tail, colour))
    return ('<svg xmlns="http://www.w3.org/2000/svg" viewBox="%d %d %d %d" width="%d" height="%d">%s</svg>' % (x, y, w, h, w, h, body))


def turning(kind, res, box, tint=None):
    x, y, w, h = box
    return ('<AnalogClock x="0" y="0" width="450" height="450"><%sHand resource="%s"%s x="%d" y="%d" width="%d" height="%d" '
            'pivotX="0.5" pivotY="%.4f" /></AnalogClock>' % (kind, res, ' tintColor="%s"' % tint if tint else "", x, y, w, h, (g_C - y) / h))


def second_colour(g, i):
    """The second hand in the candy where it stands out from the colour, else in the ink."""
    candy = g.CANDY[i]
    return candy if g.contrast(candy, g.COLOURS[i]) >= 1.8 else g.ink_on(g.COLOURS[i])


def assets(g):
    g.save_svg(g.svg450(numerals_svg(g)), "roman_numerals", px=NUMERALS_PX)
    g.save_svg(g.svg450(numerals_svg(g, g.GREY, 2.6, 1.8, dots=False)), "amb_roman_numerals", px=NUMERALS_PX)
    for name in HANDS:
        box = hand_box(name)
        for part in ("body", "dot"):
            g.save_svg(hand_svg(name, part), "roman_%s_%s" % (name, part), size=box[2:])
        g.save_svg(hand_svg(name, "all", ambient=True, grey=g.GREY), "amb_roman_%s" % name, size=box[2:])
    g.save_svg(second_svg(), "roman_second", size=second_box()[2:])


def awake(g):
    def option(i):
        ink = g.solid(g.ink_on(g.COLOURS[i]))
        candy = g.candy(i)
        hand = lambda kind, name: (turning(kind, "roman_%s_body" % name, hand_box(name), ink)
                                   + turning(kind, "roman_%s_dot" % name, hand_box(name), candy))
        return (g.bg(g.argb(i)) + g.img("roman_numerals", tint=ink) + hand("Hour", "hour") + hand("Minute", "min")
                + turning("Second", "roman_second", second_box(), g.solid(second_colour(g, i)))
                + '<PartDraw x="%d" y="%d" width="28" height="28"><Ellipse x="0" y="0" width="28" height="28"><Fill color="%s" /></Ellipse>'
                  '<Ellipse x="8" y="8" width="12" height="12"><Fill color="%s" /></Ellipse></PartDraw>' % (g_C - 14, g_C - 14, ink, candy))
    return "\n".join([g.by_colour(option, 20), g.LAUNCH])


def ambient(g):
    return "\n".join([
        g.img("amb_roman_numerals"),
        turning("Hour", "amb_roman_hour", hand_box("hour")),
        turning("Minute", "amb_roman_min", hand_box("min")),
        '<PartDraw x="%d" y="%d" width="18" height="18"><Ellipse x="0" y="0" width="18" height="18"><Fill color="#ff000000" />'
        '<Stroke color="%s" thickness="2" /></Ellipse></PartDraw>' % (g_C - 9, g_C - 9, g.solid(g.GREY)),
    ])


def scene_svg(g, i, hour=10, minute=10, second=32):
    """The face at a time, as one picture: for the app's chooser."""
    ink, candy = g.ink_on(g.COLOURS[i]), g.CANDY[i]

    def placed(svg, box, angle):
        x, y, w, h = box
        inner = svg.split(">", 1)[1].rsplit("</svg>", 1)[0]
        return '<g transform="rotate(%.2f %d %d)">%s</g>' % (angle, g_C, g_C, inner)
    body = '<rect width="450" height="450" fill="%s"/>' % g.COLOURS[i] + numerals_svg(g, ink)
    body += placed(hand_svg("hour", "all", ink, candy), hand_box("hour"), (hour % 12 + minute / 60) * 30)
    body += placed(hand_svg("min", "all", ink, candy), hand_box("min"), minute * 6)
    body += placed(second_svg(second_colour(g, i)), second_box(), second * 6)
    body += '<circle cx="%d" cy="%d" r="14" fill="%s"/><circle cx="%d" cy="%d" r="6" fill="%s"/>' % (g_C, g_C, ink, g_C, g_C, candy)
    return g.svg450(body)


def previews(g):
    faces = os.path.join(g.ROOT, "app/src/main/assets/faces")
    for i in g.COLOURS:
        with tempfile.TemporaryDirectory() as tmp:
            src, png = os.path.join(tmp, "a.svg"), os.path.join(tmp, "a.png")
            open(src, "w").write(scene_svg(g, i))
            g.run("rsvg-convert", "-w", "320", "-h", "320", "-o", png, src)
            g.run("magick", png, "-define", "webp:method=6", "-quality", "90", os.path.join(faces, "roman_%d.webp" % i))
            if i == 0:
                g.run("magick", png, "-resize", "200x200", "(", "-size", "200x200", "xc:black", "-fill", "white", "-draw",
                      "circle 99.5,99.5 99.5,0", ")", "-compose", "multiply", "-composite", "-define", "webp:method=6",
                      "-quality", "90", os.path.join(g.DRAW, "icon_roman.webp"))
