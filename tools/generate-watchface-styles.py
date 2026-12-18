#!/usr/bin/env python3
"""Generate the extra watch face styles (Hands, Big digits, Night) for the Watch Face Format face in watchface/.

Artwork is plain code: SVG shapes rendered with rsvg-convert and packed as lossless WebP with ImageMagick, drawn at
600 px for the 450-unit face so it stays crisp on a 384 px Pixel Watch 2. The Friend's head for the Hands face is
cropped from the Friend stills the app already exports (f_bunny_<colour>_a/_s), so it is the same character.

The script writes the image layers into watchface/src/main/res/drawable-nodpi and rewrites the blocks of
watchface/src/main/res/raw/watchface.xml that sit between "<!-- styles:NAME begin -->" and "<!-- styles:NAME end -->".

Usage: tools/generate-watchface-styles.py        (needs rsvg-convert and magick on the PATH)
"""
import math
import os
import re
import subprocess
import sys
import tempfile

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
RES = os.path.join(ROOT, "watchface/src/main/res")
DRAW = os.path.join(RES, "drawable-nodpi")
XML = os.path.join(RES, "raw/watchface.xml")

PX = 600          # render size of a 450-unit layer
C = 225           # centre of the face, in face units
INK = "#241c2c"   # cartoon outline
CREAM = "#f4efe6"
GREY = "#8c8c8c"  # ambient lines

# Every system colour of the app (Accent.choices), in the face's own picker order (same as FaceColours in the app).
# Coral and Slate are no longer offered by the app; they stay so the numbers of the others, and saved picks, hold.
COLOURS = ["#ff5a1f", "#86e8cd", "#ff9ebf", "#85ceff", "#c3a3fa", "#ffd36c", "#2fae5b", "#2e7de6", "#8e5be8", "#ffb388",
           "#be896e", "#ff5946", "#ffdbad", "#749bbb"]
ANIMALS = ["bunny", "hopper", "cat", "bear", "wolf", "cub", "calico", "pear", "sprout", "fox"]


def dim(hexcolour, k):
    r, g, b = (int(hexcolour[i:i + 2], 16) for i in (1, 3, 5))
    return "#%02x%02x%02x" % (round(r * k), round(g * k), round(b * k))


def argb(i, k=1.0):
    """System colour i as an opaque face colour, darkened to k."""
    return "#ff" + dim(COLOURS[i], k)[1:]


def run(*cmd):
    subprocess.run(cmd, check=True)


def save_svg(svg, name, px=PX):
    """Render an SVG string to lossless WebP res/drawable-nodpi/<name>.webp."""
    with tempfile.TemporaryDirectory() as tmp:
        src = os.path.join(tmp, "a.svg")
        png = os.path.join(tmp, "a.png")
        with open(src, "w") as f:
            f.write(svg)
        run("rsvg-convert", "-w", str(px), "-h", str(px), "-o", png, src)
        run("magick", png, "-define", "webp:lossless=true", "-define", "webp:method=6",
            os.path.join(DRAW, name + ".webp"))


def svg450(body, defs=""):
    return ('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 450 450"><defs>%s</defs>%s</svg>' % (defs, body))


# ---------------------------------------------------------------------------------------------------------------
# The glove. Drawn once in a local frame with the palm centre at (0,0) and the pointing finger up (-y); every piece
# is a plain shape, drawn first as one fat outline pass and then as the fill pass, so the outline is the union.
# ---------------------------------------------------------------------------------------------------------------
GLOVE_TIP = 54  # distance from the palm centre to the fingertip, local units
GLOVE_SHIFT = 9  # the glove sits this far right of the arm's axis, so the finger is nearly on the line
GLOVE_SHAPES = [
    '<ellipse cx="29" cy="12" rx="8.5" ry="14" transform="rotate(-18 29 12)"/>',        # thumb, tucked along the side
    '<rect x="-26" y="-54" width="17.5" height="76" rx="8.75"/>',                        # pointing finger
    '<rect x="-9.5" y="-16" width="18.5" height="38" rx="9"/>',                          # curled finger
    '<rect x="8.5" y="-14" width="18" height="36" rx="9"/>',                             # curled finger
    '<rect x="-26" y="-4" width="52" height="30" rx="14"/>',                             # palm
]
GLOVE_CREASES = [
    "M -9 -9 L -9 4",                                              # finger to curled finger
    "M 8.7 -8 L 8.7 4",                                            # curled finger to curled finger
    "M -25 -2 Q -17.5 3 -10 -2",                                   # knuckle of the pointing finger
    "M -8 8 Q 0 13.5 8 8", "M 10 8 Q 18 13 25 8",                  # the curled fingers fold
    "M 21 6 Q 25 14 22 22",                                        # thumb edge
]


def sleeve_svg(tip, glove_scale, arm_w):
    """The plain arm beneath a hand, white so the face can tint it; a little wide, to reach under the outline."""
    return svg450('<line x1="%d" y1="%.1f" x2="%d" y2="%.1f" stroke="#fff" stroke-width="%.1f" stroke-linecap="round"/>'
                  % (C, C - 28, C, C - (tip - GLOVE_TIP * glove_scale), arm_w + 2))


def hand_svg(tip, glove_scale, arm_w, cuff_w, ambient=False):
    """One hand pointing at 12, pivot at the face centre. tip is the fingertip distance from the pivot.
    The awake arm is left open: sleeve_svg shows through it in the system colour."""
    s = glove_scale
    d = tip - GLOVE_TIP * s                       # palm centre distance from the pivot
    edge = 3.0                                    # outline thickness, face units
    line = INK if not ambient else GREY
    fill = "url(#glove)" if not ambient else "#000"
    esw = 2 * edge / s
    outline = "".join(GLOVE_SHAPES).replace("/>", ' stroke-linejoin="round"/>')
    body = []
    # arm: dark tube first, then the sleeve (a hole when awake) with a soft highlight
    y0, y1 = C - 28, C - d
    body.append('<line x1="%d" y1="%.1f" x2="%d" y2="%.1f" stroke="%s" stroke-width="%.1f" stroke-linecap="round"%s/>'
                % (C, y0, C, y1, line, arm_w + 2 * edge, "" if ambient else ' mask="url(#sleeve)"'))
    inner = '<line x1="%d" y1="%.1f" x2="%d" y2="%.1f" stroke="#000" stroke-width="%.1f" stroke-linecap="round"/>' % (C, y0, C, y1, arm_w)
    if ambient:
        body.append(inner)
    else:
        body.append('<line x1="%.1f" y1="%.1f" x2="%.1f" y2="%.1f" stroke="#fff" stroke-opacity=".28" '
                    'stroke-width="%.1f" stroke-linecap="round"/>' % (C - arm_w * .2, y0 - 6, C - arm_w * .2, y1 + 6, arm_w * .22))
    # cuff at the centre: a white rolled band
    cuff_h = 22
    cy = C - 34
    body.append('<rect x="%.1f" y="%.1f" width="%.1f" height="%d" rx="9" fill="%s" stroke="%s" stroke-width="%.1f"/>'
                % (C - cuff_w / 2, cy, cuff_w, cuff_h, "#f8f6f3" if not ambient else "#000", line, edge))
    # glove: outline pass (fat stroke in the ink colour), then fills, then creases
    g = ['<g transform="translate(%.2f %.2f) scale(%.3f)">' % (C + GLOVE_SHIFT * s, C - d, s)]
    g.append('<g fill="%s" stroke="%s" stroke-width="%.2f" stroke-linejoin="round">%s</g>' % (line, line, esw, "".join(GLOVE_SHAPES)))
    g.append('<g fill="%s">%s</g>' % (fill, "".join(GLOVE_SHAPES)))
    g.append('<g fill="none" stroke="%s" stroke-width="%.2f" stroke-linecap="round">%s</g>' % (
        line, (2.3 if not ambient else 1.6) / s, "".join('<path d="%s"/>' % p for p in GLOVE_CREASES)))
    g.append("</g>")
    body.extend(g)
    # the gradient is in glove-local units: userSpaceOnUse resolves inside the transformed group that uses it
    defs = ('<linearGradient id="glove" gradientUnits="userSpaceOnUse" x1="-34" y1="-56" x2="36" y2="28">'
            '<stop offset="0" stop-color="#ffffff"/><stop offset=".5" stop-color="#fbfaf8"/>'
            '<stop offset="1" stop-color="#d9d3e7"/></linearGradient>'
            '<mask id="sleeve" maskUnits="userSpaceOnUse" x="0" y="0" width="450" height="450">'
            '<rect width="450" height="450" fill="#fff"/>%s</mask>' % inner)
    return svg450("".join(body), defs)


def second_svg():
    body = ('<line x1="%d" y1="%d" x2="%d" y2="%d" stroke="%s" stroke-width="2.6" stroke-linecap="round"/>'
            '<circle cx="%d" cy="%d" r="4.5" fill="%s"/>' % (C, C + 36, C, C - 206, CREAM, C, C + 36, CREAM))
    return svg450(body)


def dial_svg():
    marks = []
    for h in range(12):
        a = h * math.pi / 6
        big = h % 3 == 0
        r0, r1 = (181, 208) if big else (192, 208)
        marks.append('<line x1="%.2f" y1="%.2f" x2="%.2f" y2="%.2f" stroke="%s" stroke-width="%d" stroke-linecap="round"/>' % (
            C + r0 * math.sin(a), C - r0 * math.cos(a), C + r1 * math.sin(a), C - r1 * math.cos(a), CREAM, 7 if big else 5))
    defs = ('<radialGradient id="bg" cx=".5" cy=".4" r=".75"><stop offset="0" stop-color="#312b3c"/>'
            '<stop offset="1" stop-color="#121016"/></radialGradient>')
    return svg450('<rect width="450" height="450" fill="url(#bg)"/>' + "".join(marks), defs)


def ambient_back_svg():
    """Ambient dial: twelve faint dots and the Friend's head as a thin outline, asleep."""
    dots = []
    for h in range(12):
        a = h * math.pi / 6
        dots.append('<circle cx="%.2f" cy="%.2f" r="%.1f" fill="%s"/>' % (
            C + 204 * math.sin(a), C - 204 * math.cos(a), 3.2 if h % 3 == 0 else 2.2, GREY))
    # head in the same box as the awake crop: 158 x 151 at (146, 50), source box 150 x 144
    k = 1.05
    def X(x): return 146 + x * k
    def Y(y): return 50 + y * k
    st = 'fill="none" stroke="%s" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"' % GREY
    head = [
        '<path d="M %.1f %.1f C %.1f %.1f %.1f %.1f %.1f %.1f C %.1f %.1f %.1f %.1f %.1f %.1f" %s/>' % (
            X(13), Y(112), X(2), Y(60), X(36), Y(40), X(75), Y(40), X(114), Y(40), X(148), Y(60), X(137), Y(112), st),
        '<path d="M %.1f %.1f C %.1f %.1f %.1f %.1f %.1f %.1f" %s/>' % (X(13), Y(112), X(30), Y(138), X(120), Y(138), X(137), Y(112), st),
        '<path d="M %.1f %.1f C %.1f %.1f %.1f %.1f %.1f %.1f C %.1f %.1f %.1f %.1f %.1f %.1f" %s/>' % (
            X(35), Y(46), X(24), Y(20), X(36), Y(2), X(46), Y(8), X(56), Y(14), X(58), Y(36), X(60), Y(42), st),
        '<path d="M %.1f %.1f C %.1f %.1f %.1f %.1f %.1f %.1f C %.1f %.1f %.1f %.1f %.1f %.1f" %s/>' % (
            X(115), Y(46), X(126), Y(20), X(114), Y(2), X(104), Y(8), X(94), Y(14), X(92), Y(36), X(90), Y(42), st),
        # closed eyes and a tiny nose
        '<path d="M %.1f %.1f Q %.1f %.1f %.1f %.1f" %s/>' % (X(38), Y(86), X(46), Y(92), X(54), Y(86), st),
        '<path d="M %.1f %.1f Q %.1f %.1f %.1f %.1f" %s/>' % (X(96), Y(86), X(104), Y(92), X(112), Y(86), st),
        '<circle cx="%.1f" cy="%.1f" r="2.4" fill="%s"/>' % (X(75), Y(98), GREY),
    ]
    return svg450("".join(dots) + "".join(head))


def ambient_pivot_svg():
    return svg450('<circle cx="%d" cy="%d" r="9" fill="#000" stroke="%s" stroke-width="2.2"/>' % (C, C, GREY))


def moon_svg(colour, ambient=False):
    """A small crescent at the top of the Night face, centred at (225, 84)."""
    d = "M 236 62 A 24 24 0 1 0 236 106 A 19 19 0 1 1 236 62 Z"
    if ambient:
        body = '<path d="%s" fill="none" stroke="%s" stroke-width="2.2" stroke-linejoin="round"/>' % (d, GREY)
    else:
        body = '<path d="%s" fill="%s"/>' % (d, colour)
    return svg450(body)


# ---------------------------------------------------------------------------------------------------------------
# The Friend's head for the Hands face, cropped from the app's own Friend stills.
# ---------------------------------------------------------------------------------------------------------------
HEAD_BOX = "150x144+53+14"   # in the 256 px still: hood, ears and face, down to the chin
HEAD_SIZE = (158, 151)       # drawn size in face units
HEAD_POS = (146, 50)


def head_crops():
    for i in range(len(COLOURS)):
        for kind in ("a", "s"):
            src = os.path.join(DRAW, "f_bunny_%d_%s.webp" % (i, kind))
            dst = os.path.join(DRAW, "hhead_%d_%s.webp" % (i, kind))
            with tempfile.TemporaryDirectory() as tmp:
                head = os.path.join(tmp, "h.png")
                run("magick", src, "-crop", HEAD_BOX, "+repage", head)
                # fade the last few rows, where the hood meets the body, so nothing ends in a hard edge;
                # multiply the alpha channel by a vertical ramp
                ramp = os.path.join(tmp, "ramp.png")
                run("magick", "-size", "150x144", "xc:white", "(", "-size", "150x7", "gradient:white-black", ")",
                    "-geometry", "+0+137", "-composite", ramp)
                alpha = os.path.join(tmp, "alpha.png")
                run("magick", head, "-alpha", "extract", ramp, "-compose", "multiply", "-composite", alpha)
                run("magick", head, "-alpha", "off", alpha, "-compose", "copy_opacity", "-composite",
                    "-define", "webp:method=6", "-quality", "88", dst)


# ---------------------------------------------------------------------------------------------------------------
# XML
# ---------------------------------------------------------------------------------------------------------------
LAUNCH = '<Group name="open_app" x="0" y="0" width="450" height="450"><Launch target="com.bunnyos/com.bunnyos.MainActivity" /></Group>'
BLINK = '(([SECOND] % 5) * 1000 + [SECOND_MILLISECOND]) < 160'


def img(res, x=0, y=0, w=450, h=450):
    return '<PartImage x="%d" y="%d" width="%d" height="%d"><Image resource="%s" /></PartImage>' % (x, y, w, h, res)


def analog(hand, res, tint=None):
    """One turning layer: hand is Hour, Minute or Second."""
    return ('<AnalogClock x="0" y="0" width="450" height="450"><%sHand resource="%s"%s x="0" y="0" width="450" height="450" '
            'pivotX="0.5" pivotY="0.5" /></AnalogClock>' % (hand, res, ' tintColor="%s"' % tint if tint else ""))


def by_colour(fn, indent=0):
    """A colour ListConfiguration with one option per system colour; fn(i) returns that option's content.
    tools/generate-face-choice.py turns it into the app's colour inside the app-choice slot."""
    pad = " " * indent
    out = [pad + '<ListConfiguration id="colour">']
    for i in range(len(COLOURS)):
        out.append(pad + '    <ListOption id="c%d">' % i)
        out.append(pad + "        " + fn(i))
        out.append(pad + "    </ListOption>")
    out.append(pad + "</ListConfiguration>")
    return "\n".join(out)


def hands_awake():
    def option(i):
        hx, hy = HEAD_POS
        w, h = HEAD_SIZE
        return (
            '<Group name="hands_friend" x="%d" y="%d" width="%d" height="%d">'
            '<Transform target="y" value="%d + 2 * sin((([SECOND] %% 4) * 1000 + [SECOND_MILLISECOND]) * 0.0015708)" />'
            '<Condition><Expressions><Expression name="blink"><![CDATA[%s]]></Expression></Expressions>'
            '<Compare expression="blink">%s</Compare><Default>%s</Default></Condition></Group>'
            '%s'
            '<PartDraw x="%d" y="%d" width="30" height="30">'
            '<Ellipse x="0" y="0" width="30" height="30"><Fill color="%s" /><Stroke color="%s" thickness="3" cap="ROUND" /></Ellipse>'
            '<Ellipse x="10" y="10" width="10" height="10"><Fill color="#fff4efe6" /></Ellipse></PartDraw>'
            % (hx, hy, w, h, hy, BLINK, img("hhead_%d_s" % i, 0, 0, w, h), img("hhead_%d_a" % i, 0, 0, w, h),
               analog("Hour", "hands_hour_arm", argb(i)) + analog("Hour", "hands_hour")
               + analog("Minute", "hands_min_arm", argb(i)) + analog("Minute", "hands_min"),
               C - 15, C - 15, argb(i), "#ff241c2c"))
    seconds = ('<AnalogClock x="0" y="0" width="450" height="450">'
               '<SecondHand resource="hands_second" x="0" y="0" width="450" height="450" pivotX="0.5" pivotY="0.5" />'
               '</AnalogClock>')
    return "\n".join([
        img("hands_dial"),
        by_colour(option, 20),
        seconds,
        LAUNCH,
    ])


def hands_ambient():
    return "\n".join([
        img("amb_hands_back"),
        '<AnalogClock x="0" y="0" width="450" height="450">'
        '<HourHand resource="amb_hands_hour" x="0" y="0" width="450" height="450" pivotX="0.5" pivotY="0.5" />'
        '<MinuteHand resource="amb_hands_min" x="0" y="0" width="450" height="450" pivotX="0.5" pivotY="0.5" />'
        '</AnalogClock>',
        img("amb_hands_pivot"),
    ])


def big_awake():
    def minutes(i):
        return ('<DigitalClock x="0" y="190" width="450" height="190">'
                '<TimeText format="mm" align="CENTER" x="0" y="0" width="450" height="190">'
                '<Font family="SYNC_TO_DEVICE" size="190" weight="BOLD" color="#ff%s" /></TimeText></DigitalClock>' % COLOURS[i][1:])
    return "\n".join([
        '<PartText x="100" y="34" width="250" height="40"><Text align="CENTER">'
        '<Font family="SYNC_TO_DEVICE" size="30" weight="BOLD" color="#ffb9b1a8">'
        '<Template>%s %d<Parameter expression="[DAY_OF_WEEK_S]" /><Parameter expression="[DAY]" /></Template></Font></Text></PartText>',
        '<DigitalClock x="0" y="58" width="450" height="190">'
        '<TimeText format="h" hourFormat="12" align="CENTER" x="0" y="0" width="450" height="190">'
        '<Font family="SYNC_TO_DEVICE" size="190" weight="BOLD" color="#fff4efe6" /></TimeText></DigitalClock>',
        by_colour(minutes, 0),
        '<PartText x="100" y="392" width="250" height="36"><Text align="CENTER">'
        '<Font family="SYNC_TO_DEVICE" size="26" weight="BOLD" color="#ffb9b1a8">'
        '<Template>%d steps<Parameter expression="[STEP_COUNT]" /></Template></Font></Text></PartText>',
        LAUNCH,
    ])


def big_ambient():
    grey = "#ff8a8a8a"
    return "\n".join([
        '<PartText x="100" y="40" width="250" height="34"><Text align="CENTER">'
        '<Font family="SYNC_TO_DEVICE" size="26" color="%s">'
        '<Template>%%s %%d<Parameter expression="[DAY_OF_WEEK_S]" /><Parameter expression="[DAY]" /></Template></Font></Text></PartText>' % grey,
        '<DigitalClock x="0" y="78" width="450" height="133">'
        '<TimeText format="h" hourFormat="12" align="CENTER" x="0" y="0" width="450" height="133"><BitmapFont family="line" size="133" /></TimeText></DigitalClock>',
        '<DigitalClock x="0" y="214" width="450" height="133">'
        '<TimeText format="mm" align="CENTER" x="0" y="0" width="450" height="133"><BitmapFont family="line" size="133" /></TimeText></DigitalClock>',
        '<PartText x="100" y="368" width="250" height="34"><Text align="CENTER">'
        '<Font family="SYNC_TO_DEVICE" size="24" color="%s">'
        '<Template>%%d steps<Parameter expression="[STEP_COUNT]" /></Template></Font></Text></PartText>' % grey,
    ])


NIGHT_K = 0.72


def night_awake():
    def time(i):
        return ('<DigitalClock x="0" y="140" width="450" height="130">'
                '<TimeText format="h:mm" hourFormat="12" align="CENTER" x="0" y="0" width="450" height="130">'
                '<Font family="SYNC_TO_DEVICE" size="110" weight="BOLD" color="#ff%s" /></TimeText></DigitalClock>'
                % dim(COLOURS[i], NIGHT_K)[1:])
    return "\n".join([
        img("night_moon"),
        by_colour(time, 0),
        '<PartText x="100" y="272" width="250" height="40"><Text align="CENTER">'
        '<Font family="SYNC_TO_DEVICE" size="28" color="#ff6f685f">'
        '<Template>%s %d<Parameter expression="[DAY_OF_WEEK_S]" /><Parameter expression="[DAY]" /></Template></Font></Text></PartText>',
        LAUNCH,
    ])


def night_ambient():
    return "\n".join([
        img("amb_night_moon"),
        '<DigitalClock x="0" y="150" width="450" height="84">'
        '<TimeText format="h:mm" hourFormat="12" align="CENTER" x="0" y="0" width="450" height="84"><BitmapFont family="line" size="84" /></TimeText></DigitalClock>',
    ])



# ---------------------------------------------------------------------------------------------------------------
# Block faces: a 5x7 pixel font built from rounded squares (solid for the awake faces, hollow outline for ambient).
# ---------------------------------------------------------------------------------------------------------------
GLYPHS = {
    "0": ["01110", "10001", "10011", "10101", "11001", "10001", "01110"],
    "1": ["00100", "01100", "00100", "00100", "00100", "00100", "01110"],
    "2": ["01110", "10001", "00001", "00010", "00100", "01000", "11111"],
    "3": ["11110", "00001", "00001", "01110", "00001", "00001", "11110"],
    "4": ["00010", "00110", "01010", "10010", "11111", "00010", "00010"],
    "5": ["11111", "10000", "11110", "00001", "00001", "10001", "01110"],
    "6": ["00110", "01000", "10000", "11110", "10001", "10001", "01110"],
    "7": ["11111", "00001", "00010", "00100", "01000", "01000", "01000"],
    "8": ["01110", "10001", "10001", "01110", "10001", "10001", "01110"],
    "9": ["01110", "10001", "10001", "01111", "00001", "00010", "01100"],
    "colon": ["0", "0", "1", "0", "1", "0", "0"],
    "dot": ["0", "0", "0", "0", "0", "0", "1"],
    "slash": ["00001", "00010", "00010", "00100", "01000", "01000", "10000"],
    "ch_a": ["01110", "10001", "10001", "11111", "10001", "10001", "10001"],
    "ch_p": ["11110", "10001", "10001", "11110", "10000", "10000", "10000"],
    "ch_m": ["10001", "11011", "10101", "10101", "10001", "10001", "10001"],
}
U = 24            # render pixels per grid unit
BASE_U = 3        # declared size of a unit in face units; the face scales a glyph with the font's size
FONT_CHARS = {"0": "0", "1": "1", "2": "2", "3": "3", "4": "4", "5": "5", "6": "6", "7": "7", "8": "8", "9": "9",
              ":": "colon", ".": "dot", "/": "slash", "A": "ch_a", "a": "ch_a", "P": "ch_p", "p": "ch_p",
              "M": "ch_m", "m": "ch_m"}


def glyph_cols(name):
    return len(GLYPHS[name][0]) + 1  # one column of space after the glyph


def glyph_svg(name, hollow):
    rows = GLYPHS[name]
    w, h = glyph_cols(name) * U, 8 * U
    out = []
    for r, row in enumerate(rows):
        for c, bit in enumerate(row):
            if bit == "1":
                x, y = (c + .5) * U + .08 * U, (r + .5) * U + .08 * U
                sz = .84 * U
                if hollow:
                    out.append('<rect x="%.2f" y="%.2f" width="%.2f" height="%.2f" rx="%.2f" fill="none" stroke="#8a8a8a" stroke-width="2.6"/>'
                               % (x + 1.3, y + 1.3, sz - 2.6, sz - 2.6, .14 * U))
                else:
                    out.append('<rect x="%.2f" y="%.2f" width="%.2f" height="%.2f" rx="%.2f" fill="#17120b"/>' % (x, y, sz, sz, .16 * U))
    return '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 %d %d" width="%d" height="%d">%s</svg>' % (w, h, w, h, "".join(out))


def save_svg_raw(svg, name):
    with tempfile.TemporaryDirectory() as tmp:
        src, png = os.path.join(tmp, "a.svg"), os.path.join(tmp, "a.png")
        open(src, "w").write(svg)
        run("rsvg-convert", "-o", png, src)
        run("magick", png, "-define", "webp:lossless=true", "-define", "webp:method=6", os.path.join(DRAW, name + ".webp"))


def word_svg(word, hollow):
    """Two or more glyphs side by side as one picture."""
    out, x = [], 0
    for ch in word:
        g = glyph_svg("ch_" + ch, hollow)
        out.append('<g transform="translate(%d 0)">%s</g>' % (x, re.sub(r"</?svg[^>]*>", "", g)))
        x += glyph_cols("ch_" + ch) * U
    return '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 %d %d" width="%d" height="%d">%s</svg>' % (x, 8 * U, x, 8 * U, "".join(out))


def block_fonts():
    for fam, hollow in (("blk", False), ("blkl", True)):
        save_svg_raw(word_svg("pm", hollow), fam + "_pm")
        save_svg_raw(word_svg("am", hollow), fam + "_am")
    for name in GLYPHS:
        save_svg_raw(glyph_svg(name, False), "blk_" + name)
        save_svg_raw(glyph_svg(name, True), "blkl_" + name)


def font_xml():
    out = []
    for fam in ("blk", "blkl"):
        out.append('<BitmapFont name="%s">' % fam)
        for ch, g in FONT_CHARS.items():
            out.append('    <Character name="%s" resource="%s_%s" width="%d" height="%d" />' % (ch, fam, g, glyph_cols(g) * BASE_U, 8 * BASE_U))
        out.append("</BitmapFont>")
    return "\n".join(out)


def rect(x, y, w, h, fill, r=0, stroke=None, th=0):
    x, y, w, h, r, th = (int(round(v)) for v in (x, y, w, h, r, th))
    shape = "RoundRectangle" if r else "Rectangle"
    extra = ' cornerRadiusX="%s" cornerRadiusY="%s"' % (r, r) if r else ""
    inner = '<Fill color="%s" />' % fill if fill else ""
    if stroke:
        inner += '<Stroke color="%s" thickness="%s" />' % (stroke, th)
    return '<PartDraw x="%s" y="%s" width="%s" height="%s"><%s x="0" y="0" width="%s" height="%s"%s>%s</%s></PartDraw>' % (
        x, y, w, h, shape, w, h, extra, inner, shape)


def fade(x, y, w, h, expr, draw):
    return ('<Group name="f" x="%s" y="%s" width="%s" height="%s"><Transform target="alpha" value="%s" />%s</Group>'
            % (x, y, w, h, expr, draw))


def clock(fmt, x, y, w, h, size, fam, align="CENTER", hour="12"):
    hf = ' hourFormat="%s"' % hour if "h" in fmt.lower() and "a" != fmt else ""
    return ('<DigitalClock x="%s" y="%s" width="%s" height="%s"><TimeText format="%s"%s align="%s" x="0" y="0" width="%s" height="%s">'
            '<BitmapFont family="%s" size="%s" /></TimeText></DigitalClock>' % (x, y, w, h, fmt, hf, align, w, h, fam, size))


BLOCK_INK = "#ff17120b"


def date(x, y, w, h, size, colour, align):
    """Day/month in the system font: TimeText takes no date tokens."""
    return ('<PartText x="%d" y="%d" width="%d" height="%d"><Text align="%s"><Font family="SYNC_TO_DEVICE" size="%d" weight="BOLD" color="%s">'
            '<Template>%%02d/%%02d<Parameter expression="[DAY]" /><Parameter expression="[MONTH]" /></Template></Font></Text></PartText>'
            % (x, y, w, h, align, size, colour))


def ampm(x, y, fam):
    """am or pm in block letters, chosen by the clock."""
    pic = lambda n: '<PartImage x="%d" y="%d" width="36" height="24"><Image resource="%s_%s" /></PartImage>' % (x, y, fam, n)
    return ('<Condition><Expressions><Expression name="pm"><![CDATA[[AMPM_STATE] == 1]]></Expression></Expressions>'
            '<Compare expression="pm">%s</Compare><Default>%s</Default></Condition>' % (pic("pm"), pic("am")))


def bg(colour):
    return rect(0, 0, 450, 450, colour)


def amber_awake():
    parts = [bg("#ffffa700"),
             date(96, 62, 200, 34, 28, BLOCK_INK, "START"),
             clock("h", 96, 98, 240, 150, 150, "blk", "LEFT"),
             ampm(340, 196, "blk")]
    for r in range(6):
        for c in range(10):
            k = r * 10 + c
            x, y = 104 + c * 24, 266 + r * 20
            parts.append(rect(x + 5.5, y + 5.5, 3, 3, BLOCK_INK))
            parts.append(fade(x, y, 14, 14, "clamp(([MINUTE] - %d) * 255, 0, 255)" % k, rect(0, 0, 14, 14, BLOCK_INK, 2)))
    parts.append(LAUNCH)
    return "\n".join(parts)


def amber_ambient():
    return "\n".join([date(0, 68, 450, 34, 26, "#ff8a8a8a", "CENTER"), clock("h:mm", 0, 150, 450, 100, 100, "blkl")])


def blocks_awake():
    parts = [by_colour(lambda i: bg(argb(i))),
             date(0, 52, 450, 34, 26, BLOCK_INK, "CENTER"),
             clock("hh", 0, 92, 450, 120, 120, "blk", hour="24"),
             clock("mm", 0, 232, 450, 64, 64, "blk")]
    for k in range(10):
        x = 78 + k * 30
        parts.append(rect(x + 9, 348, 6, 6, BLOCK_INK))
        parts.append(fade(x, 340, 24, 22, "clamp(([BATTERY_PERCENT] - %d) * 255, 0, 255)" % (k * 10), rect(0, 0, 24, 22, BLOCK_INK, 3)))
    parts.append(LAUNCH)
    return "\n".join(parts)


def blocks_ambient():
    return "\n".join([clock("hh", 0, 96, 450, 120, 120, "blkl", hour="24"), clock("mm", 0, 232, 450, 64, 64, "blkl")])


def rows_awake():
    parts = [by_colour(lambda i: bg(argb(i)))]
    for r in range(6):
        y = 76 + r * 44
        for c in range(2):
            k = r * 2 + c
            x = 76 + c * 46
            parts.append(rect(x + 1.5, y + 1.5, 31, 31, None, 9, "#5517120b", 3))
            parts.append(fade(x, y, 34, 34, "clamp(([HOUR_1_12] - %d) * 255, 0, 255)" % k, rect(0, 0, 34, 34, BLOCK_INK, 10)))
        for c in range(10):
            k = r * 10 + c
            x = 206 + c * 15
            parts.append(rect(x, y + 14, 4, 6, "#5517120b"))
            parts.append(fade(x, y + 2, 4, 30, "clamp(([MINUTE] - %d) * 255, 0, 255)" % k, rect(0, 0, 4, 30, BLOCK_INK, 2)))
    parts.append(clock("h:mm", 0, 352, 450, 28, 28, "blk"))
    parts.append(LAUNCH)
    return "\n".join(parts)


def rows_ambient():
    return "\n".join([clock("h:mm", 0, 170, 450, 70, 70, "blkl")])


def mond_awake():
    parts = [bg("#ffffffff"),
             by_colour(lambda i: "".join(rect(*box, argb(i)) for box in (
                 (72, 60, 306, 118), (72, 188, 136, 30), (216, 188, 162, 30), (72, 226, 136, 40))))]
    for i in range(12):
        x = 218 + i * 12
        parts.append(rect(x, 226, 3, 40, "#33000000"))
        parts.append(fade(x, 226, 6, 40, "clamp(([HOUR_1_12] - %d) * 255, 0, 255)" % i, rect(0, 0, 6, 40, "#ff000000")))
    for r in range(5):
        for c in range(12):
            k = r * 12 + c
            x, y = 220 + c * 13, 282 + r * 11
            parts.append(rect(x + 2, y + 2, 2.5, 2.5, "#55000000"))
            parts.append(fade(x, y, 7, 7, "clamp(([MINUTE] - %d) * 255, 0, 255)" % k, rect(0, 0, 7, 7, "#ff000000", 1)))
    parts.append(clock("h:mm", 78, 340, 150, 34, 34, "blk", "LEFT"))
    parts.append(date(246, 338, 130, 34, 26, "#ff000000", "START"))
    parts.append(LAUNCH)
    return "\n".join(parts).replace('"#ff17120b"', '"#ff000000"')


def mond_ambient():
    return "\n".join([clock("h:mm", 0, 150, 450, 80, 80, "blkl"), date(0, 258, 450, 34, 26, "#ff8a8a8a", "CENTER")])


# ---------------------------------------------------------------------------------------------------------------
# Gradient: a soft bowl and one dark sector between the two hands. Its short edge is the hour, the edge that runs on to
# the rim is the minute; it always spans the smaller angle between them.
# ---------------------------------------------------------------------------------------------------------------
SECTOR_R, RIM_R = 138, 214
HOUR_A = "((([HOUR_0_23] % 12) * 60 + [MINUTE]) * 0.5)"
MINUTE_A = "([MINUTE] * 6 + [SECOND] * 0.1)"
AHEAD = "((%s - %s + 360) %% 360)" % (MINUTE_A, HOUR_A)      # from the hour on to the minute, clockwise
BACK = "clamp((%s - 180) * 1000, 0, 1)" % AHEAD              # 1 when the short way is from the minute to the hour
SECTOR_FROM = "%s + %s * %s" % (HOUR_A, BACK, AHEAD)
SECTOR_TO = "%s + %s + %s * (360 - %s)" % (HOUR_A, AHEAD, BACK, AHEAD)


def sector_arc(r, thick, colour):
    """An arc from hand to hand; with thick = 2 * r it is the filled sector."""
    return ('<PartDraw x="0" y="0" width="450" height="450"><Arc centerX="%d" centerY="%d" width="%d" height="%d" '
            'startAngle="0" endAngle="2" direction="CLOCKWISE"><Transform target="startAngle" value="%s" />'
            '<Transform target="endAngle" value="%s" /><Stroke color="%s" thickness="%d" cap="BUTT" /></Arc></PartDraw>'
            % (C, C, 2 * r, 2 * r, SECTOR_FROM, SECTOR_TO, colour, thick))


def bowl_svg():
    """Light on whatever colour lies beneath: pale in the middle, deep at the rim, with a shallow inner bowl."""
    defs = ('<radialGradient id="g" gradientUnits="userSpaceOnUse" cx="225" cy="232" r="232">'
            '<stop offset="0" stop-color="#fff" stop-opacity=".88"/><stop offset=".5" stop-color="#fff" stop-opacity=".74"/>'
            '<stop offset=".8" stop-color="#fff" stop-opacity=".42"/><stop offset="1" stop-color="#fff" stop-opacity=".06"/></radialGradient>'
            '<linearGradient id="b" x1=".2" y1="0" x2=".8" y2="1"><stop offset="0" stop-color="#fff" stop-opacity=".34"/>'
            '<stop offset=".5" stop-color="#fff" stop-opacity="0"/><stop offset="1" stop-color="#000" stop-opacity=".08"/></linearGradient>')
    return svg450('<rect width="450" height="450" fill="url(#g)"/><circle cx="%d" cy="%d" r="%d" fill="url(#b)"/>' % (C, C, SECTOR_R), defs)


def point_svg(side):
    """The minute edge: from the pivot straight to the rim, falling back onto the sector's arc on the given side."""
    a = math.radians(28)
    x, y = side * SECTOR_R * math.sin(a), SECTOR_R * math.cos(a)
    # leaves the arc along its tangent
    k = 12
    d = "M %d %d L %d %d Q %.2f %.2f %.2f %.2f Z" % (
        C, C, C, C - RIM_R, C + x - side * k * math.cos(a), C - y - k * math.sin(a), C + x, C - y)
    return svg450('<path d="%s" fill="#fff"/>' % d)


def grad_assets():
    save_svg(bowl_svg(), "grad_bowl")
    # white, tinted by the face
    save_svg(point_svg(-1), "grad_point_after")
    save_svg(point_svg(1), "grad_point_before")
    save_svg(svg450('<circle cx="%d" cy="%d" r="204" fill="none" stroke="%s" stroke-width="2"/>' % (C, C, "#444")), "amb_grad_ring")
    for name, r in (("hour", SECTOR_R), ("min", 200)):
        save_svg(svg450('<line x1="%d" y1="%d" x2="%d" y2="%d" stroke="%s" stroke-width="2.6" stroke-linecap="round"/>'
                        % (C, C, C, C - r, GREY)), "amb_grad_" + name)


def gradient_awake():
    def tones(i):
        dark = argb(i, .27)
        return (bg(argb(i)) + img("grad_bowl") + sector_arc(SECTOR_R // 2, SECTOR_R, dark)
                + '<Condition><Expressions><Expression name="before"><![CDATA[%s > 180]]></Expression></Expressions>'
                  '<Compare expression="before">%s</Compare><Default>%s</Default></Condition>'
                % (AHEAD, analog("Minute", "grad_point_before", dark), analog("Minute", "grad_point_after", dark))
                + disc(11, argb(i, .42)) + disc(8, argb(i, .2)))
    return "\n".join([by_colour(tones), LAUNCH])


def gradient_ambient():
    return "\n".join([img("amb_grad_ring"), sector_arc(SECTOR_R, 3, "#ff8a8a8a"),
                      analog("Hour", "amb_grad_hour"), analog("Minute", "amb_grad_min")])


# ---------------------------------------------------------------------------------------------------------------
# Orbit: two pill-ended arc bars sweeping round two tracks, one for hours and one for minutes.
# ---------------------------------------------------------------------------------------------------------------
HOUR_R, MIN_R, TRACK_W = 118, 176, 56


def arc(r, thick, colour, end, cap="ROUND"):
    return ('<PartDraw x="%d" y="%d" width="%d" height="%d"><Arc centerX="%d" centerY="%d" width="%d" height="%d" startAngle="0" endAngle="2" direction="CLOCKWISE">'
            '<Transform target="endAngle" value="%s" /><Stroke color="%s" thickness="%d" cap="%s" /></Arc></PartDraw>'
            % (0, 0, 450, 450, C, C, 2 * r, 2 * r, end, colour, thick, cap))


def disc(r, colour):
    return rect(C - r, C - r, 2 * r, 2 * r, colour, 0).replace("Rectangle", "Ellipse")


def orbit_awake():
    def option(i):
        c = COLOURS[i]
        bright, mid, dark = "#ff" + c[1:], "#ff" + dim(c, .42)[1:], "#ff" + dim(c, .22)[1:]
        return "".join([
            disc(225, dark), disc(204, dark), disc(146, mid), disc(90, "#ff000000"),
            arc(MIN_R, TRACK_W - 16, bright, "clamp([MINUTE] * 6, 2, 360)"),
            arc(HOUR_R, TRACK_W - 16, bright, "clamp((([HOUR_0_23] % 12) * 60 + [MINUTE]) * 0.5, 2, 360)"),
            disc(8, dark)])
    return "\n".join([bg("#ff000000"), by_colour(option, 0), LAUNCH])


def orbit_ambient():
    g = "#ff8a8a8a"
    return "\n".join([
        arc(MIN_R, 3, g, "clamp([MINUTE] * 6, 2, 360)"),
        arc(HOUR_R, 3, g, "clamp((([HOUR_0_23] % 12) * 60 + [MINUTE]) * 0.5, 2, 360)"),
        rect(C - 6, C - 6, 12, 12, None, 6, g, 2).replace("RoundRectangle", "Ellipse").replace(' cornerRadiusX="6" cornerRadiusY="6"', "")])


# ---------------------------------------------------------------------------------------------------------------
# The parts of the Friend, Dial and Numbers scenes that carry the colour; the rest of those scenes is written by hand.
# ---------------------------------------------------------------------------------------------------------------
def friend_awake():
    def still(animal, i):
        return ('<Condition><Expressions><Expression name="blink"><![CDATA[%s]]></Expression></Expressions>'
                '<Compare expression="blink">%s</Compare><Default>%s</Default></Condition>'
                % (BLINK, img("f_%s_%d_s" % (animal, i), 0, 0, 300, 300), img("f_%s_%d_a" % (animal, i), 0, 0, 300, 300)))
    out = ['<ListConfiguration id="friend">']
    for animal in ANIMALS:
        out += ['    <ListOption id="%s">' % animal, by_colour(lambda i: still(animal, i), 8), "    </ListOption>"]
    return "\n".join(out + ["</ListConfiguration>"])


def puffy_clock(y, size):
    return by_colour(lambda i: clock("h:mm", 0, y, 450, size, size, "puffy_%d" % i))


def dial_second():
    """The second hand, and the dot it turns on."""
    def option(i):
        return (analog("Second", "second", argb(i)).replace(" /></AnalogClock>", '><Tick duration="0.18" strength="1.0" /></SecondHand></AnalogClock>')
                + img("rivet") + disc(6, argb(i)))
    return by_colour(option)


def puffy_fonts(xml):
    """The app's moulded digits once per colour: only the colon's picture differs."""
    cells = re.search(r'<BitmapFont name="puffy_0">(.*?)</BitmapFont>', xml, re.S).group(1)
    digits = re.findall(r'<Character name="[^"]*" resource="\w+" width="\d+" height="\d+" />', cells)
    out = []
    for i in range(len(COLOURS)):
        out.append('<BitmapFont name="puffy_%d">' % i)
        out += ["    " + d.replace("font_colon_0", "font_colon_%d" % i) for d in digits]
        out.append("</BitmapFont>")
    return "\n".join(out)


def patch_fonts():
    patch_xml({"fonts": font_xml(), "puffy fonts": puffy_fonts(open(XML).read())})


def patch_xml(blocks):
    xml = open(XML).read()
    for name, body in blocks.items():
        begin, end = "<!-- styles:%s begin -->" % name, "<!-- styles:%s end -->" % name
        pat = re.compile(r"([ \t]*)" + re.escape(begin) + r".*?" + re.escape(end), re.S)
        m = pat.search(xml)
        if not m:
            sys.exit("watchface.xml has no %s ... %s block" % (begin, end))
        ind = m.group(1)
        text = ind + begin + "\n" + "\n".join(ind + "    " + l if l.strip() else l for l in body.split("\n")) + "\n" + ind + end
        xml = xml[:m.start()] + text + xml[m.end():]
    open(XML, "w").write(xml)


def main():
    os.makedirs(DRAW, exist_ok=True)
    # Hands: dial, an hour and a minute hand each over a sleeve to tint, a sweep second hand, ambient outlines
    save_svg(dial_svg(), "hands_dial")
    save_svg(second_svg(), "hands_second")
    for name, tip, scale, arm, cuff in (("hour", 150, 1.2, 17, 36), ("min", 192, 1.0, 13, 30)):
        save_svg(sleeve_svg(tip, scale, arm), "hands_%s_arm" % name)
        save_svg(hand_svg(tip, scale, arm, cuff), "hands_%s" % name)
        save_svg(hand_svg(tip, scale, arm, cuff, ambient=True), "amb_hands_%s" % name)
    save_svg(ambient_back_svg(), "amb_hands_back")
    save_svg(ambient_pivot_svg(), "amb_hands_pivot")
    head_crops()
    # Night: a dim crescent, awake and as an outline
    save_svg(moon_svg("#8c7c66"), "night_moon")
    save_svg(moon_svg(None, ambient=True), "amb_night_moon")
    block_fonts()
    grad_assets()
    patch_fonts()
    patch_xml({
        "friend awake": friend_awake(), "friend clock": puffy_clock(40, 84),
        "dial second": dial_second(), "digital clock": puffy_clock(158, 133),
        "hands awake": hands_awake(), "hands ambient": hands_ambient(),
        "big awake": big_awake(), "big ambient": big_ambient(),
        "night awake": night_awake(), "night ambient": night_ambient(),
        "amber awake": amber_awake(), "amber ambient": amber_ambient(),
        "blocks awake": blocks_awake(), "blocks ambient": blocks_ambient(),
        "rows awake": rows_awake(), "rows ambient": rows_ambient(),
        "mond awake": mond_awake(), "mond ambient": mond_ambient(),
        "gradient awake": gradient_awake(), "gradient ambient": gradient_ambient(),
        "orbit awake": orbit_awake(), "orbit ambient": orbit_ambient(),
    })
    print("watch face styles written")
    run(sys.executable, os.path.join(ROOT, "tools/generate-face-choice.py"))


if __name__ == "__main__":
    main()
