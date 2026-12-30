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
import face_pictures as art
import face_roman as roman
import face_dot as dot_face
import face_rings as rings_face
import face_googly as googly_face
from face_contrast import BLACK, WHITE, channels, contrast, darkened, is_dark, lightened, mix, on_dial, sign_panel, tint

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
           7: "#2e7de6", 8: "#8e5be8", 9: "#ffb388", 10: "#ff4d5e", 12: "#ffdbad"}
# The candy each system colour wears its figures in: the same pairs as Candy.behind in the app. Never a brown, an olive or
# a grey, so the faces stay bright on every colour.
CANDY = {0: "#7cf0e6", 1: "#ff74b4", 2: "#5fe0c8", 3: "#ff7ab0", 4: "#6fe8b4", 5: "#a98bff", 6: "#ff7ec4", 7: "#ffe23d",
         8: "#b6f23a", 9: "#6fd3f5", 10: "#6fe8b4", 12: "#a98bff"}
ANIMALS = ["bunny", "hopper", "cat", "bear", "wolf", "cub", "calico", "pear", "sprout", "fox"]


def dim(hexcolour, k):
    r, g, b = (int(hexcolour[i:i + 2], 16) for i in (1, 3, 5))
    return "#%02x%02x%02x" % (round(r * k), round(g * k), round(b * k))


def argb(i, k=1.0):
    """System colour i as an opaque face colour, darkened to k."""
    return "#ff" + dim(COLOURS[i], k)[1:]


def ink_on(colour):
    """Marks on a colour: white on a dark one, near-black on a light one."""
    return WHITE if is_dark(colour) else "#17120b"


def candy(i):
    """System colour i's candy, as an opaque face colour."""
    return solid(CANDY[i])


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


def to_webp(png, name, *defines):
    """Encode a PNG as lossless res/drawable-nodpi/<name>.webp, keeping the file there when its pixels are the same:
    the encoder's bytes vary from run to run, and Google's checker fails one encoding of the glove's hour hand."""
    out = os.path.join(DRAW, name + ".webp")
    fresh = out + ".new.webp"
    cmd = ["magick", png, "-define", "webp:lossless=true", "-define", "webp:method=6"]
    for d in defines:
        cmd += ["-define", d]
    run(*cmd, fresh)
    if os.path.exists(out):
        same = subprocess.run(["magick", "compare", "-metric", "AE", out, fresh, "null:"], capture_output=True, text=True)
        if same.returncode == 0 and (same.stderr or same.stdout).strip().split(" ")[0] == "0":
            os.remove(fresh)
            return
    os.replace(fresh, out)


def save_svg(svg, name, px=PX, size=None):
    """Render an SVG string to lossless WebP res/drawable-nodpi/<name>.webp; size is its box in face units when it is not the whole face."""
    w, h = (px, px) if size is None else (round(size[0] * PX / 450), round(size[1] * PX / 450))
    with tempfile.TemporaryDirectory() as tmp:
        src = os.path.join(tmp, "a.svg")
        png = os.path.join(tmp, "a.png")
        with open(src, "w") as f:
            f.write(svg)
        run("rsvg-convert", "-w", str(w), "-h", str(h), "-o", png, src)
        to_webp(png, name)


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


def hand_svg(tip, glove_scale, arm_w, cuff_w, ambient=False, part=None):
    """One hand pointing at 12, pivot at the face centre. tip is the fingertip distance from the pivot.
    The awake arm is left open: sleeve_svg shows through it in the system colour.
    part is "cuff" for the arm's outline and the cuff alone, "glove" for the glove alone, None for both."""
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
    body = {"cuff": body, "glove": g, None: body + g}[part]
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
# The thousandths of the running second are [MILLISECOND]. [SECOND_MILLISECOND] is the second with its fraction, 0 to
# 59.999: read as thousandths it made every movement stand still and step once a second on the watch.
LAUNCH = '<Group name="open_app" x="0" y="0" width="450" height="450"><Launch target="com.bunnyos/com.bunnyos.MainActivity" /></Group>'
BLINK = '(([SECOND] % 5) * 1000 + [MILLISECOND]) < 160'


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
    return by_colour(lambda i: bg(solid(COLOURS[i])) + scene(True).replace("\n", "") if is_dark(COLOURS[i]) else NOTHING)


# The hour's sleeve and cuff are a little wider than the minute's, so with the two hands close together only slivers of
# them show beside the minute's. Within this many degrees of the minute hand they are left out; they fade over the next one.
HANDS_CLOSE = 12


def hour_cuff(layers, minute):
    """The hour hand's sleeve and cuff, gone while the minute hand's lie over them; minute is the minute hand's time."""
    apart = "([HOUR_0_23] %% 12 * 30 - %s * 5.5 + 540) %% 360" % minute  # 180 with the hands together
    return ('<Group name="hour_cuff" x="0" y="0" width="450" height="450">'
            '<Transform target="alpha" value="255 * (clamp(%d - %s, 0, 1) + clamp(%s - %d, 0, 1))" />%s</Group>'
            % (180 - HANDS_CLOSE, apart, apart, 180 + HANDS_CLOSE, layers))


def hands_awake():
    def option(i):
        # the system colour, solid, with its marks in ink and the arms in its candy
        ink = solid(ink_on(COLOURS[i]))
        back, arm, eye = bg(argb(i)) + img("hands_marks", tint=ink), candy(i), ink
        return (
            '%s'
            '<PartDraw x="%d" y="%d" width="30" height="30">'
            '<Ellipse x="0" y="0" width="30" height="30"><Fill color="%s" /><Stroke color="%s" thickness="3" cap="ROUND" /></Ellipse>'
            '<Ellipse x="10" y="10" width="10" height="10"><Fill color="%s" /></Ellipse></PartDraw>'
            % (back + hour_cuff(analog("Hour", "hands_hour_arm", arm) + analog("Hour", "hands_hour_cuff"), "([MINUTE] + [SECOND] / 60)")
               + analog("Hour", "hands_hour")
               + analog("Minute", "hands_min_arm", arm) + analog("Minute", "hands_min"),
               C - 15, C - 15, arm, "#ff241c2c", eye)
            + analog("Second", "hands_second", ink))
    return "\n".join([
        by_colour(option, 20),
        LAUNCH,
    ])


def hands_ambient():
    return "\n".join([
        img("amb_hands_back"),
        hour_cuff(analog("Hour", "amb_hands_hour_cuff"), "[MINUTE]"),
        '<AnalogClock x="0" y="0" width="450" height="450">'
        '<HourHand resource="amb_hands_hour" x="0" y="0" width="450" height="450" pivotX="0.5" pivotY="0.5" />'
        '<MinuteHand resource="amb_hands_min" x="0" y="0" width="450" height="450" pivotX="0.5" pivotY="0.5" />'
        '</AnalogClock>',
        img("amb_hands_pivot"),
    ])


# ---------------------------------------------------------------------------------------------------------------
# Paws: the hands are a bunny's arms. Each is a plump white arm ending in a fluffy white paw held up beans first: a
# pink pad under three toe beans, the middle toe on the hour or the minute. The fur is white on every system colour,
# shaded soft at its rim and standing on a faint shadow, so it reads on the pale colours too; nothing has a hard
# outline. A white button with one pink bean covers the pivot, and a heart in the system colour's candy floats round
# the dial once a minute, for the seconds.
# ---------------------------------------------------------------------------------------------------------------
# name: (the middle toe's distance from the pivot, the paw's half width and half length, the width of its ruff, the arm's width at the
# pivot and at the wrist). The arms are slim beside their paws; the paws' own size does not follow the arms'.
PAWS = {"hour": (150, 38, 34, 52, 28, 32), "min": (198, 31, 28, 44, 20, 24)}
PAW_TOES = [(-.56, -.42, .43), (0, -.70, .46), (.56, -.42, .43)]   # middles in the paw's half sizes, radius in half widths
PAW_FUR, PAW_RIM, PAW_HALO = "#fffdfb", "#d6bfe4", "#4a2a5c"
PAW_BEAN, PAW_BEAN_LIT = "#ff9cbc", "#ffc4d6"
PAW_HUB, PAW_HUB_BOX = 20, 58               # the button over the pivot: its radius, and the side of its picture
HEART_R, HEART_BOX = 164, 26                # the heart's distance from the pivot, and the side of its picture


def paw_shapes(rx, ry, ruff):
    """The paw as one soft shape pointing up from its middle: a round mitt, three toes bulging at the top, and a ruff
    of fur at the wrist."""
    out = ['<ellipse cx="0" cy="%.2f" rx="%.2f" ry="%.2f"/>' % (ry * .16, rx, ry * .84)]
    out += ['<circle cx="%.2f" cy="%.2f" r="%.2f"/>' % (rx * x, ry * y, rx * r) for x, y, r in PAW_TOES]
    for k in (-1, -.5, 0, .5, 1):
        out.append('<circle cx="%.2f" cy="%.2f" r="%.2f"/>' % (k * (ruff * .5 + 1), ry * .9 + (1 - k * k) * ry * .12, ruff * .2))
    return "".join(out)


def paw_place(name):
    """Where a paw's middle and the end of its arm are, up from the pivot."""
    tip, rx, ry, ruff, w0, w1 = PAWS[name]
    py = -(tip - ry * 1.16)                  # the middle toe ends at the tip
    return py, py + ry * .9                  # the arm runs in under the ruff


def paw_limb(name):
    """The arm alone, from a round end about the pivot out to the wrist."""
    tip, rx, ry, ruff, w0, w1 = PAWS[name]
    end = paw_place(name)[1]
    return "M %.1f 0 L %.1f %.1f L %.1f %.1f L %.1f 0 A %.1f %.1f 0 0 1 %.1f 0 Z" % (-w0 / 2, -w1 / 2, end, w1 / 2, end, w0 / 2, w0 / 2, w0 / 2, -w0 / 2)


def soft(uid, box, blur):
    return '<filter id="%s" filterUnits="userSpaceOnUse" %s><feGaussianBlur stdDeviation="%.2f"/></filter>' % (uid, box, blur)


def paw_arm(name, uid=""):
    """An arm pointing at 12 from the pivot at (0, 0), in its own colours: its defs and its drawing."""
    tip, rx, ry, ruff, w0, w1 = PAWS[name]
    py, end = paw_place(name)
    limb = paw_limb(name)
    shapes = paw_shapes(rx, ry, ruff)
    box = 'x="%.1f" y="%.1f" width="%.1f" height="%.1f"' % (-rx * 2.2, -ry * 2.4, rx * 4.4, ry * 4.8)
    whole = 'x="%.1f" y="%.1f" width="%.1f" height="%.1f"' % (-w1, end - 20, 2 * w1, 40 + w0 - end)
    defs = ('<linearGradient id="al%s" x1="0" x2="1" y1="0" y2="0"><stop offset="0" stop-color="#dccbe9"/><stop offset=".16" stop-color="#f8f4fb"/>'
            '<stop offset=".46" stop-color="#ffffff"/><stop offset=".84" stop-color="#f6f1fa"/><stop offset="1" stop-color="#d6c3e5"/></linearGradient>' % uid
            + '<clipPath id="pc%s">%s</clipPath>' % (uid, shapes)
            + '<mask id="pm%s" maskUnits="userSpaceOnUse" %s><rect %s fill="#fff"/><g fill="#000">%s</g></mask>' % (uid, box, box, shapes)
            + soft("pb" + uid, box, rx * .15) + soft("ph" + uid, box, 3.2) + soft("ah" + uid, whole, 3.2))
    out = [# the arm on its own faint shadow, lit along its middle
           '<path d="%s" fill="%s" opacity=".36" filter="url(#ah%s)"/>' % (limb, PAW_HALO, uid),
           '<path d="%s" fill="url(#al%s)"/>' % (limb, uid),
           '<g transform="translate(0 %.2f)">' % py,
           # the paw's shadow, which parts the white fur from a pale dial and shades the arm under the ruff
           '<g fill="%s" opacity=".4" filter="url(#ph%s)">%s</g>' % (PAW_HALO, uid, shapes),
           '<g fill="%s">%s</g>' % (PAW_FUR, shapes),
           # the fur turning away at its rim: what lies outside the paw, blurred back into it
           '<g clip-path="url(#pc%s)"><g filter="url(#pb%s)"><rect %s fill="%s" mask="url(#pm%s)"/></g></g>' % (uid, uid, box, PAW_RIM, uid)]
    for sx in (-1, 1):                       # the creases between the toes
        out.append('<path d="M %.2f %.2f Q %.2f %.2f %.2f %.2f" fill="none" stroke="#d3c0e6" stroke-width="%.2f" stroke-linecap="round"/>'
                   % (sx * rx * .29, -ry * .86, sx * rx * .31, -ry * .68, sx * rx * .25, -ry * .52, rx * .065))
    # beans: a plump three-lobed pad under three toe beans, each with a glint
    out.append('<g fill="%s"><ellipse cx="0" cy="%.2f" rx="%.2f" ry="%.2f"/><circle cx="%.2f" cy="%.2f" r="%.2f"/>'
               '<circle cx="%.2f" cy="%.2f" r="%.2f"/><circle cx="0" cy="%.2f" r="%.2f"/></g>'
               % (PAW_BEAN, ry * .36, rx * .5, ry * .3, -rx * .27, ry * .2, rx * .27, rx * .27, ry * .2, rx * .27, ry * .12, rx * .27))
    out.append('<ellipse cx="%.2f" cy="%.2f" rx="%.2f" ry="%.2f" fill="%s" transform="rotate(-24 %.2f %.2f)"/>'
               % (-rx * .24, ry * .17, rx * .14, ry * .08, PAW_BEAN_LIT, -rx * .24, ry * .17))
    for x, y, r in PAW_TOES:
        cx, cy = rx * x * .98, ry * (y + .03)
        out.append('<ellipse cx="%.2f" cy="%.2f" rx="%.2f" ry="%.2f" fill="%s" transform="rotate(%.0f %.2f %.2f)"/>'
                   % (cx, cy, rx * r * .5, rx * r * .6, PAW_BEAN, x * 34, cx, cy))
        out.append('<circle cx="%.2f" cy="%.2f" r="%.2f" fill="%s"/>' % (cx - rx * .06, cy - rx * .09, rx * .055, PAW_BEAN_LIT))
    return defs, "".join(out) + "</g>"


def paw_arm_asleep(name):
    """The arm for the always-on face: thin lines on black, black inside, so what lies over it hides it."""
    tip, rx, ry, ruff, w0, w1 = PAWS[name]
    py = paw_place(name)[0]
    shapes = paw_shapes(rx, ry, ruff)
    beans = '<ellipse cx="0" cy="%.2f" rx="%.2f" ry="%.2f"/>' % (ry * .3, rx * .46, ry * .3) + "".join(
        '<ellipse cx="%.2f" cy="%.2f" rx="%.2f" ry="%.2f" transform="rotate(%.0f %.2f %.2f)"/>'
        % (rx * x * .98, ry * (y + .03), rx * r * .5, rx * r * .6, x * 34, rx * x * .98, ry * (y + .03)) for x, y, r in PAW_TOES)
    return ('<path d="%s" fill="#000" stroke="%s" stroke-width="%g"/>' % (paw_limb(name), GREY, FINE)
            + '<g transform="translate(0 %.2f)"><g fill="%s" stroke="%s" stroke-width="%g" stroke-linejoin="round">%s</g><g fill="#000">%s</g>'
              '<g fill="none" stroke="%s" stroke-width="1.4">%s</g></g>' % (py, GREY, GREY, 2 * FINE, shapes, shapes, GREY, beans))


def paw_hub(asleep=False):
    """The button over the pivot: white fur with one pink bean; a thin ring on the always-on face."""
    r = PAW_HUB
    if asleep:
        return svg450('<circle cx="%d" cy="%d" r="%d" fill="#000" stroke="%s" stroke-width="%g"/><circle cx="%d" cy="%d" r="%.1f" fill="none" stroke="%s" stroke-width="1.4"/>'
                      % (C, C, r, GREY, FINE, C, C, r * .4, GREY))
    box = 'x="%d" y="%d" width="%d" height="%d"' % (-PAW_HUB_BOX // 2, -PAW_HUB_BOX // 2, PAW_HUB_BOX, PAW_HUB_BOX)
    defs = ('<radialGradient id="hub" cx=".5" cy=".46" r=".5"><stop offset="0" stop-color="#ffffff"/><stop offset=".68" stop-color="%s"/>'
            '<stop offset="1" stop-color="#d9c8e8"/></radialGradient>' % PAW_FUR + soft("hh", box, 3))
    return defs, ('<circle cx="0" cy="0" r="%d" fill="%s" opacity=".42" filter="url(#hh)"/><circle cx="0" cy="0" r="%d" fill="url(#hub)"/>'
                  '<circle cx="0" cy="0" r="%.1f" fill="%s"/><ellipse cx="%.1f" cy="%.1f" rx="%.1f" ry="%.1f" fill="%s" transform="rotate(-24 %.1f %.1f)"/>'
                  % (r + 1, PAW_HALO, r, r * .42, PAW_BEAN, -r * .13, -r * .15, r * .13, r * .075, PAW_BEAN_LIT, -r * .13, -r * .15))


def paws_marks_svg(colour="#fff"):
    """The dial: a plump bar at each quarter and a dot at every other hour, white for the face to tint."""
    out = []
    for h in range(12):
        x, y = math.sin(h * math.pi / 6), -math.cos(h * math.pi / 6)
        if h % 3 == 0:
            out.append('<line x1="%.2f" y1="%.2f" x2="%.2f" y2="%.2f" stroke="%s" stroke-width="10" stroke-linecap="round"/>'
                       % (C + 184 * x, C + 184 * y, C + 206 * x, C + 206 * y, colour))
        else:
            out.append('<circle cx="%.2f" cy="%.2f" r="5.2" fill="%s"/>' % (C + 198 * x, C + 198 * y, colour))
    return "".join(out)


HEART = "M 0 7 C -3 4 -9 0 -9 -4 C -9 -8.5 -3 -9.5 0 -5 C 3 -9.5 9 -8.5 9 -4 C 9 0 3 4 0 7 Z"


def heart_svg(colour="#fff"):
    """The heart, about (0, 0) and 22 wide."""
    return '<path transform="scale(1.25)" d="%s" fill="%s"/>' % (HEART, colour)


def paw_box(name):
    """The box a paw hand is drawn in, in face units (x, y, width, height): just the arm, so its picture stays small;
    the face holds the watch to 100 MB of pictures awake."""
    tip, rx, ry, ruff, w0, w1 = PAWS[name]
    w = 2 * (rx + 9)
    return C - w // 2, C - tip - 9, w, tip + 9 + w0 // 2 + 10


def cut_svg(box, body, defs=""):
    """A picture of the box (face units) out of a drawing made about the pivot."""
    return ('<svg xmlns="http://www.w3.org/2000/svg" viewBox="%d %d %d %d" width="%d" height="%d"><defs>%s</defs>'
            '<g transform="translate(%d %d)">%s</g></svg>' % (*box, box[2], box[3], defs, C, C, body))


def paw_turning(kind, name, res):
    """A paw hand turning about the face centre from its own small box."""
    x, y, w, h = paw_box(name)
    return ('<AnalogClock x="0" y="0" width="450" height="450"><%sHand resource="%s" x="%d" y="%d" width="%d" height="%d" '
            'pivotX="0.5" pivotY="%.4f" /></AnalogClock>' % (kind, res, x, y, w, h, (C - y) / h))


def paws_hub_box():
    return C - PAW_HUB_BOX // 2, C - PAW_HUB_BOX // 2, PAW_HUB_BOX, PAW_HUB_BOX


def paws_awake():
    """The heart goes round with the seconds, upright all the way."""
    turn = "%s * 0.006" % MS

    def option(i):
        heart = layer("heart", (C - HEART_BOX // 2, C - HEART_R - HEART_BOX // 2, HEART_BOX, HEART_BOX),
                      moved("angle", "0 - " + turn) + img("paws_heart", 0, 0, HEART_BOX, HEART_BOX, tint=candy(i)))
        return (bg(argb(i)) + img("paws_marks", tint=solid(ink_on(COLOURS[i])))
                + layer("seconds", (0, 0, 450, 450), moved("angle", turn) + heart)
                + paw_turning("Hour", "hour", "paws_hour") + paw_turning("Minute", "min", "paws_min") + img("paws_hub", *paws_hub_box()))
    return "\n".join([by_colour(option, 20), LAUNCH])


def paws_ambient():
    return "\n".join([
        img("amb_hands_back"),
        paw_turning("Hour", "hour", "amb_paws_hour"),
        paw_turning("Minute", "min", "amb_paws_min"),
        img("amb_paws_hub"),
    ])


def paws_assets():
    for name in PAWS:
        defs, arm = paw_arm(name)
        save_svg(cut_svg(paw_box(name), arm, defs), "paws_%s" % name, size=paw_box(name)[2:])
        save_svg(cut_svg(paw_box(name), paw_arm_asleep(name)), "amb_paws_%s" % name, size=paw_box(name)[2:])
    defs, hub = paw_hub()
    save_svg(cut_svg(paws_hub_box(), hub, defs), "paws_hub", size=(PAW_HUB_BOX, PAW_HUB_BOX))
    save_svg(paw_hub(asleep=True), "amb_paws_hub")
    save_svg(svg450(paws_marks_svg()), "paws_marks")
    half = HEART_BOX // 2
    save_svg(cut_svg((C - half, C - half, HEART_BOX, HEART_BOX), heart_svg()), "paws_heart", size=(HEART_BOX, HEART_BOX))


def paws_scene(i, hour, minute, second):
    """The awake face in system colour i as one drawing, the hands turned to the angles given: what the watch puts
    together from the pictures, for the chooser's pictures and for looking at the art."""
    at = lambda inner, angle=0: '<g transform="translate(%d %d) rotate(%g)">%s</g>' % (C, C, angle, inner)
    hour_arm, min_arm, hub = paw_arm("hour", "h"), paw_arm("min", "m"), paw_hub()
    a = math.radians(second)
    parts = ['<rect width="450" height="450" fill="%s"/>' % COLOURS[i], paws_marks_svg(ink_on(COLOURS[i])),
             '<g transform="translate(%.2f %.2f)">%s</g>' % (C + HEART_R * math.sin(a), C - HEART_R * math.cos(a), heart_svg(CANDY[i])),
             at(hour_arm[1], hour), at(min_arm[1], minute), at(hub[1])]
    return svg450("".join(parts), hour_arm[0] + min_arm[0] + hub[0])


def paws_previews():
    """The app's chooser pictures at ten past ten in every colour, and the system picker's round one, in the first colour."""
    faces = os.path.join(ROOT, "app/src/main/assets/faces")
    for i in COLOURS:
        with tempfile.TemporaryDirectory() as tmp:
            src, png = os.path.join(tmp, "a.svg"), os.path.join(tmp, "a.png")
            open(src, "w").write(paws_scene(i, 305, 60, 215))
            run("rsvg-convert", "-w", "320", "-h", "320", "-o", png, src)
            run("magick", png, "-define", "webp:method=6", "-quality", "90", os.path.join(faces, "paws_%d.webp" % i))
            if i == 0:
                run("magick", png, "-resize", "200x200", "(", "-size", "200x200", "xc:black", "-fill", "white", "-draw",
                    "circle 99.5,99.5 99.5,0", ")", "-compose", "multiply", "-composite", "-define", "webp:method=6",
                    "-quality", "90", os.path.join(DRAW, "icon_paws.webp"))


def big_awake():
    def option(i):
        c = COLOURS[i]
        dark = is_dark(c)
        ink = label = ink_on(c)
        return "".join([
            bg(solid(c)),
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
    def option(i):
        ink = solid(ink_on(COLOURS[i]))
        return (bg(argb(i)) + img("night_moon", tint=candy(i)) + time_row(150, 120, 88, ink)
                + '<PartText x="100" y="274" width="250" height="40"><Text align="CENTER">'
                '<Font family="SYNC_TO_DEVICE" size="28" color="%s">' % ink
                + '<Template>%s %d<Parameter expression="[DAY_OF_WEEK_S]" /><Parameter expression="[DAY]" /></Template></Font></Text></PartText>')
    return "\n".join([by_colour(option), LAUNCH])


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
        to_webp(png, name)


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
    def block(box, c, paper):
        # a candy that is nearly the paper's own colour gets an edge
        return rect(*box, solid(c)) if contrast(c, paper) > 1.2 else rect(*box, solid(c), 0, "#55000000", 2)

    def strip(i):
        c = CANDY[i]
        back, ink = (darkened(c, WHITE), WHITE) if is_dark(c) else (BLACK, lightened(c, BLACK))
        return rect(72, 342, 306, 42, solid(back)) + time_row(342, 42, 34, solid(ink)).replace(
            'x="0" y="342" width="450"', 'x="84" y="342" width="180"').replace('align="CENTER" x="0" y="0" width="450"', 'align="START" x="0" y="0" width="180"')
    parts = [by_colour(lambda i: bg(argb(i)) + "".join(block(box, CANDY[i], COLOURS[i]) for box in (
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
        to_webp(png, name, "webp:exact=true")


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
    """The bowl over the system colour: a pale wash of white in the light, taking on more of the colour as the light
    falls away, with a soft highlight where the wall meets the floor on the lit side and a hair of light on the rim.
    Only white is laid on the colour, never black, so a warm colour never turns brown."""
    v, t, away = bowl_light(x, y)
    colour = .21 + .79 * (1 - v) ** 1.25              # how much of the system colour shows
    shine = .20 * math.exp(-((t - .655) / .032) ** 2) * away ** 3 + .10 * smooth(.975, 1.0, t) * away ** 2
    alpha = .6 * (1.0 - colour)                       # a wash, so the system colour still leads
    return 1.0, alpha + (1 - alpha) * shine


def deep_pixel(x, y):
    """The same bowl for a dark system colour, which shows in full: the light on it, and only a breath of shade."""
    v, t, away = bowl_light(x, y)
    shade = .25 * (1.0 - v ** 1.1)
    shine = .16 * math.exp(-((t - .655) / .032) ** 2) * away ** 3 + .14 * smooth(.95, 1.0, t) * away ** 2
    total = shade + (1 - shade) * shine
    return (shine / total if total else 0.0), total


def edge_alpha(x, y, length):
    """The soft shadow either side of an edge of the wedge pointing at 12, gone before the edge ends."""
    dx, up = x - C, C - y
    return .16 * math.exp(-(dx / 7.0) ** 2) * smooth(-7.0, 7.0, up) * (1.0 - smooth(length * .55, length, up))


def shade_pixel(x, y, trail):
    """The wedge's shade, minute edge at 12, white for the face to tint: full on the wall along the edge, which is
    crisp, and falling away round the bowl past the hour, clockwise when trail is 1; on the floor only a breath of it."""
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
    # a hair of the wedge along the edge on the floor, so a hand is left when the two meet and the wedge closes
    hair = crisp * (1 - wall) * (1.0 - smooth(1.5, 2.5, r * math.sin(math.radians(min(max(a, 0.0), 90.0)))))
    # all white, for the face to tint in the wedge's own candy: no grey and no black shadow, which turn a yellow olive
    return 1.0, hair + (1 - hair) * alpha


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
        # the wedge from hand to hand in the Friend's candy, its glow on the wall falling away from the minute
        deep = candy(i)
        return ('<Condition><Expressions><Expression name="before"><![CDATA[%s > 180]]></Expression></Expressions>'
                '<Compare expression="before">%s</Compare><Default>%s</Default></Condition>'
                % (AHEAD, turning("grad_shade_on", MINUTE_A, deep), turning("grad_shade_back", MINUTE_A, deep))
                + sector_arc(FLOOR_R / 2, FLOOR_R, candy(i)) + disc(8, solid(ink_on(COLOURS[i]))))

    def bowl(i):
        # the bowl's gradient is built from the system colour itself: a white wash in the light, the colour round the wall
        return bg(argb(i)) + img("grad_bowl_deep" if is_dark(COLOURS[i]) else "grad_bowl")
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
        # the system colour, solid; faint tracks of ink, and the hours and minutes running round them in its candy
        ink = ink_on(COLOURS[i])
        track = "#2e" + ink[1:]
        return "".join([
            bg(argb(i)),
            arc(MIN_R, TRACK_W - 16, track, "360"), arc(HOUR_R, TRACK_W - 16, track, "360"),
            arc(MIN_R, TRACK_W - 16, candy(i), "clamp([MINUTE] * 6, 2, 360)"),
            arc(HOUR_R, TRACK_W - 16, candy(i), "clamp((([HOUR_0_23] % 12) * 60 + [MINUTE]) * 0.5, 2, 360)"),
            disc(8, solid(ink))])
    return "\n".join([by_colour(option, 0), LAUNCH])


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
T6 = "(([SECOND] % 6) * 1000 + [MILLISECOND])"
HOP = "0 - 9 * sin(clamp(%s, 0, 450) * 0.0069813)" % T6                                   # a little jump every six seconds
SWAY = "1.5 * sin((([SECOND] % 4) * 1000 + [MILLISECOND]) * 0.0015708)"           # the sign rocks, four seconds a turn
NOW_M = "([SECOND] + [MILLISECOND] * 0.001)"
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
    """A chunky moulded board in system colour i's candy with a dark panel, on which every candy reads, lit from above."""
    c = CANDY[i]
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


# The captain: "the friend holding that banner watch face, when u move the watch, the friend should move also". The
# Friend leans and slides the way the watch is tipped (from its feet), wobbles when it is shaken, and the sign it holds
# follows a beat later, on a slower spring, so it swings behind. Its eyes are drawn into its pictures, so they cannot
# turn on their own here. FRIEND_LEAN is degrees per m/s2 of tilt, FRIEND_SLIDE face units per m/s2, both clamped.
FRIEND_LEAN, FRIEND_LEAN_MAX = 2.0, 13
FRIEND_SLIDE, FRIEND_SLIDE_MAX = 5.0, 30
FRIEND_FEET = 412 / 450
FRIEND_SPRING = ("0.7", "0.3 1.6 0.5 0.9")
SIGN_SPRING = ("1.3", "0.35 1.5 0.55 0.95")


def friend_lean():
    wobble = "10 * %s * sin(%s * 0.031)" % (SHAKE.removesuffix(AGAIN), MS)
    return "(clamp(0 - [ACCELEROMETER_X] * %g, 0 - %d, %d) + %s) * %s%s" % (FRIEND_LEAN, FRIEND_LEAN_MAX, FRIEND_LEAN_MAX, wobble, FELT, AGAIN)


def friend_slide():
    return "clamp(0 - [ACCELEROMETER_X] * %g, 0 - %d, %d) * %s%s" % (FRIEND_SLIDE, FRIEND_SLIDE_MAX, FRIEND_SLIDE_MAX, FELT, AGAIN)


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
        by_colour(lambda i: bg(argb(i))),
        img("friend_shadow"),
        '<Group name="friend_lean" x="0" y="0" width="450" height="450" pivotX="0.5" pivotY="%.4f">' % FRIEND_FEET,
        moved("angle", friend_lean(), FRIEND_SPRING) + moved("x", friend_slide(), FRIEND_SPRING),
        '<Group name="friend_hop" x="0" y="0" width="450" height="450">',
        '    <Transform target="y" value="%s" />' % HOP,
        by_friend(body, 4),
        '    <Group name="friend_sign" x="%d" y="%d" width="%d" height="%d" pivotX="0.5" pivotY="0.5" angle="0">' % (gx, gy, gw, gh),
        '        <Transform target="angle" value="%s" />' % SWAY,
        # the sign swings behind the Friend: it is held level against the lean on the very spring of the lean, and
        # tips with it on a slower one of its own, so it catches up late and a little less far
        '    <Group name="sign_still" x="0" y="0" width="%d" height="%d" pivotX="0.5" pivotY="0.5">' % (gw, gh),
        moved("angle", "0 - (%s)" % friend_lean().removesuffix(AGAIN) + AGAIN, FRIEND_SPRING),
        '    <Group name="sign_lag" x="0" y="0" width="%d" height="%d" pivotX="0.5" pivotY="0.5">' % (gw, gh),
        moved("angle", "0.8 * (%s)" % friend_lean().removesuffix(AGAIN) + AGAIN, SIGN_SPRING),
        by_colour(board, 8),
        by_friend(paws, 8),
        "    </Group>",
        "    </Group>",
        "    </Group>",
        "</Group>",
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


# ---------------------------------------------------------------------------------------------------------------
# Water: the face is a round glass half full of the system colour, and the watch's own movement moves it.
#
# A Watch Face Format face has no code, so the physics is in the formulas. The accelerometer gives the level the water
# wants and how hard the watch is shaken; an Animation carries the drawing there from wherever it is, and starts again
# whenever the wish changes. Its curve runs past the new level, back under it and home: the slosh. The runtime reads the
# sensor only while the face is awake and on show, but then for every look: it listens for all that the app-choice slot
# could draw.
#
# A watch is turned in two ways. Lifting one end of the forearm leans the face to the side: x, and the surface turns to
# stay level with the world. Rolling the wrist tips 12 o'clock towards the eye or away from it: y, which leans nothing
# to the side, so there the water runs up the face or down it. Rolling the wrist is what a hand does first.
# ---------------------------------------------------------------------------------------------------------------
WATER_LEVEL = 246               # the still surface on a wrist held up to be read, in face units
WATER_LOW = 304                 # and in always-on, where it lies clear of the digits
WATER_TIME = (220, 106)         # the middle of the digits and their height: the surface cuts through them
WAVE_H = 16                     # half the height of a wave at scale 1
CALM, STORM = .55, 2.4          # how tall the waves stand on still water and on shaken water
WAVES = (("water_front", 300, 3000, 0), ("water_back", 240, 4000, 1))    # picture, wave length, ms for one to pass, phase
WAVE_BOX = 1000                 # the turning layers are this wide, centred on the face, so that no corner shows
WAVE_IMG = (780, 150)
OUT = (WAVE_BOX - 450) // 2
FORCE = "sqrt({0}X] * {0}X] + {0}Y] * {0}Y] + {0}Z] * {0}Z])".format("[ACCELEROMETER_")
# No pull at all is a sensor that has not spoken yet, not a fall.
FELT = "clamp(%s, 0, 1)" % FORCE
# The runtime can drop the last reading of a movement, and looks again only when a source changes: the second is one.
AGAIN = " + 0 * [SECOND]"
# The surface stays level with the world. Lying flat the watch has no downhill: the 3 keeps the water from spinning there.
TILT = "deg(atan([ACCELEROMETER_X] / (clamp([ACCELEROMETER_Y], 0, 10) + 3)))" + AGAIN
# How far the water runs down the face, in face units: none on a wrist held up to be read (y is 6 of the 9.8), a little
# down on a watch stood upright, and far up when 12 o'clock is tipped away.
RISE, SINK = 70, 24
HEAVE = "clamp(([ACCELEROMETER_Y] - 6) * 6, 0 - %d, %d) * %s" % (RISE, SINK, FELT) + AGAIN
# A still watch feels 9.8. A shake or a quick turn is whatever it feels beyond that.
SHAKE = "clamp((abs(%s - 9.8) - 0.6) / 2.5, 0, 1) * %s" % (FORCE, FELT) + AGAIN
SLOSH = ("2", "0.25 3 0.5 -0.6")            # seconds, and the curve: over by a quarter, then well under, then still
SLOW_SLOSH = ("2.8", "0.25 2.6 0.5 -0.8")   # the water behind follows later
CALMING = ("1.6", "0.2 0.6 0.4 1")
FALLING = ("1.4", "0.2 0.6 0.4 1")
# Splashes: where one leaves the water (0 is the middle), how far it drifts, how high it flies, its size and its ms
DROPS = ((-120, -70, 150, 18, 1000), (-30, -25, 205, 13, 1200), (45, 40, 170, 20, 1000), (120, 60, 125, 12, 750),
         (-75, 50, 115, 10, 1500), (85, -45, 190, 14, 1250))


def wave_svg(length, phase):
    """A strip of waves over a deep fill, white so the face can tint it."""
    w, h = WAVE_IMG
    top = lambda x: WAVE_H + 3 - WAVE_H * (.78 * math.sin(math.tau * x / length + phase) + .22 * math.sin(2 * math.tau * x / length + 1 + phase))
    return ('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 %d %d"><path d="M0 %d %s L%d %dZ" fill="#fff"/></svg>'
            % (w, h, h, " ".join("L%d %.2f" % (x, top(x)) for x in range(0, w + 1, 3)), w, h))


def moved(target, value, animation=None):
    if not animation:
        return '<Transform target="%s" value="%s" />' % (target, value)
    return ('<Transform target="%s" value="%s"><Animation duration="%s" interpolation="CUBIC_BEZIER" controls="%s" /></Transform>'
            % (target, value, *animation))


def tilted(name, inner, slosh=SLOSH, extra=""):
    """A layer that turns about the middle of the face to keep the water level, and in it one that runs up the face and
    down it; the amount of water never changes."""
    return ('<Group name="%s" x="%d" y="%d" width="%d" height="%d" pivotX="0.5" pivotY="0.5"%s>%s\n'
            '<Group name="heave" x="0" y="0" width="%d" height="%d">%s\n%s\n</Group>\n</Group>'
            % (name, -OUT, -OUT, WAVE_BOX, WAVE_BOX, extra, moved("angle", TILT, slosh), WAVE_BOX, WAVE_BOX, moved("y", HEAVE, slosh), inner))


def water(name, wave, body, slosh=SLOSH, extra=""):
    """One body of water: travelling waves, taller the harder the watch is shaken, over a plain fill. body(strip, fill)
    colours the two."""
    res, length, ms, _ = wave
    w, h = WAVE_IMG
    up = WAVE_H + 3
    top = OUT + WATER_LEVEL
    strip = ('<Group name="waves" x="0" y="%d" width="%d" height="%d" pivotX="0.5" pivotY="%.5f">%s<PartImage x="%d" y="0" width="%d" height="%d" tintColor="TINT">%s<Image resource="%s" /></PartImage></Group>'
             % (top - up, WAVE_BOX, h, up / h, moved("scaleY", "%g + %g * %s" % (CALM, STORM - CALM, SHAKE), CALMING),
                OUT - 15, w, h, moved("x", "%d - (%s %% %d) * %g" % (OUT - 15, MS, ms, length / ms)), res))
    deep = top + 44     # under the deepest trough, over the foot of the flattest strip
    return tilted(name, body(lambda c: strip.replace("TINT", c) + rect(0, deep, WAVE_BOX, WAVE_BOX - deep, c)), slosh, extra)


def water_colours(i):
    """The water, system colour i's candy, and the water behind it, a paler wash of the same candy."""
    return candy(i), solid(mix(CANDY[i], WHITE, 40))


def air_font(i):
    return "fat_white" if is_dark(COLOURS[i]) else "fat_ink"


def water_font(i):
    return "fat_white" if is_dark(CANDY[i]) else "fat_ink"


def water_drops():
    """Each drop runs its own arc all the time; the whole spray is as big as the shake, so on still water there is none."""
    h = 260
    def spray(i):
        out = []
        for k, (x, drift, high, size, ms) in enumerate(DROPS):
            p = "(((%s + %d) %% %d) / %d)" % (MS, k * 370, ms, ms)
            out.append('<PartDraw x="0" y="0" width="%d" height="%d">%s%s<Ellipse x="0" y="0" width="%d" height="%d"><Fill color="%s" /></Ellipse></PartDraw>'
                       % (size, size, moved("x", "%d + %d * %s" % (WAVE_BOX // 2 + x - size // 2, drift, p)),
                          moved("y", "%d - %d * %s * (1 - %s)" % (h, 4 * high, p, p)), size, size, water_colours(i)[0]))
        return "".join(out)
    grow = "".join(moved(t, "sqrt(%s)" % SHAKE.removesuffix(AGAIN) + AGAIN, FALLING) for t in ("scaleX", "scaleY"))
    return tilted("spray", '<Group name="drops" x="0" y="%d" width="%d" height="%d" pivotX="0.5" pivotY="%.5f">%s\n%s\n</Group>'
                  % (OUT + WATER_LEVEL - h, WAVE_BOX, h + 40, h / (h + 40), grow, by_colour(spray)))


def water_time(font):
    return fat_digits(*WATER_TIME, font)


def under_water(i):
    """What the water shows of the time: in the ink that reads on the candy."""
    return water_time(water_font(i))


def water_awake():
    front, back = WAVES
    shade = lambda k: lambda paint: by_colour(lambda i: paint(water_colours(i)[k]))
    return "\n".join([
        by_colour(lambda i: bg(argb(i))),
        water("water_behind", back, shade(1), SLOW_SLOSH),
        water_drops(),
        by_colour(lambda i: water_time(air_font(i))),
        water("water", front, shade(0)),
        # the time again as it reads on the water, cut to the water's own shape
        '<Group name="under_water" x="0" y="0" width="450" height="450">',
        water("water_shape", front, lambda paint: paint("#ffffffff"), extra=' renderMode="MASK"'),
        by_colour(under_water),
        "</Group>",
        # digits in one ink over air and water stay whole: drawn last, they have no seam where the water crosses them
        by_colour(lambda i: water_time(air_font(i)) if air_font(i) == water_font(i) else ""),
        LAUNCH,
    ])


# The asleep surface: two thin staggered curves fading towards the edges, as AsleepWater.waves in the app
# (from, to, y, amplitude, length, phase), in face units; drawn white into a strip the face tints in the dim candy.
SLEEP_WAVES = [(40, 410, WATER_LOW, 5, 150, 0.0), (95, 355, WATER_LOW + 15, 4, 150, math.pi)]
SLEEP_TOP, SLEEP_H = WATER_LOW - 15, 50


def water_sleep_svg():
    paths, grads = [], []
    for k, (x0, x1, y, amp, length, phase) in enumerate(SLEEP_WAVES):
        n = int((x1 - x0) / 6)
        pts = ["%.1f,%.2f" % (x0 + (x1 - x0) * i / n, y - SLEEP_TOP + amp * math.sin(2 * math.pi * (x0 + (x1 - x0) * i / n) / length + phase))
               for i in range(n + 1)]
        grads.append('<linearGradient id="g%d" gradientUnits="userSpaceOnUse" x1="%d" y1="0" x2="%d" y2="0">'
                     '<stop offset="0" stop-color="#fff" stop-opacity="0"/><stop offset=".3" stop-color="#fff"/>'
                     '<stop offset=".7" stop-color="#fff"/><stop offset="1" stop-color="#fff" stop-opacity="0"/></linearGradient>' % (k, x0, x1))
        paths.append('<polyline points="%s" fill="none" stroke="url(#g%d)" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round"/>'
                     % (" ".join(pts), k))
    return ('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 450 %d"><defs>%s</defs>%s</svg>' % (SLEEP_H, "".join(grads), "".join(paths)))


def water_ambient():
    """The water lies still, in outline as every face is asleep: a soft rolling wave, two thin staggered curves in its
    dim candy fading towards the edges, under the time in outline (as LiveWater.drawAmbient in the app). The captain
    found one thin line looked bad. Few pixels lit, so it can stay on all day."""
    def water(i):
        return img("amb_water_waves", 0, SLEEP_TOP, 450, SLEEP_H, tint=solid(mix(CANDY[i], "#000000", 52)))
    return "\n".join([by_colour(water), water_time("fat_line")])


# The analogue Water (the captain: "make an anologue version of the water watch face"): the same glass and water, with
# hour and minute hands instead of the digits, white with a dark edge so they read over the glass and under the water
# alike, as WaterHands in the app. (length from the middle, width)
WATER_HANDS = {"hour": (100, 24), "min": (152, 17), "sec": (172, 6)}
WATER_HAND_TAIL, WATER_HAND_EDGE, WATER_HAND_CAP = 16, 4, 14
WATER_HAND_INK = "#2a2023"


def water_hand_box(name):
    length, width = WATER_HANDS[name]
    half = width // 2 + WATER_HAND_EDGE + 2
    return (C - half, C - length - half, 2 * half, length + WATER_HAND_TAIL + 2 * half)


def water_hand_svg(name, asleep=False):
    length, width = WATER_HANDS[name]
    x, y, w, h = water_hand_box(name)
    line = lambda colour, thick: ('<path d="M %d %d L %d %d" stroke="%s" stroke-width="%g" stroke-linecap="round"/>'
                                  % (C, C + WATER_HAND_TAIL, C, C - length, colour, thick))
    body = line(GREY, width) + line("#000", width - 4) if asleep else line(WATER_HAND_INK, width + 2 * WATER_HAND_EDGE) + line("#fff", width)
    return '<svg xmlns="http://www.w3.org/2000/svg" viewBox="%d %d %d %d" width="%d" height="%d">%s</svg>' % (x, y, w, h, w, h, body)


def water_hands_assets():
    for name in WATER_HANDS:
        save_svg(water_hand_svg(name), "waterhands_%s" % name, size=water_hand_box(name)[2:])
        if name != "sec":  # asleep, no second hand
            save_svg(water_hand_svg(name, asleep=True), "amb_waterhands_%s" % name, size=water_hand_box(name)[2:])


def water_hands_cap(ring, middle):
    r = WATER_HAND_CAP
    return ('<PartDraw x="%d" y="%d" width="%d" height="%d"><Ellipse x="0" y="0" width="%d" height="%d"><Fill color="%s" /></Ellipse>'
            '<Ellipse x="6" y="6" width="%d" height="%d"><Fill color="%s" /></Ellipse></PartDraw>'
            % (C - r, C - r, 2 * r, 2 * r, 2 * r, 2 * r, ring, 2 * r - 12, 2 * r - 12, middle))


# The captain: "for water hands the water should react to the hands". The face has no simulation, so where each hand
# meets the still surface two flat rings spread and fade, worked out from the hand's angle and the tilt; under the
# waterline the hands take on a little of the water's colour (WaterHands in the app, where the water really moves round them).
WATER_HAND_ANGLES = {"hour": "(([HOUR_0_23] % 12) + [MINUTE] / 60) * 30", "min": "([MINUTE] + [SECOND] / 60) * 6",
                     "sec": "([SECOND] + [MILLISECOND] / 1000) * 6"}
WATER_HAND_UNDER = 30           # percent of the water's colour in a hand under it
RING_MS, RING_ALPHA = 1400, 150


def water_hand_rings():
    """In the tilted frame the surface is level, WATER_LEVEL down the face: a hand at angle a to the frame's 12 meets it
    at d = WATER_LEVEL - C below the middle, at x = C - d tan(a), if it points down far enough to reach."""
    d = WATER_LEVEL - C
    y = OUT + WATER_LEVEL
    out = []
    for name, (length, _) in WATER_HANDS.items():
        a = "rad(%s - (%s))" % (WATER_HAND_ANGLES[name], TILT)
        reach = "(cos(%s) &lt; %.4f)" % (a, -d / length)
        x = "(%d - %d * tan(%s))" % (OUT + C, d, a)
        for k in range(2):
            p = "(((([SECOND] * 1000 + [MILLISECOND]) + %d) %% %d) / %d)" % (k * RING_MS // 2, RING_MS, RING_MS)
            r = "(8 + 34 * %s)" % p
            out.append('<Group name="ring" x="0" y="%d" width="%d" height="40" alpha="0">%s<PartDraw x="0" y="0" width="%d" height="40">'
                       '<Ellipse x="0" y="12" width="16" height="16">%s%s%s%s<Stroke color="#ffffffff" thickness="2.4" /></Ellipse></PartDraw></Group>'
                       % (y - 20, WAVE_BOX, moved("alpha", "%s * %d * (1 - %s)" % (reach, RING_ALPHA, p)), WAVE_BOX,
                          moved("x", "%s - %s" % (x, r)), moved("width", "2 * %s" % r),
                          moved("y", "20 - 0.22 * %s" % r), moved("height", "0.44 * %s" % r)))
    return tilted("water_rings", "\n".join(out))


def water_hands_set(tint=None):
    hands = [roman.turning(kind, "waterhands_%s" % name, water_hand_box(name), tint)
             for kind, name in (("Hour", "hour"), ("Minute", "min"), ("Second", "sec"))]
    hands[2] = hands[2].replace(' /></AnalogClock>', '><Sweep frequency="15" /></SecondHand></AnalogClock>')
    return "".join(hands) + water_hands_cap(solid(WATER_HAND_INK), tint or "#ffffffff")


def water_hands_awake():
    front, back = WAVES
    shade = lambda k: lambda paint: by_colour(lambda i: paint(water_colours(i)[k]))
    return "\n".join([
        by_colour(lambda i: bg(argb(i))),
        water("water_behind", back, shade(1), SLOW_SLOSH),
        water_drops(),
        water("water", front, shade(0)),
        water_hand_rings(),
        water_hands_set(),
        # the hands again where they are under water, a little of its colour in them, cut to the water's own shape
        '<Group name="hands_under" x="0" y="0" width="450" height="450">',
        water("water_shape", front, lambda paint: paint("#ffffffff"), extra=' renderMode="MASK"'),
        by_colour(lambda i: water_hands_set(solid(mix(WHITE, CANDY[i], WATER_HAND_UNDER)))),
        "</Group>",
        LAUNCH,
    ])


def water_hands_scene(g, i, hour=10, minute=10):
    """The face at a time, as one picture: for the app's chooser. The water lies still at its level."""
    def surface(level, phase, colour):
        top = lambda x: level - WAVE_H * .5 * (.78 * math.sin(math.tau * x / 300 + phase) + .22 * math.sin(2 * math.tau * x / 300 + 1 + phase))
        return '<path d="M0 450 %s L450 450Z" fill="%s"/>' % (" ".join("L%d %.2f" % (x, top(x)) for x in range(0, 451, 5)), colour)
    behind = mix(CANDY[i], WHITE, 40)
    body = '<rect width="450" height="450" fill="%s"/>' % COLOURS[i] + surface(WATER_LEVEL - 6, 1, behind) + surface(WATER_LEVEL, 0, CANDY[i])
    inner = lambda name: water_hand_svg(name).split(">", 1)[1].rsplit("</svg>", 1)[0]
    body += '<g transform="rotate(%.2f %d %d)">%s</g>' % ((hour % 12 + minute / 60) * 30, C, C, inner("hour"))
    body += '<g transform="rotate(%.2f %d %d)">%s</g>' % (minute * 6, C, C, inner("min"))
    body += '<circle cx="%d" cy="%d" r="%d" fill="%s"/><circle cx="%d" cy="%d" r="%d" fill="#fff"/>' % (C, C, WATER_HAND_CAP, WATER_HAND_INK, C, C, WATER_HAND_CAP - 6)
    return svg450(body)


def water_hands_ambient():
    """Asleep: the rolling wave of the Water, and the hands in thin outline."""
    def water(i):
        return img("amb_water_waves", 0, SLEEP_TOP, 450, SLEEP_H, tint=solid(mix(CANDY[i], "#000000", 52)))
    return "\n".join([by_colour(water), roman.turning("Hour", "amb_waterhands_hour", water_hand_box("hour")),
                      roman.turning("Minute", "amb_waterhands_min", water_hand_box("min")), water_hands_cap(solid(GREY), "#ff000000")])


# ---------------------------------------------------------------------------------------------------------------
# Egg, Bunny, Caterpillar and Fish: flat pictures (face_pictures.py) on the system colour, and the time in fat digits.
# Their small movements are formulas of the seconds; every period goes into a minute, so nothing jumps at its end.
# ---------------------------------------------------------------------------------------------------------------
MS = "([SECOND] * 1000 + [MILLISECOND])"
FINE = 1.8                                  # the always-on outline, in face units


def swing(seconds, size, shift=0):
    """There and back once every so many seconds."""
    return "%g * sin(%s * %.7f + %g)" % (size, MS, math.tau / (seconds * 1000), shift)


def layer(name, box, inner, pivot=(.5, .5)):
    return '<Group name="%s" x="%d" y="%d" width="%d" height="%d" pivotX="%.4f" pivotY="%.4f">%s</Group>' % (name, *box, *pivot, inner)


def pivot_at(sheet, point, box):
    x, y = sheet.unit(*point)
    return (x - box[0]) / box[2], (y - box[1]) / box[3]


def deep(c):
    """A dark, rich shade of the colour that can be read on it."""
    h, _, s = colorsys.rgb_to_hls(*(v / 255 for v in channels(c)))
    return darkened("#%02x%02x%02x" % tuple(round(v * 255) for v in colorsys.hls_to_rgb(h, .17, min(s, .7))), c)


def far(a, b):
    """How different two colours look: their distance in CIE Lab, about 100 from black to white."""
    def lab(colour):
        r, g, b = (v / 255 / 12.92 if v / 255 <= .04045 else ((v / 255 + .055) / 1.055) ** 2.4 for v in channels(colour))
        f = [v ** (1 / 3) if v > .008856 else 7.787 * v + 16 / 116 for v in (
            (.4124 * r + .3576 * g + .1805 * b) / .9505, .2126 * r + .7152 * g + .0722 * b, (.0193 * r + .1192 * g + .9505 * b) / 1.089)]
        return 116 * f[1] - 16, 500 * (f[0] - f[1]), 200 * (f[1] - f[2])
    return math.dist(lab(a), lab(b))


def fat_digits(y, height, font):
    cell = art.digit_cell("0")[1]
    size = round(height * cell / 100)
    return clock("h:mm", 0, y - size // 2, 450, size, size, font)


def fat_fonts():
    """The digits in ink, in white, as outlines, and in the deep shade of every colour."""
    fonts = {"fat_ink": art.INK, "fat_white": WHITE, "fat_line": None}
    fonts.update({"fat_%d" % i: deep(c) for i, c in COLOURS.items()})
    return fonts


def fat_name(font, ch):
    return "%s_%s" % (font, "colon" if ch == ":" else ch)


def fat_font_xml():
    out = []
    for font in fat_fonts():
        out.append('<BitmapFont name="%s">' % font)
        out += ['    <Character name="%s" resource="%s" width="%d" height="%d" />' % (ch, fat_name(font, ch), *art.digit_cell(ch)) for ch in art.DIGITS]
        out.append("</BitmapFont>")
    return "\n".join(out)


FULL_BOX = (0, 0, 450, 450)
YOLK_BOX, HUM_BOX = (145, 241, 160, 156), (211, 324, 28, 38)
EAR_BOX, EYES_BOX, PAWS_BOX = (224, 78, 160, 126), (168, 196, 98, 26), (102, 238, 224, 50)
HEAD_BOX, HEAD_EYES_BOX = (48, 80, 72, 100), (66, 130, 46, 20)
APPLE_BOX = (192, 8, 74, 80)
FISH_BOX, TAIL_BOX, WAVE_SIZE = (146, 252, 168, 168), (100, 300, 72, 92), (640, 30)
BODY_D = round(2 * art.BODY_R * art.GARDEN.k)
FISH_Y, WATER_TOP = 196, 104
# skin and fins, the first pair that stands off the sea and the sky
FISHES = (("#ff8c1f", "#fa4a2b"), ("#ffd23a", "#fff3c9"), ("#ff7aa8", "#ffd1e1"))
WAVE_LONG = 150


def wave_strip():
    w, h = WAVE_SIZE
    top = lambda x: 10 - 6.5 * math.sin(math.tau * x / WAVE_LONG) - 1.5 * math.sin(2 * math.tau * x / WAVE_LONG + 1)
    return ('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 %d %d"><path d="M0 %d %s L%d %dZ" fill="#fff"/></svg>'
            % (w, h, h, " ".join("L%d %.2f" % (x, top(x)) for x in range(0, w + 1, 2)), w, h))


def still_wave():
    d = " ".join("%s%d %.2f" % ("L" if x else "M", x, WATER_TOP + 6.5 - 5 * math.sin(math.tau * x / WAVE_LONG)) for x in range(36, 415, 3))
    return svg450('<path d="M%s" fill="none" stroke="%s" stroke-width="%g" stroke-linecap="round"/>' % (d[1:], GREY, FINE))


def picture_assets():
    for font, colour in fat_fonts().items():
        for ch in art.DIGITS:
            save_svg(art.digit_svg(ch, colour), fat_name(font, ch), size=art.digit_cell(ch))

    def cut(name, sheet, box, shapes):
        save_svg(sheet.cut(box, shapes), name, size=box[2:])

    def asleep(name, sheet, shapes):
        save_svg(sheet.cut(FULL_BOX, shapes, FINE), name)
    cut("egg_white", art.EGG, FULL_BOX, art.EGG_WHITE)
    cut("egg_yolk", art.EGG, YOLK_BOX, art.YOLK_BODY)
    cut("egg_hum", art.EGG, HUM_BOX, art.HUM)
    asleep("amb_egg", art.EGG, art.EGG_WHITE + art.YOLK)
    cut("bunny_ear", art.BUNNY, EAR_BOX, art.BUNNY_EAR)
    cut("bunny_head", art.BUNNY, FULL_BOX, art.BUNNY_HEAD)
    cut("bunny_eyes", art.BUNNY, EYES_BOX, art.BUNNY_EYES)
    cut("bunny_shut", art.BUNNY, EYES_BOX, art.BUNNY_ASLEEP)
    cut("bunny_paws", art.BUNNY, PAWS_BOX, art.BUNNY_PAWS)
    asleep("amb_peek", art.BUNNY, art.BUNNY_EAR + art.BUNNY_HEAD + art.BUNNY_ASLEEP)
    save_svg(art.BUNNY.cut(PAWS_BOX, art.BUNNY_PAWS[:2], FINE), "amb_peek_paws", size=PAWS_BOX[2:])
    cut("garden_apple", art.GARDEN, APPLE_BOX, art.APPLE)
    cut("garden_head", art.GARDEN, HEAD_BOX, art.HEAD)
    cut("garden_eyes", art.GARDEN, HEAD_EYES_BOX, art.HEAD_EYES)
    cut("garden_shut", art.GARDEN, HEAD_EYES_BOX, art.HEAD_ASLEEP)
    body = [art.ellipse(fill, x, y, art.BODY_R) for x, y, fill in reversed(art.BODY)]
    asleep("amb_garden", art.GARDEN, art.APPLE + body + art.HEAD + art.HEAD_ASLEEP)
    for name, length, wide, colour in (("hour", 122, 26, art.SOIL), ("min", 152, 21, art.SOIL)):
        bar = '<line x1="225" y1="225" x2="225" y2="%d" stroke="%s" stroke-width="%g" stroke-linecap="round"/>'
        end = C - length + wide / 2
        save_svg(svg450(bar % (end, colour, wide)), "garden_" + name)
        save_svg(svg450(bar % (end, GREY, wide) + bar % (end, "#000", wide - 2 * FINE)), "amb_garden_" + name)
    for k, (skin, fin) in enumerate(FISHES):
        cut("fish_body_%d" % k, art.POND, FISH_BOX, art.fish_body(skin, fin))
        cut("fish_tail_%d" % k, art.POND, TAIL_BOX, art.fish_tail(fin))
    asleep("amb_fish", art.POND, art.fish_tail("#f00") + art.fish_body("#f80", "#f00"))
    save_svg(still_wave(), "amb_fish_wave")
    save_svg(wave_strip(), "fish_wave", size=WAVE_SIZE)


def blinking(every, at, shut, opened):
    """Eyes that close for a moment once every so many seconds."""
    return ('<Condition><Expressions><Expression name="shut"><![CDATA[(%s + %d) %% %d < 170]]></Expression></Expressions>'
            '<Compare expression="shut">%s</Compare><Default>%s</Default></Condition>' % (MS, (every - at) * 1000, every * 1000, shut, opened))


def lies_on(i, light_font):
    """Backdrop and digits of a face that lies on the system colour, by the rule of every such face."""
    c = COLOURS[i]
    return (c, "fat_white") if is_dark(c) else (c, light_font)


# The Egg's googly eyes: where they sit on the yolk (face units), how big they are, and how far a pupil can roll in one.
EGG_EYES = ((196, 306), (254, 306))
EGG_EYE_R, EGG_PUPIL_R = 17, 8
EGG_ROLL = EGG_EYE_R - EGG_PUPIL_R - 1.5
# A pupil falls the way the watch is held down and swings past it, back, and settles: each reading starts the swing
# again from wherever the pupil is, which is what gives it its weight. A shake rattles it. The captain: "egg watch face
# eyes, dont follow movement enough": a small lean (about 15 degrees) takes a pupil all the way to the edge of its eye,
# the swing is quick, and its overshoot is small enough to stay in the white.
EGG_ROLLING = ("0.6", "0.3 1.0 0.5 1.1")   # eases out with a little swing past: smooth however often a reading restarts it
EGG_GAIN = 4.2      # a quarter of g in the face's plane (about 15 degrees off flat) takes a pupil all the way out
EGG_REACH = 0.86    # the farthest a pupil goes as a share of EGG_ROLL, leaving room for the swing past


def googly_eyes(origin):
    """White eyes with an ink rim, and in each a pupil that rolls with the pull of the watch, in the yolk's own frame."""
    ox, oy = origin
    # leaning, a pupil goes most of the way; the rattle and the swing past take it the rest, never out of the white
    reach = EGG_ROLL * EGG_REACH
    # a shake jiggles them, in a group of its own inside the lean: never so far that the two together leave the white
    rattle = lambda shift: "%g * %s * sin(%s * 0.0377 + %g)" % (EGG_ROLL * .2, SHAKE, MS, shift)
    # the pupil falls the way gravity pulls in the face's own plane: its direction is that of the pull, and it goes all
    # the way once the face leans about 15 degrees off flat (a quarter of g in the plane)
    pull = "sqrt([ACCELEROMETER_X] * [ACCELEROMETER_X] + [ACCELEROMETER_Y] * [ACCELEROMETER_Y] + 0.09)"
    lean = lambda axis, sign: ("%s[ACCELEROMETER_%s] / %s * %g * clamp(%s * %g, 0, 1)" % (sign, axis, pull, reach, pull, EGG_GAIN / 9.8))
    x = "%s * %s%s" % (lean("X", "0 - "), FELT, AGAIN)
    y = "%s * %s%s" % (lean("Y", ""), FELT, AGAIN)
    disc = lambda cx, cy, r, fill, rim="": ('<PartDraw x="%g" y="%g" width="%g" height="%g"><Ellipse x="0" y="0" width="%g" height="%g">'
                                            '<Fill color="%s" />%s</Ellipse></PartDraw>' % (round(cx - r), round(cy - r), 2 * r, 2 * r, 2 * r, 2 * r, fill, rim))
    whites = "".join(disc(cx - ox, cy - oy, EGG_EYE_R, "#ffffffff", '<Stroke color="%s" thickness="3" />' % solid(INK)) for cx, cy in EGG_EYES)
    pupils = "".join(disc(cx - ox, cy - oy, EGG_PUPIL_R, solid(INK)) for cx, cy in EGG_EYES)
    jiggle = ('<Group name="rattle" x="0" y="0" width="%d" height="%d">%s%s%s</Group>'
              % (YOLK_BOX[2], YOLK_BOX[3], moved("x", rattle(0) + AGAIN), moved("y", rattle(1.7) + AGAIN), pupils))
    return whites + ('<Group name="pupils" x="0" y="0" width="%d" height="%d">%s%s%s</Group>'
                     % (YOLK_BOX[2], YOLK_BOX[3], moved("x", x, EGG_ROLLING), moved("y", y, EGG_ROLLING), jiggle))


def egg_awake():
    breath = swing(5, .03)
    box = lambda b, o: (b[0] - o[0], b[1] - o[1], b[2], b[3])
    hum = layer("hum", box(HUM_BOX, YOLK_BOX), moved("scaleX", "0.92 + " + swing(5, .12, 1)) + moved("scaleY", "0.9 + " + swing(5, .16, 1))
                + img("egg_hum", 0, 0, *HUM_BOX[2:]))

    def option(i):
        back, font = lies_on(i, "fat_ink")
        return bg(solid(back)) + fat_digits(129, 98, font)
    return "\n".join([
        by_colour(option), img("egg_white"),
        layer("yolk", YOLK_BOX, moved("scaleX", "1 + " + breath) + moved("scaleY", "1 + " + breath) + img("egg_yolk", 0, 0, *YOLK_BOX[2:]) + hum
              + googly_eyes(YOLK_BOX[:2]),
              pivot_at(art.EGG, art.YOLK_AT, YOLK_BOX)),
        LAUNCH])


def egg_ambient():
    return "\n".join([img("amb_egg"), fat_digits(129, 98, "fat_line")])


BUNNY_Y, BUNNY_H = 320, 106


def bunny_awake():
    """It ducks a little behind the digits it holds on to, blinks, and twitches the floppy ear."""
    twitch = "0 - 7 * sin(clamp(%s %% 6000 - 4200, 0, 700) * 0.0134640)" % MS
    return "\n".join([
        by_colour(lambda i: bg(argb(i))),
        '<Group name="peek" x="0" y="0" width="450" height="450">' + moved("y", "1.5 + " + swing(4, 1.5)),
        layer("ear", EAR_BOX, moved("angle", twitch) + img("bunny_ear", 0, 0, *EAR_BOX[2:]), pivot_at(art.BUNNY, art.EAR_ROOT, EAR_BOX)),
        img("bunny_head"), blinking(5, 2, img("bunny_shut", *EYES_BOX), img("bunny_eyes", *EYES_BOX)),
        "</Group>",
        by_colour(lambda i: fat_digits(BUNNY_Y, BUNNY_H, "fat_%d" % i)), img("bunny_paws", *PAWS_BOX), LAUNCH])


def bunny_ambient():
    return "\n".join([img("amb_peek"), fat_digits(BUNNY_Y, BUNNY_H, "fat_line"), img("amb_peek_paws", *PAWS_BOX)])


def garden_dot(hour, colour, r=8):
    a = hour * math.pi / 6
    return rect(C + 187 * math.sin(a) - r, C - 187 * math.cos(a) - r, 2 * r, 2 * r, colour).replace("Rectangle", "Ellipse")


DOTS = (1, 2, 3, 4, 5, 6, 7, 11)            # the apple is twelve, and the caterpillar lies over eight to ten
HUB_R = 23


def garden_awake():
    """A pale dial of the colour, on which the greens and the red always show."""
    def creep(k):
        # a ripple from tail to head bunches the body up and stretches it again
        return moved("angle", swing(4, 2.2, -.8 * k))
    def segment(fill, i):
        # on a green the greens would melt into it: the body takes the colour's candy and a paler wash of it instead
        if far(fill, COLOURS[i]) > 40:
            return fill
        return CANDY[i] if fill == art.LIME else mix(CANDY[i], WHITE, 35)
    parts = [by_colour(lambda i: bg(argb(i)) + "".join(garden_dot(h, solid(ink_on(COLOURS[i]))) for h in DOTS))] + [img("garden_apple", *APPLE_BOX)]
    for k, (x, y, fill) in reversed(list(enumerate(art.BODY, 1))):
        ux, uy = art.GARDEN.unit(x, y)
        parts.append(layer("body", FULL_BOX, creep(k) + by_colour(lambda i: rect(ux - BODY_D / 2, uy - BODY_D / 2, BODY_D, BODY_D, solid(segment(fill, i))).replace("Rectangle", "Ellipse"))))
    parts.append(layer("head", FULL_BOX, creep(0) + img("garden_head", *HEAD_BOX)
                       + blinking(5, 3, img("garden_shut", *HEAD_EYES_BOX), img("garden_eyes", *HEAD_EYES_BOX))))
    return "\n".join(parts + [analog("Hour", "garden_hour"), analog("Minute", "garden_min"), disc(HUB_R, "#fff999ab"), LAUNCH])


def garden_ambient():
    hub = rect(C - HUB_R, C - HUB_R, 2 * HUB_R, 2 * HUB_R, "#ff000000", 0, solid(GREY), 2).replace("Rectangle", "Ellipse")
    return "\n".join([garden_dot(h, solid(GREY), 3) for h in DOTS] + [img("amb_garden"), analog("Hour", "amb_garden_hour"), analog("Minute", "amb_garden_min"), hub])


def sea(c):
    """The water under a sky of the system colour: the colour deeper and richer, or on a dark colour lighter."""
    if is_dark(c):
        return mix(c, WHITE, 42)
    h, light, s = colorsys.rgb_to_hls(*(v / 255 for v in channels(c)))
    return "#%02x%02x%02x" % tuple(round(v * 255) for v in colorsys.hls_to_rgb(h, max(.3, min(light * .66, .5)), max(s, .6)))


def fish_digits(i):
    """The time lies in the sea: white where white reads on it, else ink."""
    return "fat_white" if contrast(WHITE, sea(COLOURS[i])) >= 2.6 else "fat_ink"


def fish_awake():
    """A sky of the system colour over a sea that goes with it. The app runs the water as a live simulation (LiveFish):
    the group named pond is its water and the group named swim the fish it carries."""
    def pond(i):
        water = sea(COLOURS[i])
        w, h = WAVE_SIZE
        strip = ('<PartImage x="0" y="%d" width="%d" height="%d" tintColor="%s">%s<Image resource="fish_wave" /></PartImage>'
                 % (WATER_TOP - 4, w, h, solid(water), moved("x", "0 - (%s %% 10000) * %g" % (MS, WAVE_LONG / 10000))))
        return layer("pond", FULL_BOX, bg(solid(COLOURS[i])) + strip + rect(0, WATER_TOP + h - 6, 450, 450, solid(water)))

    def fish(i):
        water, sky = sea(COLOURS[i]), COLOURS[i]
        k = next((n for n, pair in enumerate(FISHES) if min(far(c, water) for c in pair) > 30 and far(pair[0], sky) > 18), 1)
        return (layer("tail", TAIL_BOX, moved("angle", swing(2, 7)) + img("fish_tail_%d" % k, 0, 0, *TAIL_BOX[2:]), pivot_at(art.POND, art.TAIL_ROOT, TAIL_BOX))
                + img("fish_body_%d" % k, *FISH_BOX))

    def bubble(x, r, late):
        # up from the mouth, growing clear and gone before the digits
        p = "(((%s + %d) %% 5000) / 5000)" % (MS, late)
        return ('<Group name="bubble" x="%d" y="0" width="%d" height="%d">' % (x - r, 2 * r, 2 * r)
                + moved("y", "%d - 62 * %s" % (332 - r, p)) + moved("alpha", "255 * clamp(%s * 8, 0, 1) * clamp((1 - %s) * 5, 0, 1)" % (p, p))
                + rect(0, 0, 2 * r, 2 * r, "#ffffffff").replace("Rectangle", "Ellipse") + "</Group>")
    return "\n".join([
        by_colour(pond), by_colour(lambda i: fat_digits(FISH_Y, 108, fish_digits(i))),
        '<Group name="swim" x="0" y="0" width="450" height="450">' + moved("y", swing(6, 4)), bubble(320, 9, 0), bubble(333, 13, 2500),
        by_colour(fish), "</Group>",
        LAUNCH])


def fish_ambient():
    return "\n".join([img("amb_fish_wave"), fat_digits(FISH_Y, 108, "fat_line"), img("amb_fish")])


def seconds_ring():
    def stroke(x, y, r, thick, colour, start, end):
        return ('<PartDraw x="%d" y="%d" width="450" height="450"><Arc centerX="%d" centerY="%d" width="%d" height="%d" startAngle="0" endAngle="360" direction="CLOCKWISE">'
                '<Transform target="startAngle" value="%s" /><Transform target="endAngle" value="%s" />'
                '<Stroke color="%s" thickness="%d" cap="ROUND" /></Arc></PartDraw>' % (x, y, C, C, 2 * r, 2 * r, start, end, colour, thick))

    def option(i):
        out, c = [], CANDY[i]
        for start, end in ((RUN_OFF, "360"), ("0", NOW_S + " * 6")):
            out += [stroke(2, 4, RING_R, RING_W + 4, "#18000000", start, end), stroke(2, 4, RING_R, RING_W, "#38000000", start, end),
                    stroke(0, 0, RING_R, RING_W, solid(c), start, end), stroke(0, 0, RING_R - 2, 4, "#cc" + lit(c)[3:], start, end)]
        return "".join(out)
    def track(i):
        return ('<PartDraw x="0" y="0" width="450" height="450"><Ellipse x="%d" y="%d" width="%d" height="%d"><Stroke color="#2e%s" thickness="%d" /></Ellipse></PartDraw>'
                              % (C - RING_R, C - RING_R, 2 * RING_R, 2 * RING_R, ink_on(COLOURS[i])[1:], RING_W))
    return by_colour(track) + "\n" + by_colour(option)


def numbers_awake():
    return "\n".join([seconds_ring(), puffy_clock(185, 80)])


def digital_back():
    """The Numbers face's plate: the system colour, solid."""
    return by_colour(lambda i: bg(argb(i)))


def dial_back():
    """The Dial's plate: the system colour, solid, with the marks the app draws (white, to tint) in ink."""
    return by_colour(lambda i: bg(argb(i)) + img("dial_analog", tint=solid(ink_on(COLOURS[i]))))


def dial_second():
    """The second hand, and the dot it turns on."""
    def option(i):
        return (analog("Second", "second", candy(i)).replace(" /></AnalogClock>", '><Tick duration="0.18" strength="1.0" /></SecondHand></AnalogClock>')
                + img("rivet") + disc(6, candy(i)))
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
    patch_xml({"fonts": font_xml(), "fat fonts": fat_font_xml(), "puffy fonts": puffy_fonts(open(XML).read())})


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
    # the hour's cuff is a layer of its own: see hour_cuff
    for name, part, tip, scale, arm, cuff in (("hour", "glove", 150, 1.2, 17, 36), ("hour_cuff", "cuff", 150, 1.2, 17, 36),
                                              ("min", None, 192, 1.0, 13, 30)):
        if part != "cuff":
            save_svg(sleeve_svg(tip, scale, arm), "hands_%s_arm" % name)
        save_svg(hand_svg(tip, scale, arm, cuff, part=part), "hands_%s" % name)
        save_svg(hand_svg(tip, scale, arm, cuff, ambient=True, part=part), "amb_hands_%s" % name)
    save_svg(ambient_back_svg(), "amb_hands_back")
    save_svg(ambient_pivot_svg(), "amb_hands_pivot")
    # Paws: a bunny's white arms and paws for hands
    paws_assets()
    paws_previews()
    # Roman: I to XII round the dial
    roman.assets(sys.modules[__name__])
    roman.previews(sys.modules[__name__])
    # Dot and Rings: the captain's two reference clocks, in the system colour
    for face in (dot_face, rings_face, googly_face):
        face.assets(sys.modules[__name__])
        face.previews(sys.modules[__name__])
    # Night: a dim crescent, awake and as an outline
    save_svg(moon_svg("#ffffff"), "night_moon")      # white, for the face to tint in the colour's candy
    save_svg(moon_svg(None, ambient=True), "amb_night_moon")
    block_fonts()
    grad_assets()
    for name, length, _, phase in WAVES:
        save_svg(wave_svg(length, phase), name, size=WAVE_IMG)
    save_svg(water_sleep_svg(), "amb_water_waves", size=(450, SLEEP_H))
    water_hands_assets()
    dot_face.previews(sys.modules[__name__], "water_hands", water_hands_scene, icon="waterhands")
    friend_assets()
    picture_assets()
    patch_fonts()
    patch_xml({
        "friend awake": friend_awake(), "friend ambient": friend_ambient(),
        "dial second": dial_second(), "digital clock": numbers_awake(), "dial back": dial_back(), "digital back": digital_back(),
        "hands awake": hands_awake(), "hands ambient": hands_ambient(),
        "paws awake": paws_awake(), "paws ambient": paws_ambient(),
        "roman awake": roman.awake(sys.modules[__name__]), "roman ambient": roman.ambient(sys.modules[__name__]),
        "dot awake": dot_face.awake(sys.modules[__name__]), "dot ambient": dot_face.ambient(sys.modules[__name__]),
        "rings awake": rings_face.awake(sys.modules[__name__]), "rings ambient": rings_face.ambient(sys.modules[__name__]),
        "waterhands awake": water_hands_awake(), "waterhands ambient": water_hands_ambient(),
        "googly awake": googly_face.awake(sys.modules[__name__]), "googly ambient": googly_face.ambient(sys.modules[__name__]),
        "big awake": big_awake(), "big ambient": big_ambient(),
        "night awake": night_awake(), "night ambient": night_ambient(),
        "amber awake": amber_awake(), "amber ambient": amber_ambient(),
        "blocks awake": blocks_awake(), "blocks ambient": blocks_ambient(),
        "rows awake": rows_awake(), "rows ambient": rows_ambient(),
        "mond awake": mond_awake(), "mond ambient": mond_ambient(),
        "gradient awake": gradient_awake(), "gradient ambient": gradient_ambient(),
        "orbit awake": orbit_awake(), "orbit ambient": orbit_ambient(),
        "water awake": water_awake(), "water ambient": water_ambient(),
        "egg awake": egg_awake(), "egg ambient": egg_ambient(),
        "peek awake": bunny_awake(), "peek ambient": bunny_ambient(),
        "garden awake": garden_awake(), "garden ambient": garden_ambient(),
        "fish awake": fish_awake(), "fish ambient": fish_ambient(),
    })
    print("watch face styles written")
    run(sys.executable, os.path.join(ROOT, "tools/generate-face-choice.py"))


if __name__ == "__main__":
    main()
