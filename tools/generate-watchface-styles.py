#!/usr/bin/env python3
"""Generate the extra watch face styles (Hands, Big digits, Night) for the Watch Face Format face in watchface/.

Artwork is plain code: SVG shapes rendered with rsvg-convert and packed as lossless WebP with ImageMagick, drawn at
600 px for the 450-unit face so it stays crisp on a 384 px Pixel Watch 2.

The script writes the image layers into watchface/src/main/res/drawable-nodpi and rewrites the blocks of
watchface/src/main/res/raw/watchface.xml that sit between "<!-- styles:NAME begin -->" and "<!-- styles:NAME end -->".

Usage: tools/generate-watchface-styles.py        (needs rsvg-convert and magick on the PATH)
"""
import colorsys
import math
import os
import re
import struct
import subprocess
import sys
import tempfile
import zlib

sys.dont_write_bytecode = True
from face_contrast import BLACK, WHITE, contrast, darkened, is_dark, lightened, mix, on_dial, sign_panel, tint

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
RES = os.path.join(ROOT, "watchface/src/main/res")
DRAW = os.path.join(RES, "drawable-nodpi")
XML = os.path.join(RES, "raw/watchface.xml")

PX = 600          # render size of a 450-unit layer
C = 225           # centre of the face, in face units
INK = "#241c2c"   # cartoon outline
CREAM = "#f4efe6"
GREY = "#8c8c8c"  # ambient lines

# Every system colour of the app (Accent.choices) by its number on the face (same as FaceColours in the app). A number
# never changes or comes back, so saved picks hold; 11 (Coral) and 13 (Slate) are gone. The order the picker shows them
# in is that of the "colour" setting in watchface.xml.
COLOURS = {0: "#ff5a1f", 1: "#86e8cd", 2: "#ff9ebf", 3: "#85ceff", 4: "#c3a3fa", 5: "#ffd36c", 6: "#2fae5b",
           7: "#2e7de6", 8: "#8e5be8", 9: "#ffb388", 10: "#be896e", 12: "#ffdbad"}
ANIMALS = ["bunny", "hopper", "cat", "bear", "wolf", "cub", "calico", "pear", "sprout", "fox"]


def dim(hexcolour, k):
    r, g, b = (int(hexcolour[i:i + 2], 16) for i in (1, 3, 5))
    return "#%02x%02x%02x" % (round(r * k), round(g * k), round(b * k))


def argb(i, k=1.0):
    """System colour i as an opaque face colour, darkened to k."""
    return "#ff" + dim(COLOURS[i], k)[1:]


def solid(colour):
    """A colour as the face writes an opaque one."""
    return "#ff" + colour[1:]


def lit(colour):
    """The lit facet of a colour, as Accent.tints has it."""
    if colour == COLOURS[0]:
        return "#ffff8a52"
    h, l, s = colorsys.rgb_to_hls(*(int(colour[k:k + 2], 16) / 255 for k in (1, 3, 5)))
    return "#ff%02x%02x%02x" % tuple(round(v * 255) for v in colorsys.hls_to_rgb((h + 3 / 360) % 1, min(l + .1, 1), s))


def run(*cmd):
    subprocess.run(cmd, check=True)


def save_svg(svg, name, px=PX, size=None):
    """Render an SVG string to lossless WebP res/drawable-nodpi/<name>.webp; size is its box in face units when it is not the whole face."""
    w, h = (px, px) if size is None else (round(size[0] * PX / 450), round(size[1] * PX / 450))
    with tempfile.TemporaryDirectory() as tmp:
        src = os.path.join(tmp, "a.svg")
        png = os.path.join(tmp, "a.png")
        with open(src, "w") as f:
            f.write(svg)
        run("rsvg-convert", "-w", str(w), "-h", str(h), "-o", png, src)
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


def dial_svg(back=True):
    """The Hands face's dial; without its back, only the marks."""
    marks = []
    for h in range(12):
        a = h * math.pi / 6
        big = h % 3 == 0
        r0, r1 = (181, 208) if big else (192, 208)
        marks.append('<line x1="%.2f" y1="%.2f" x2="%.2f" y2="%.2f" stroke="%s" stroke-width="%d" stroke-linecap="round"/>' % (
            C + r0 * math.sin(a), C - r0 * math.cos(a), C + r1 * math.sin(a), C - r1 * math.cos(a), CREAM, 7 if big else 5))
    defs = ('<radialGradient id="bg" cx=".5" cy=".4" r=".75"><stop offset="0" stop-color="#312b3c"/>'
            '<stop offset="1" stop-color="#121016"/></radialGradient>')
    return svg450(('<rect width="450" height="450" fill="url(#bg)"/>' if back else "") + "".join(marks), defs)


def dial_light_svg():
    """The light on the dial of a dark system colour: white, for the face to tint."""
    return svg450('<rect width="450" height="450" fill="url(#bg)"/>',
                  '<radialGradient id="bg" cx=".5" cy=".4" r=".75"><stop offset="0" stop-color="#fff"/><stop offset="1" stop-color="#8c8c8c"/></radialGradient>')


def ambient_back_svg():
    """Ambient dial: twelve faint dots."""
    dots = []
    for h in range(12):
        a = h * math.pi / 6
        dots.append('<circle cx="%.2f" cy="%.2f" r="%.1f" fill="%s"/>' % (
            C + 204 * math.sin(a), C - 204 * math.cos(a), 3.2 if h % 3 == 0 else 2.2, GREY))
    return svg450("".join(dots))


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
# XML
# ---------------------------------------------------------------------------------------------------------------
LAUNCH = '<Group name="open_app" x="0" y="0" width="450" height="450"><Launch target="com.bunnyos/com.bunnyos.MainActivity" /></Group>'
BLINK = '(([SECOND] % 5) * 1000 + [SECOND_MILLISECOND]) < 160'


def time_row(y, h, size, colour):
    """Hours, minutes and seconds on one line in the system font, one size and one colour."""
    return ('<DigitalClock x="0" y="%d" width="450" height="%d"><TimeText format="h:mm:ss" hourFormat="12" align="CENTER" x="0" y="0" width="450" height="%d">'
            '<Font family="SYNC_TO_DEVICE" size="%d" weight="BOLD" color="%s" /></TimeText></DigitalClock>' % (y, h, h, size, colour))


def img(res, x=0, y=0, w=450, h=450, tint=None):
    return ('<PartImage x="%d" y="%d" width="%d" height="%d"%s><Image resource="%s" /></PartImage>'
            % (x, y, w, h, ' tintColor="%s"' % tint if tint else "", res))


def analog(hand, res, tint=None):
    """One turning layer: hand is Hour, Minute or Second."""
    return ('<AnalogClock x="0" y="0" width="450" height="450"><%sHand resource="%s"%s x="0" y="0" width="450" height="450" '
            'pivotX="0.5" pivotY="0.5" /></AnalogClock>' % (hand, res, ' tintColor="%s"' % tint if tint else ""))


def by_colour(fn, indent=0):
    """A colour ListConfiguration with one option per system colour; fn(i) returns that option's content.
    tools/generate-face-choice.py turns it into the app's colour inside the app-choice slot."""
    pad = " " * indent
    out = [pad + '<ListConfiguration id="colour">']
    for i in COLOURS:
        out.append(pad + '    <ListOption id="c%d">' % i)
        out.append(pad + "        " + fn(i))
        out.append(pad + "    </ListOption>")
    out.append(pad + "</ListConfiguration>")
    return "\n".join(out)


NOTHING = '<Group name="none" x="0" y="0" width="1" height="1" />'


def turned(scene):
    """What a dark system colour draws over a scene of dark ink: the same scene in white on the colour. scene(white) is
    the marks without their backdrop; writing them out for every colour instead would make the file many times longer."""
    return by_colour(lambda i: bg(solid(darkened(COLOURS[i], WHITE))) + scene(True).replace("\n", "") if is_dark(COLOURS[i]) else NOTHING)


def hands_awake():
    def option(i):
        if is_dark(COLOURS[i]):
            dial = solid(darkened(COLOURS[i], CREAM))
            back, arm, eye = img("hands_light", tint=dial) + img("hands_marks"), solid(tint(COLOURS[i])), dial
        else:
            back, arm, eye = img("hands_dial"), solid(lightened(COLOURS[i], "#312b3c")), solid(CREAM)
        return (
            '%s'
            '<PartDraw x="%d" y="%d" width="30" height="30">'
            '<Ellipse x="0" y="0" width="30" height="30"><Fill color="%s" /><Stroke color="%s" thickness="3" cap="ROUND" /></Ellipse>'
            '<Ellipse x="10" y="10" width="10" height="10"><Fill color="%s" /></Ellipse></PartDraw>'
            % (back + analog("Hour", "hands_hour_arm", arm) + analog("Hour", "hands_hour")
               + analog("Minute", "hands_min_arm", arm) + analog("Minute", "hands_min"),
               C - 15, C - 15, arm, "#ff241c2c", eye))
    seconds = ('<AnalogClock x="0" y="0" width="450" height="450">'
               '<SecondHand resource="hands_second" x="0" y="0" width="450" height="450" pivotX="0.5" pivotY="0.5" />'
               '</AnalogClock>')
    return "\n".join([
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
    def option(i):
        c = COLOURS[i]
        dark = is_dark(c)
        back, ink, label = (darkened(c, WHITE), WHITE, WHITE) if dark else (BLACK, lightened(c, BLACK), "#b9b1a8")
        return "".join([
            bg(solid(back)) if dark else "",
            '<PartText x="100" y="112" width="250" height="40"><Text align="CENTER">'
            '<Font family="SYNC_TO_DEVICE" size="30" weight="BOLD" color="%s">' % solid(label),
            '<Template>%s %d<Parameter expression="[DAY_OF_WEEK_S]" /><Parameter expression="[DAY]" /></Template></Font></Text></PartText>',
            time_row(160, 130, 102, solid(ink)),
            '<PartText x="100" y="300" width="250" height="36"><Text align="CENTER">'
            '<Font family="SYNC_TO_DEVICE" size="26" weight="BOLD" color="%s">' % solid(label),
            '<Template>%d steps<Parameter expression="[STEP_COUNT]" /></Template></Font></Text></PartText>'])
    return "\n".join([by_colour(option), LAUNCH])


def big_ambient():
    grey = "#ff8a8a8a"
    return "\n".join([
        '<PartText x="100" y="112" width="250" height="40"><Text align="CENTER">'
        '<Font family="SYNC_TO_DEVICE" size="26" color="%s">'
        '<Template>%%s %%d<Parameter expression="[DAY_OF_WEEK_S]" /><Parameter expression="[DAY]" /></Template></Font></Text></PartText>' % grey,
        clock("h:mm", 0, 158, 450, 133, 133, "line"),
        '<PartText x="100" y="300" width="250" height="36"><Text align="CENTER">'
        '<Font family="SYNC_TO_DEVICE" size="24" color="%s">'
        '<Template>%%d steps<Parameter expression="[STEP_COUNT]" /></Template></Font></Text></PartText>' % grey,
    ])


NIGHT_K = 0.72


def night_ink(c):
    """The colour turned down for the bedside, a pale tint of a dark one. The face stays black whatever the colour: it is the one that must not light the room."""
    return solid(lightened(dim(mix(c, WHITE, 60) if is_dark(c) else c, NIGHT_K), BLACK))


def night_awake():
    return "\n".join([
        img("night_moon"),
        by_colour(lambda i: time_row(150, 120, 88, night_ink(COLOURS[i]))),
        '<PartText x="100" y="274" width="250" height="40"><Text align="CENTER">'
        '<Font family="SYNC_TO_DEVICE" size="28" color="%s">' % solid(lightened("#6f685f", BLACK)) +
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


def glyph_svg(name, hollow, fill="#17120b"):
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
                    out.append('<rect x="%.2f" y="%.2f" width="%.2f" height="%.2f" rx="%.2f" fill="%s"/>' % (x, y, sz, sz, .16 * U, fill))
    return '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 %d %d" width="%d" height="%d">%s</svg>' % (w, h, w, h, "".join(out))


def save_svg_raw(svg, name):
    with tempfile.TemporaryDirectory() as tmp:
        src, png = os.path.join(tmp, "a.svg"), os.path.join(tmp, "a.png")
        open(src, "w").write(svg)
        run("rsvg-convert", "-o", png, src)
        run("magick", png, "-define", "webp:lossless=true", "-define", "webp:method=6", os.path.join(DRAW, name + ".webp"))


def word_svg(word, hollow, fill="#17120b"):
    """Two or more glyphs side by side as one picture."""
    out, x = [], 0
    for ch in word:
        g = glyph_svg("ch_" + ch, hollow, fill)
        out.append('<g transform="translate(%d 0)">%s</g>' % (x, re.sub(r"</?svg[^>]*>", "", g)))
        x += glyph_cols("ch_" + ch) * U
    return '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 %d %d" width="%d" height="%d">%s</svg>' % (x, 8 * U, x, 8 * U, "".join(out))


def block_fonts():
    for fam, hollow, fill in (("blk", False, "#17120b"), ("blkw", False, WHITE), ("blkl", True, None)):
        save_svg_raw(word_svg("pm", hollow, fill), fam + "_pm")
        save_svg_raw(word_svg("am", hollow, fill), fam + "_am")
        for name in GLYPHS:
            save_svg_raw(glyph_svg(name, hollow, fill), fam + "_" + name)


def font_xml():
    out = []
    for fam in ("blk", "blkw", "blkl"):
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


def block_ink(white):
    """Ink, faint ink and the digits of the faces that lie on the system colour."""
    return (solid(WHITE), "#55ffffff", "blkw") if white else (BLOCK_INK, "#5517120b", "blk")


def on_colour(scene):
    """A face of marks on the system colour: in ink, and in white where the colour is dark."""
    return "\n".join([by_colour(lambda i: bg(argb(i))), scene(False), turned(scene), LAUNCH])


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
    def scene(white):
        ink, _, font = block_ink(white)
        parts = [date(104, 92, 200, 34, 28, ink, "START"),
                 clock("h:mm:ss", 0, 150, 450, 76, 76, font),
                 ampm(310, 98, font)]
        for r in range(6):
            for c in range(10):
                k = r * 10 + c
                x, y = 104 + c * 24, 266 + r * 20
                parts.append(rect(x + 5.5, y + 5.5, 3, 3, ink))
                parts.append(fade(x, y, 14, 14, "clamp(([MINUTE] - %d) * 255, 0, 255)" % k, rect(0, 0, 14, 14, ink, 2)))
        return "\n".join(parts)
    return on_colour(scene)


def amber_ambient():
    return "\n".join([date(0, 68, 450, 34, 26, "#ff8a8a8a", "CENTER"), clock("h:mm", 0, 150, 450, 100, 100, "blkl")])


def blocks_awake():
    def scene(white):
        ink, _, font = block_ink(white)
        parts = [date(0, 52, 450, 34, 26, ink, "CENTER"),
                 clock("hh", 0, 92, 450, 120, 120, font, hour="24"),
                 # the watch has no "mm:ss" format, so the row is three pieces edge to edge
                 clock("mm", 108, 228, 108, 72, 72, font), img(font + "_colon", 216, 228, 18, 72), clock("ss", 234, 228, 108, 72, 72, font)]
        for k in range(10):
            x = 78 + k * 30
            parts.append(rect(x + 9, 348, 6, 6, ink))
            parts.append(fade(x, 340, 24, 22, "clamp(([BATTERY_PERCENT] - %d) * 255, 0, 255)" % (k * 10), rect(0, 0, 24, 22, ink, 3)))
        return "\n".join(parts)
    return on_colour(scene)


def blocks_ambient():
    return "\n".join([clock("hh", 0, 96, 450, 120, 120, "blkl", hour="24"), clock("mm", 0, 232, 450, 64, 64, "blkl")])


def rows_awake():
    def scene(white):
        ink, faint, font = block_ink(white)
        parts = []
        for r in range(6):
            y = 76 + r * 44
            for c in range(2):
                k = r * 2 + c
                x = 76 + c * 46
                parts.append(rect(x + 1.5, y + 1.5, 31, 31, None, 9, faint, 3))
                parts.append(fade(x, y, 34, 34, "clamp(([HOUR_1_12] - %d) * 255, 0, 255)" % k, rect(0, 0, 34, 34, ink, 10)))
            for c in range(10):
                k = r * 10 + c
                x = 206 + c * 15
                parts.append(rect(x, y + 14, 4, 6, faint))
                parts.append(fade(x, y + 2, 4, 30, "clamp(([MINUTE] - %d) * 255, 0, 255)" % k, rect(0, 0, 4, 30, ink, 2)))
        parts.append(clock("h:mm:ss", 0, 352, 450, 28, 28, font))
        return "\n".join(parts)
    return on_colour(scene)


def rows_ambient():
    return "\n".join([clock("h:mm", 0, 170, 450, 70, 70, "blkl")])


def mond_awake():
    def block(box, c):
        # a colour that is nearly the paper's own white gets an edge
        return rect(*box, solid(c)) if contrast(c, WHITE) > 1.2 else rect(*box, solid(c), 0, "#55000000", 2)

    def strip(i):
        c = COLOURS[i]
        back, ink = (darkened(c, WHITE), WHITE) if is_dark(c) else (BLACK, lightened(c, BLACK))
        return rect(72, 342, 306, 42, solid(back)) + time_row(342, 42, 34, solid(ink)).replace(
            'x="0" y="342" width="450"', 'x="84" y="342" width="180"').replace('align="CENTER" x="0" y="0" width="450"', 'align="START" x="0" y="0" width="180"')
    parts = [bg("#ffffffff"),
             by_colour(lambda i: "".join(block(box, COLOURS[i]) for box in (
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
    parts.append(by_colour(strip))
    parts.append(date(286, 342, 80, 42, 24, "#ffffffff", "START"))
    parts.append(LAUNCH)
    return "\n".join(parts).replace('"#ff17120b"', '"#ff000000"')


def mond_ambient():
    return "\n".join([clock("h:mm", 0, 150, 450, 80, 80, "blkl"), date(0, 258, 450, 34, 26, "#ff8a8a8a", "CENTER")])


# ---------------------------------------------------------------------------------------------------------------
# Gradient: a shallow bowl in the system colour, lit from the upper left, and one dark wedge between the two hands.
# The wedge lies on the bowl's floor the short way round from the hour to the minute. Its hour edge ends with the floor;
# the minute edge runs on up the wall to the rim, as a shade that falls away round the bowl towards the hour.
#
# The bowl's light is worked out per pixel here, in plain Python, and dithered: gradients drawn by a renderer in eight
# bits show bands on the watch.
# ---------------------------------------------------------------------------------------------------------------
RIM_R, FLOOR_R = 225.0, 140.0       # the screen edge, and where the flat floor meets the wall
LIGHT = (-0.56, -0.83)              # towards the light
WEDGE_K, SHADE_K = .12, .34         # the wedge and its shade on the wall, as shades of the system colour
HOUR_A = "((([HOUR_0_23] % 12) * 60 + [MINUTE]) * 0.5)"
MINUTE_A = "([MINUTE] * 6 + [SECOND] * 0.1)"
AHEAD = "((%s - %s + 360) %% 360)" % (MINUTE_A, HOUR_A)      # from the hour on to the minute, clockwise
BACK = "clamp((%s - 180) * 1000, 0, 1)" % AHEAD              # 1 when the short way is from the minute to the hour
SECTOR_FROM = "%s + %s * %s" % (HOUR_A, BACK, AHEAD)
SECTOR_TO = "%s + %s + %s * (360 - %s)" % (HOUR_A, AHEAD, BACK, AHEAD)


def smooth(a, b, x):
    t = min(max((x - a) / (b - a), 0.0), 1.0)
    return t * t * (3 - 2 * t)


def _hash(n):
    n = (n ^ 61) ^ (n >> 16)
    n = (n + (n << 3)) & 0xffffffff
    n ^= n >> 4
    n = (n * 0x27d4eb2d) & 0xffffffff
    n ^= n >> 15
    return n / 4294967296.0


def grain(x, y, k):
    """Triangular noise in -1..1, the same on every run: half a step of it before rounding leaves no bands."""
    n = (x * 73856093 ^ y * 19349663 ^ k * 83492791) & 0xffffffff
    return _hash(n) - _hash((n * 31 + 7) & 0xffffffff)


def save_pixels(fn, name, px):
    """Render fn(x, y) -> (grey, alpha), both 0..1 at a point of the 450-unit face, to res/drawable-nodpi/<name>.webp."""
    step = 450.0 / px
    raw = bytearray()
    for j in range(px):
        raw.append(0)
        for i in range(px):
            g, a = fn((i + .5) * step, (j + .5) * step)
            g8 = min(max(int(g * 255 + .5 + grain(i, j, 1) * .5), 0), 255)
            a8 = min(max(int(a * 255 + .5 + grain(i, j, 2) * .5), 0), 255) if 0 < a < 1 else round(a * 255)
            raw += bytes((g8, g8, g8, a8))

    def chunk(tag, data):
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data) & 0xffffffff)
    with tempfile.TemporaryDirectory() as tmp:
        png = os.path.join(tmp, "a.png")
        with open(png, "wb") as f:
            f.write(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", px, px, 8, 6, 0, 0, 0))
                    + chunk(b"IDAT", zlib.compress(bytes(raw), 6)) + chunk(b"IEND", b""))
        run("magick", png, "-define", "webp:lossless=true", "-define", "webp:method=6", "-define", "webp:exact=true",
            os.path.join(DRAW, name + ".webp"))


def bowl_light(x, y):
    """How lit the bowl is at a point: near 1 on the floor, falling on the wall nearest the light, which faces away
    from it, and under the rim."""
    dx, dy = x - C, y - C
    r = math.hypot(dx, dy)
    t, f = r / RIM_R, FLOOR_R / RIM_R
    side = (dx * LIGHT[0] + dy * LIGHT[1]) / r if r > 1e-6 else 0.0
    v = .90 - .04 * side * min(t / f, 1.0)
    slope = smooth(f - .08, f + .08, t) * (.8 + .2 * smooth(f, 1.0, t))
    v += -.22 * slope * side ** 1.4 if side > 0 else .09 * slope * -side
    v -= (.10 + .16 * max(side, 0.0)) * smooth(.82, 1.0, t) ** 2
    return min(max(v, 0.0), 1.0), t, max(-side, 0.0)


def bowl_pixel(x, y):
    """The bowl over the system colour: a pale tint of it, taking on more of the colour and darkening as the light
    falls away, with a soft highlight where the wall meets the floor on the lit side and a hair of light on the rim."""
    v, t, away = bowl_light(x, y)
    colour = .21 + .79 * (1 - v) ** 1.25              # how much of the system colour shows
    k = .5 + .5 * v ** 1.1                             # brightness
    alpha = 1.0 - colour * k
    grey = (1.0 - colour) * k / alpha
    shine = .20 * math.exp(-((t - .655) / .032) ** 2) * away ** 3 + .10 * smooth(.975, 1.0, t) * away ** 2
    return (grey * alpha * (1 - shine) + shine) / (alpha + (1 - alpha) * shine), alpha + (1 - alpha) * shine


def deep_pixel(x, y):
    """The same bowl for a dark system colour, which shows in full: only the light and the shade on it."""
    v, t, away = bowl_light(x, y)
    shade = 1.0 - (.4 + .6 * v ** 1.1)
    shine = .16 * math.exp(-((t - .655) / .032) ** 2) * away ** 3 + .14 * smooth(.95, 1.0, t) * away ** 2
    total = shade + (1 - shade) * shine
    return (shine / total if total else 0.0), total


def edge_alpha(x, y, length):
    """The soft shadow either side of an edge of the wedge pointing at 12, gone before the edge ends."""
    dx, up = x - C, C - y
    return .16 * math.exp(-(dx / 7.0) ** 2) * smooth(-7.0, 7.0, up) * (1.0 - smooth(length * .55, length, up))


def shade_pixel(x, y, trail):
    """The wedge's shade, minute edge at 12, white for the face to tint: full on the wall along the edge, which is
    crisp, and falling away round the bowl past the hour, clockwise when trail is 1; on the floor only a breath of it.
    The minute edge's soft shadow is in the picture as black."""
    dx, dy = x - C, y - C
    r = math.hypot(dx, dy)
    a = math.degrees(math.atan2(dx, -dy)) * trail      # from the minute edge, along the trail
    crisp = min(max(r * math.sin(math.radians(min(max(a, -90.0), 90.0))) + .5, 0.0), 1.0)
    if a < -90:                                        # the trail runs on past the far side
        a, crisp = a + 360, 1.0
    u = 1.0 - smooth(0.0, 200.0, max(a, 0.0))
    wall = smooth(FLOOR_R - 1.0, FLOOR_R, r)
    t = max(r - FLOOR_R, 0.0) / (RIM_R - FLOOR_R)
    alpha = crisp * u ** 1.5 * ((.88 - .30 * t) * wall + .14 * (1 - wall) * smooth(0.0, 30.0, r))
    grey = .75 + .25 * (1.0 - u * u)                   # darkest along the edge
    # a hair of the wedge along the edge on the floor, so a hand is left when the two meet and the wedge closes
    hair = crisp * (1 - wall) * (1.0 - smooth(1.5, 2.5, r * math.sin(math.radians(min(max(a, 0.0), 90.0)))))
    grey = (hair * WEDGE_K / SHADE_K + (1 - hair) * alpha * grey) / max(hair + (1 - hair) * alpha, 1e-9)
    alpha = hair + (1 - hair) * alpha
    under = edge_alpha(x, y, RIM_R)
    total = alpha + (1 - alpha) * under
    return (grey * alpha / total if total > 0 else 1.0), total


def amb_svg(body):
    return svg450('<g fill="none" stroke="%s" stroke-width="2.6" stroke-linecap="round">%s</g>' % (GREY, body))


def grad_assets():
    save_pixels(bowl_pixel, "grad_bowl", 450)
    save_pixels(deep_pixel, "grad_bowl_deep", 450)
    save_pixels(lambda x, y: (0.0, edge_alpha(x, y, FLOOR_R)), "grad_edge", 450)
    save_pixels(lambda x, y: shade_pixel(x, y, 1), "grad_shade_on", PX)
    save_pixels(lambda x, y: shade_pixel(x, y, -1), "grad_shade_back", PX)
    save_svg(svg450('<circle cx="%d" cy="%d" r="212" fill="none" stroke="#3a3a3a" stroke-width="2"/>' % (C, C)), "amb_grad_ring")
    for name, r in (("hour", FLOOR_R), ("min", 212)):
        save_svg(amb_svg('<line x1="%d" y1="%d" x2="%d" y2="%d"/>' % (C, C, C, C - r)), "amb_grad_" + name)


def turning(res, angle, tint=None):
    """A layer that turns about the centre of the face."""
    return ('<PartImage x="0" y="0" width="450" height="450" pivotX="0.5" pivotY="0.5"%s><Transform target="angle" value="%s" />'
            '<Image resource="%s" /></PartImage>' % (' tintColor="%s"' % tint if tint else "", angle, res))


def sector_arc(r, thick, colour):
    """An arc from hand to hand; with thick = r it is the filled sector of radius 1.5 r."""
    return ('<PartDraw x="0" y="0" width="450" height="450"><Arc centerX="%d" centerY="%d" width="%d" height="%d" '
            'startAngle="0" endAngle="2" direction="CLOCKWISE"><Transform target="startAngle" value="%s" />'
            '<Transform target="endAngle" value="%s" /><Stroke color="%s" thickness="%d" cap="BUTT" /></Arc></PartDraw>'
            % (C, C, 2 * r, 2 * r, SECTOR_FROM, SECTOR_TO, colour, thick))


def gradient_awake():
    def wedge(i):
        pale = solid(tint(COLOURS[i]))
        dark, deep, hub = (pale, pale, pale) if is_dark(COLOURS[i]) else (argb(i, WEDGE_K), argb(i, SHADE_K), argb(i, .06))
        return ('<Condition><Expressions><Expression name="before"><![CDATA[%s > 180]]></Expression></Expressions>'
                '<Compare expression="before">%s</Compare><Default>%s</Default></Condition>'
                % (AHEAD, turning("grad_shade_on", MINUTE_A, deep), turning("grad_shade_back", MINUTE_A, deep))
                + sector_arc(FLOOR_R / 2, FLOOR_R, dark) + disc(8, hub))

    def bowl(i):
        c = COLOURS[i]
        return bg(solid(darkened(c, tint(c)))) + img("grad_bowl_deep") if is_dark(c) else bg(argb(i)) + img("grad_bowl")
    return "\n".join([by_colour(bowl), turning("grad_edge", HOUR_A), by_colour(wedge), LAUNCH])


def gradient_ambient():
    """The wedge as an outline: both edges and the arc between them."""
    return "\n".join([img("amb_grad_ring"), sector_arc(FLOOR_R, 3, "#ff8c8c8c"),
                      turning("amb_grad_hour", HOUR_A), turning("amb_grad_min", MINUTE_A)])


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
        if is_dark(c):
            dial = darkened(c, WHITE)
            bright, mid, dark, hole, hub = (solid(v) for v in (WHITE, darkened(mix(dial, WHITE, 12), WHITE), dim(dial, .7), dim(dial, .3), WHITE))
        else:
            bright, mid, dark, hole, hub = (solid(v) for v in (c, darkened(dim(c, .42), c), dim(c, .22), BLACK, dim(c, .22)))
        return "".join([
            disc(225, dark), disc(204, dark), disc(146, mid), disc(90, hole),
            arc(MIN_R, TRACK_W - 16, bright, "clamp([MINUTE] * 6, 2, 360)"),
            arc(HOUR_R, TRACK_W - 16, bright, "clamp((([HOUR_0_23] % 12) * 60 + [MINUTE]) * 0.5, 2, 360)"),
            disc(8, hub)])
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
# The Friend stands behind a sign it holds up, with the time on it. Its pictures come from the app (SignPose in
# FriendArt.kt, exported by WatchFaceAssets): one face unit is one pixel of the body's frame, and the smaller pictures
# are cut from that frame at SignPose's boxes, which are repeated here.
FRAME, FRAME_X, FRAME_Y = 416, 17, 16
MODEL_TOP, MODEL_BOTTOM = -1.48, 2.083      # FRAME_TOP and FRAME_BOTTOM of FriendArt.kt
MODEL = .94 * FRAME / (MODEL_BOTTOM - MODEL_TOP)
EYES = (-.62, -.16, .62, .3)
SHOULDER, ARM_REACH, PAW_CELL = (.38, .74), .95, .56
SIGN_W, SIGN_H, SIGN_X, SIGN_Y = 290, 122, 80, 262
SIGN_PAD = (10, 40, 22)                     # room in the sign's group at the sides, above (the mitts) and below (its shadow)
GRIP = 98                                   # each mitt's distance from the middle of the sign
DIGITS = 100
COLON_W = 45                                # the sign's colon: the moulded one without the room it keeps for seconds
T6 = "(([SECOND] % 6) * 1000 + [SECOND_MILLISECOND])"
HOP = "0 - 9 * sin(clamp(%s, 0, 450) * 0.0069813)" % T6                                   # a little jump every six seconds
SWAY = "1.5 * sin((([SECOND] % 4) * 1000 + [SECOND_MILLISECOND]) * 0.0015708)"           # the sign rocks, four seconds a turn
NOW_M = "([SECOND] + [SECOND_MILLISECOND] * 0.001)"
UP = "(clamp(%s / 0.35, 0, 1) * clamp((3.2 - %s) / 0.35, 0, 1))" % (NOW_M, NOW_M)        # the wave as each minute starts
ARM_DOWN, ARM_SWING = 118, 12
WAVE = "(1 - %s) * %d + %s * %d * sin(%s * 11)" % (UP, ARM_DOWN, UP, ARM_SWING, NOW_M)
GRIN = "%s || (%s > 0.3 && %s < 2.9)" % (BLINK, NOW_M, NOW_M)                             # a blink, and a grin while it waves


def model_x(x):
    return int(math.floor(FRAME * .5 + x * MODEL + .5))


def model_y(y):
    return int(math.floor(FRAME * .5 + (y - (MODEL_TOP + MODEL_BOTTOM) * .5) * MODEL + .5))


def by_friend(fn, indent=0):
    """A friend ListConfiguration holding a colour one; fn(animal, i) returns the content for that animal in that colour."""
    pad = " " * indent
    out = [pad + '<ListConfiguration id="friend">']
    for animal in ANIMALS:
        out += [pad + '    <ListOption id="%s">' % animal, by_colour(lambda i: fn(animal, i), indent + 8), pad + "    </ListOption>"]
    return "\n".join(out + [pad + "</ListConfiguration>"])


def sign_box():
    """The sign's group: x, y, width, height, and where the sign sits inside it."""
    side, above, below = SIGN_PAD
    return SIGN_X - side, SIGN_Y - above, SIGN_W + 2 * side, SIGN_H + above + below, side, above


def sign_svg(i):
    """A chunky moulded board in system colour i with a dark panel, on which every system colour reads, lit from above."""
    c = COLOURS[i]
    if is_dark(c):      # the panel is the colour too, so a pale line parts it from the frame
        top = bottom = sign_panel(c)
        edge, line = dim(top, .8), mix(c, WHITE, 45)
    else:
        edge, top, bottom, line = "#1f1626", "#2f2338", sign_panel(c), dim(c, .7)
    gx, gy, gw, gh, ox, oy = sign_box()
    w, h, deep = SIGN_W, SIGN_H - 7, 7
    defs = ('<linearGradient id="face" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#%s"/><stop offset=".55" stop-color="%s"/>'
            '<stop offset="1" stop-color="%s"/></linearGradient>'
            '<linearGradient id="panel" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="%s"/><stop offset=".2" stop-color="%s"/>'
            '<stop offset="1" stop-color="%s"/></linearGradient>'
            '<filter id="soft" x="-20%%" y="-30%%" width="140%%" height="170%%"><feGaussianBlur stdDeviation="5"/></filter>'
            % (lit(c)[3:], c, dim(c, .9), edge, top, bottom))
    body = ('<g transform="translate(%d %d)">' % (ox, oy)
            + '<rect x="8" y="12" width="%d" height="%d" rx="30" fill="#4a2038" opacity=".3" filter="url(#soft)"/>' % (w - 16, h)
            + '<rect x="0" y="%d" width="%d" height="%d" rx="30" fill="%s"/>' % (deep, w, h, dim(c, .68))
            + '<rect x="0" y="0" width="%d" height="%d" rx="30" fill="url(#face)"/>' % (w, h)
            + '<path d="M 30 5.5 H %d" stroke="#fff" stroke-opacity=".5" stroke-width="3" stroke-linecap="round" fill="none"/>' % (w - 30)
            + '<rect x="12" y="12" width="%d" height="%d" rx="20" fill="%s"/>' % (w - 24, h - 23, line)
            + '<rect x="13.5" y="13.5" width="%d" height="%d" rx="18.5" fill="url(#panel)"/>' % (w - 27, h - 26)
            + "</g>")
    return '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 %d %d"><defs>%s</defs>%s</svg>' % (gw, gh, defs, body)


def friend_assets():
    gx, gy, gw, gh, ox, oy = sign_box()
    for i in COLOURS:
        save_svg(sign_svg(i), "friend_sign_%d" % i, size=(gw, gh))
        run("magick", os.path.join(DRAW, "sign_c_%d.webp" % i), "-gravity", "center", "-crop", "%dx+0+0" % COLON_W, "+repage",
            "-define", "webp:lossless=true", "-define", "webp:method=6", os.path.join(DRAW, "sign_colon_%d.webp" % i))
    save_svg(svg450('<ellipse cx="%d" cy="412" rx="96" ry="9" fill="#5a2a3a" opacity=".26" filter="url(#b)"/>' % C,
                    '<filter id="b" x="-30%" y="-100%" width="160%" height="300%"><feGaussianBlur stdDeviation="4"/></filter>'), "friend_shadow")


def friend_awake():
    gx, gy, gw, gh, ox, oy = sign_box()
    ex, ey = model_x(EYES[0]), model_y(EYES[1])
    ew, eh = model_x(EYES[2]) - ex, model_y(EYES[3]) - ey
    ax, ay = model_x(SHOULDER[0] - ARM_REACH), model_y(SHOULDER[1] - ARM_REACH)
    arm = model_x(SHOULDER[0] + ARM_REACH) - ax
    paw = int(math.floor(PAW_CELL * MODEL + .5))

    def body(animal, i):
        f = "f_%s_%d_" % (animal, i)
        return (img(f + "a", FRAME_X, FRAME_Y, FRAME, FRAME)
                + '<Condition><Expressions><Expression name="grin"><![CDATA[%s]]></Expression></Expressions>'
                  '<Compare expression="grin">%s</Compare></Condition>' % (GRIN, img(f + "b", FRAME_X + ex, FRAME_Y + ey, ew, eh))
                + '<Group name="wave" x="%d" y="%d" width="%d" height="%d" pivotX="0.5" pivotY="0.5" angle="%d">'
                  '<Transform target="angle" value="%s" />%s</Group>' % (FRAME_X + ax, FRAME_Y + ay, arm, arm, ARM_DOWN, WAVE, img(f + "w", 0, 0, arm, arm)))

    def paws(animal, i):
        f = "f_%s_%d_" % (animal, i)
        y = oy + 5 - paw // 2
        left, right = ox + SIGN_W // 2 - GRIP - paw // 2, ox + SIGN_W // 2 + GRIP - paw // 2
        return (img(f + "l", left, y, paw, paw)
                + '<Group name="grip" x="%d" y="%d" width="%d" height="%d"><Transform target="alpha" value="255 * (1 - clamp(%s * 3, 0, 1))" />%s</Group>'
                % (right, y, paw, paw, UP, img(f + "r", 0, 0, paw, paw)))

    def board(i):
        return (img("friend_sign_%d" % i, 0, 0, gw, gh)
                + clock("h:mm", ox, oy + 59 - DIGITS // 2, SIGN_W, DIGITS, DIGITS, "sign_%d" % i))

    return "\n".join([
        img("friend_shadow"),
        '<Group name="friend_hop" x="0" y="0" width="450" height="450">',
        '    <Transform target="y" value="%s" />' % HOP,
        by_friend(body, 4),
        '    <Group name="friend_sign" x="%d" y="%d" width="%d" height="%d" pivotX="0.5" pivotY="0.5" angle="0">' % (gx, gy, gw, gh),
        '        <Transform target="angle" value="%s" />' % SWAY,
        by_colour(board, 8),
        by_friend(paws, 8),
        "    </Group>",
        "</Group>",
    ])


def friend_ambient():
    """The Friend asleep as a thin outline behind the outline of its sign: few lit pixels, and only the time."""
    grey = "#ff8a8a8a"
    paw = 34
    def mitt(x):
        return ('<Ellipse x="%d" y="%d" width="%d" height="%d"><Fill color="#ff000000" /><Stroke color="%s" thickness="2" /></Ellipse>'
                % (x - paw // 2, 5 - paw // 2 + 20, paw, paw, grey))
    return "\n".join([
        '<ListConfiguration id="friend">',
        "\n".join('    <ListOption id="%s">\n        %s\n    </ListOption>' % (a, img("amb_" + a, FRAME_X, FRAME_Y, FRAME, FRAME)) for a in ANIMALS),
        "</ListConfiguration>",
        '<PartDraw x="%d" y="%d" width="%d" height="%d">' % (SIGN_X, SIGN_Y - 20, SIGN_W, SIGN_H + 20)
        + '<RoundRectangle x="1" y="21" width="%d" height="%d" cornerRadiusX="30" cornerRadiusY="30"><Fill color="#ff000000" /><Stroke color="%s" thickness="2" /></RoundRectangle>'
        % (SIGN_W - 2, SIGN_H - 2, grey)
        + mitt(SIGN_W // 2 - GRIP) + mitt(SIGN_W // 2 + GRIP) + "</PartDraw>",
        clock("h:mm", SIGN_X, SIGN_Y + 61 - DIGITS // 2, SIGN_W, DIGITS, DIGITS, "line"),
    ])


def puffy_clock(y, size):
    """Hours, minutes and seconds on one line in the moulded digits, all in the system colour."""
    return by_colour(lambda i: clock("h:mm:ss", 0, y, 450, size, size, "puffy_%d" % i))


# The seconds ring of the Numbers face: fills clockwise over the minute, then runs off as the next one starts.
NOW_S = "([SECOND] + [MILLISECOND] * 0.001)"
RING_R, RING_W = 206, 12
LEFT = "(1 - clamp(%s / 0.6, 0, 1))" % NOW_S
RUN_OFF = "360 * (1 - %s * %s * %s)" % (LEFT, LEFT, LEFT)


def seconds_ring():
    def stroke(x, y, r, thick, colour, start, end):
        return ('<PartDraw x="%d" y="%d" width="450" height="450"><Arc centerX="%d" centerY="%d" width="%d" height="%d" startAngle="0" endAngle="360" direction="CLOCKWISE">'
                '<Transform target="startAngle" value="%s" /><Transform target="endAngle" value="%s" />'
                '<Stroke color="%s" thickness="%d" cap="ROUND" /></Arc></PartDraw>' % (x, y, C, C, 2 * r, 2 * r, start, end, colour, thick))

    def option(i):
        out, c = [], on_dial(COLOURS[i])
        for start, end in ((RUN_OFF, "360"), ("0", NOW_S + " * 6")):
            out += [stroke(2, 4, RING_R, RING_W + 4, "#18000000", start, end), stroke(2, 4, RING_R, RING_W, "#38000000", start, end),
                    stroke(0, 0, RING_R, RING_W, solid(c), start, end), stroke(0, 0, RING_R - 2, 4, "#cc" + lit(c)[3:], start, end)]
        return "".join(out)
    track = ('<PartDraw x="0" y="0" width="450" height="450"><Ellipse x="%d" y="%d" width="%d" height="%d"><Stroke color="#0f1e1b19" thickness="%d" /></Ellipse></PartDraw>'
             % (C - RING_R, C - RING_R, 2 * RING_R, 2 * RING_R, RING_W))
    return track + "\n" + by_colour(option)


def numbers_awake():
    return "\n".join([seconds_ring(), puffy_clock(185, 80)])


def dial_second():
    """The second hand, and the dot it turns on."""
    def option(i):
        return (analog("Second", "second", solid(on_dial(COLOURS[i]))).replace(" /></AnalogClock>", '><Tick duration="0.18" strength="1.0" /></SecondHand></AnalogClock>')
                + img("rivet") + disc(6, solid(on_dial(COLOURS[i]))))
    return by_colour(option)


def puffy_fonts(xml):
    """The app's moulded digits once per colour, and again in the colours of the Friend's sign, with a narrow colon."""
    cells = re.search(r'<BitmapFont name="puffy_0">(.*?)</BitmapFont>', xml, re.S).group(1)
    digits = re.findall(r'<Character name="[^"]*" resource="\w+" width="\d+" height="\d+" />', cells)
    out = []
    for i in COLOURS:
        own = [re.sub(r'(resource="font_\w+)_0"', r'\g<1>_%d"' % i, d) for d in digits]
        out.append('<BitmapFont name="puffy_%d">' % i)
        out += ["    " + d for d in own]
        out.append("</BitmapFont>")
        out.append('<BitmapFont name="sign_%d">' % i)
        out += ["    " + re.sub(r'resource="font_colon_(\d+)" width="\d+"', r'resource="sign_colon_\1" width="%d"' % COLON_W, d).replace('"font_', '"sign_') for d in own]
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
    save_svg(dial_svg(back=False), "hands_marks")
    save_svg(dial_light_svg(), "hands_light")
    save_svg(second_svg(), "hands_second")
    for name, tip, scale, arm, cuff in (("hour", 150, 1.2, 17, 36), ("min", 192, 1.0, 13, 30)):
        save_svg(sleeve_svg(tip, scale, arm), "hands_%s_arm" % name)
        save_svg(hand_svg(tip, scale, arm, cuff), "hands_%s" % name)
        save_svg(hand_svg(tip, scale, arm, cuff, ambient=True), "amb_hands_%s" % name)
    save_svg(ambient_back_svg(), "amb_hands_back")
    save_svg(ambient_pivot_svg(), "amb_hands_pivot")
    # Night: a dim crescent, awake and as an outline
    save_svg(moon_svg("#8c7c66"), "night_moon")
    save_svg(moon_svg(None, ambient=True), "amb_night_moon")
    block_fonts()
    grad_assets()
    friend_assets()
    patch_fonts()
    patch_xml({
        "friend awake": friend_awake(), "friend ambient": friend_ambient(),
        "dial second": dial_second(), "digital clock": numbers_awake(),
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
