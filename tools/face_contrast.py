"""How a watch face keeps its marks readable on, or in, any system colour.

A light colour keeps the face's own scheme: dark ink on the colour, or the colour on a dark backdrop. A dark colour turns
the face round: white marks on the colour itself. Either way the mark or its backdrop is then moved, a hundredth at a
time, until the two are at least MIN apart.

FaceContrast.kt is the same arithmetic for the parts the app draws; FaceContrastTest holds the two together.
"""
MIN = 4.5             # WCAG contrast of text
DARK = .25            # relative luminance below which ink on the colour gives way to white
WHITE, BLACK = "#ffffff", "#000000"
DIAL = "#dcd3c4"      # the cream dial at its darkest (ClockPalette.DIAL_SHADE)


def channels(colour):
    return [int(colour[i:i + 2], 16) for i in (1, 3, 5)]


def luminance(colour):
    """WCAG relative luminance, 0 for black to 1 for white."""
    r, g, b = (v / 255 / 12.92 if v / 255 <= .04045 else ((v / 255 + .055) / 1.055) ** 2.4 for v in channels(colour))
    return .2126 * r + .7152 * g + .0722 * b


def contrast(a, b):
    low, high = sorted((luminance(a), luminance(b)))
    return (high + .05) / (low + .05)


def is_dark(colour):
    return luminance(colour) < DARK


def mix(colour, other, percent):
    """The colour with percent of other in it."""
    return "#%02x%02x%02x" % tuple((a * (100 - percent) + b * percent + 50) // 100 for a, b in zip(channels(colour), channels(other)))


def until(colour, towards, against):
    steps = (mix(colour, towards, p) for p in range(101))
    return next((c for c in steps if contrast(c, against) >= MIN), towards)


def darkened(colour, against):
    """The colour, only as much darker as it takes to stand off a light one."""
    return until(colour, BLACK, against)


def lightened(colour, against):
    """The colour, only as much lighter as it takes to stand off a dark one."""
    return until(colour, WHITE, against)


def tint(colour):
    """Almost white, with a breath of the colour."""
    return mix(colour, WHITE, 88)


def on_dial(colour):
    """The colour for a mark on the cream dial."""
    return darkened(colour, DIAL)


SIGN_PANEL = "#3a2b42"          # the lightest part of the Friend's sign


def sign_panel(colour):
    """What the time on the Friend's sign lies on."""
    return darkened(mix(colour, BLACK, 20), tint(colour)) if is_dark(colour) else SIGN_PANEL
