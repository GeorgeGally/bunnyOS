"""The Dot face: a flat disc in the system colour with a raised rim, one thick rounded white bar from the middle for the
minutes and one solid dot near the rim for the hour. Nothing else: no numerals, no ticks, no seconds.

The captain's reference is a grey wall clock with a red dot. Here the disc is the system colour, shaded by one untinted
layer of light and shadow (the raised rim, the soft fall of light across the disc), so every colour gets the same
relief. The bar is white with a soft shadow under it, and turns to the colour's own ink where white would not show; the
dot is the Friend's candy where it stands out from the colour, else the ink.

Everything takes the generator module, g, for its helpers: tools/generate-watchface-styles.py calls assets, awake,
ambient and previews.
"""
import os
import tempfile

C = 225
BAR_END, BAR_W = 116, 30           # the minute bar: from the middle to here, this wide, round at both ends (it stops short of the dot)
DOT_AT, DOT_R = 166, 21            # the hour dot: its centre's distance from the middle, and its radius
RIM_IN, RIM_OUT = 199, 224         # the raised rim round the disc
BAR_BOX = (C - 30, C - BAR_END - 30, 60, BAR_END + 62)      # the bar and its shadow, pivot in the middle
DOT_BOX = (C - 32, C - DOT_AT - 32, 64, DOT_AT + 34)         # the dot, pivot in the middle


def shade_svg():
    """Light and shadow only (white and black at low opacity), laid over the system colour."""
    return ('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 450 450"><defs>'
            '<radialGradient id="disc" cx=".36" cy=".32" r=".8">'
            '<stop offset="0" stop-color="#fff" stop-opacity=".14"/><stop offset=".55" stop-color="#fff" stop-opacity="0"/>'
            '<stop offset="1" stop-color="#000" stop-opacity=".16"/></radialGradient>'
            '<linearGradient id="rim" x1=".15" y1=".1" x2=".85" y2=".9">'
            '<stop offset="0" stop-color="#fff" stop-opacity=".42"/><stop offset=".5" stop-color="#fff" stop-opacity=".06"/>'
            '<stop offset="1" stop-color="#000" stop-opacity=".30"/></linearGradient>'
            '<linearGradient id="lip" x1=".15" y1=".1" x2=".85" y2=".9">'
            '<stop offset="0" stop-color="#000" stop-opacity=".26"/><stop offset="1" stop-color="#fff" stop-opacity=".22"/></linearGradient>'
            '<filter id="soft" x="-10%%" y="-10%%" width="120%%" height="120%%"><feGaussianBlur stdDeviation="3"/></filter>'
            '</defs>'
            '<circle cx="%d" cy="%d" r="%d" fill="url(#disc)"/>'
            # the rim stands up from the disc: lit on the side the light comes from, in shadow on the other
            '<circle cx="%d" cy="%d" r="%.1f" fill="none" stroke="url(#rim)" stroke-width="%d"/>'
            # where the rim meets the disc: a soft shadow line on the lit side, a glint on the far side
            '<circle cx="%d" cy="%d" r="%d" fill="none" stroke="url(#lip)" stroke-width="4" filter="url(#soft)"/>'
            '<circle cx="%d" cy="%d" r="%d" fill="none" stroke="#000" stroke-opacity=".18" stroke-width="2"/>'
            '</svg>' % (C, C, RIM_IN, C, C, (RIM_IN + RIM_OUT) / 2, RIM_OUT - RIM_IN, C, C, RIM_IN - 2, C, C, RIM_OUT))


def in_box(box, body, defs=""):
    x, y, w, h = box
    return ('<svg xmlns="http://www.w3.org/2000/svg" viewBox="%d %d %d %d" width="%d" height="%d"><defs>%s</defs>%s</svg>'
            % (x, y, w, h, w, h, defs, body))


def bar(colour="#fff", width=BAR_W, outline=None):
    if outline:
        return ('<path d="M %d %d L %d %d" stroke="%s" stroke-width="%d" stroke-linecap="round"/>'
                '<path d="M %d %d L %d %d" stroke="#000" stroke-width="%d" stroke-linecap="round"/>'
                % (C, C, C, C - BAR_END, outline, width, C, C, C, C - BAR_END, width - 4))
    return '<path d="M %d %d L %d %d" stroke="%s" stroke-width="%d" stroke-linecap="round"/>' % (C, C, C, C - BAR_END, colour, width)


def bar_shadow():
    """The bar's shadow on the disc: soft, a little below it (it turns with the bar)."""
    return in_box(BAR_BOX, '<g filter="url(#b)" transform="translate(0 5)">%s</g>' % bar("#000"),
                  '<filter id="b" x="-50%" y="-20%" width="200%" height="140%"><feGaussianBlur stdDeviation="5"/></filter>')


def dot(colour="#fff", outline=None):
    if outline:
        return '<circle cx="%d" cy="%d" r="%d" fill="#000" stroke="%s" stroke-width="2.4"/>' % (C, C - DOT_AT, DOT_R - 1, outline)
    return '<circle cx="%d" cy="%d" r="%d" fill="%s"/>' % (C, C - DOT_AT, DOT_R, colour)


def bar_colour(g, i):
    """White as in the reference, or the colour's own ink where white would not show on it."""
    return "#ffffff" if g.contrast("#ffffff", g.COLOURS[i]) >= 1.5 else g.ink_on(g.COLOURS[i])


def dot_colour(g, i):
    candy = g.CANDY[i]
    return candy if g.contrast(candy, g.COLOURS[i]) >= 1.8 else g.ink_on(g.COLOURS[i])


def turning(kind, res, box, tint=None):
    x, y, w, h = box
    return ('<AnalogClock x="0" y="0" width="450" height="450"><%sHand resource="%s"%s x="%d" y="%d" width="%d" height="%d" '
            'pivotX="0.5" pivotY="%.4f" /></AnalogClock>' % (kind, res, ' tintColor="%s"' % tint if tint else "", x, y, w, h, (C - y) / h))


def assets(g):
    g.save_svg(shade_svg(), "dot_shade")
    g.save_svg(bar_shadow(), "dot_bar_shadow", size=BAR_BOX[2:])
    g.save_svg(in_box(BAR_BOX, bar()), "dot_bar", size=BAR_BOX[2:])
    g.save_svg(in_box(DOT_BOX, dot()), "dot_dot", size=DOT_BOX[2:])
    g.save_svg(in_box(BAR_BOX, bar(width=BAR_W - 8, outline=g.GREY)), "amb_dot_bar", size=BAR_BOX[2:])
    g.save_svg(in_box(DOT_BOX, dot(outline=g.GREY)), "amb_dot_dot", size=DOT_BOX[2:])


def awake(g):
    def option(i):
        return (g.bg(g.argb(i)) + g.img("dot_shade")
                + turning("Hour", "dot_dot", DOT_BOX, g.solid(dot_colour(g, i)))
                + turning("Minute", "dot_bar_shadow", BAR_BOX)
                + turning("Minute", "dot_bar", BAR_BOX, g.solid(bar_colour(g, i))))
    return "\n".join([g.by_colour(option, 20), g.LAUNCH])


def ambient(g):
    """Asleep: the bar and the dot in thin outline, nothing else lit."""
    return "\n".join([turning("Hour", "amb_dot_dot", DOT_BOX), turning("Minute", "amb_dot_bar", BAR_BOX)])


def scene_svg(g, i, hour=10, minute=10):
    """The face at a time, as one picture: for the app's chooser."""
    shade = shade_svg().split(">", 1)[1].rsplit("</svg>", 1)[0]
    shadow = bar_shadow()
    shadow_defs = shadow.split("<defs>", 1)[1].split("</defs>", 1)[0]
    shadow_body = shadow.split("</defs>", 1)[1].rsplit("</svg>", 1)[0]
    body = '<rect width="450" height="450" fill="%s"/>' % g.COLOURS[i] + shade
    body += '<g transform="rotate(%.2f %d %d)">%s</g>' % ((hour % 12 + minute / 60) * 30, C, C, dot(dot_colour(g, i)))
    body += '<defs>%s</defs><g transform="rotate(%.2f %d %d)">%s</g>' % (shadow_defs, minute * 6, C, C, shadow_body)
    body += '<g transform="rotate(%.2f %d %d)">%s</g>' % (minute * 6, C, C, bar(bar_colour(g, i)))
    return '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 450 450">%s</svg>' % body


def previews(g, name="dot", scene=scene_svg, icon=None):
    faces = os.path.join(g.ROOT, "app/src/main/assets/faces")
    for i in g.COLOURS:
        with tempfile.TemporaryDirectory() as tmp:
            src, png = os.path.join(tmp, "a.svg"), os.path.join(tmp, "a.png")
            open(src, "w").write(scene(g, i))
            g.run("rsvg-convert", "-w", "320", "-h", "320", "-o", png, src)
            g.run("magick", png, "-define", "webp:method=6", "-quality", "90", os.path.join(faces, "%s_%d.webp" % (name, i)))
            if i == 0:
                g.run("magick", png, "-resize", "200x200", "(", "-size", "200x200", "xc:black", "-fill", "white", "-draw",
                      "circle 99.5,99.5 99.5,0", ")", "-compose", "multiply", "-composite", "-define", "webp:method=6",
                      "-quality", "90", os.path.join(g.DRAW, "icon_%s.webp" % (icon or name)))
