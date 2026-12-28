"""The flat pictures of the Egg, Bunny, Caterpillar and Fish watch faces, and the fat digits they share, as plain SVG.

Every picture is a list of shapes, so one drawing serves twice: in its colours while the watch is awake, and as thin grey
outlines for always-on. Coordinates are those of the captain's 1254 px sheet of four faces; each Sheet says where its
face lies on it, and cuts pictures out of it by their box in face units.
"""
import math

GREY = "#8c8c8c"
INK = "#1b1512"


def shape(tag, fill, stroke=None, width=0, **at):
    return tag, fill, stroke, width, at


def ellipse(fill, cx, cy, rx, ry=None, **more):
    return shape("ellipse", fill, cx=cx, cy=cy, rx=rx, ry=ry or rx, **more)


def path(fill, d, **more):
    return shape("path", fill, d=d, **more)


def line(colour, d, width):
    return shape("path", None, colour, width, d=d)


def svg_of(shapes, outline=None):
    """The shapes in their colours, or black with a grey edge of the width outline. Small solid ones (eyes) stay dots."""
    out = []
    for tag, fill, stroke, width, at in shapes:
        if outline and fill:
            fill, stroke, width = (GREY, None, 0) if fill == INK else ("#000", GREY, outline)
        elif outline:
            stroke = GREY
            width = min(width, outline * 1.3)
        out.append('<%s %s fill="%s"%s/>' % (tag, " ".join('%s="%s"' % (k, v) for k, v in at.items()), fill or "none",
                   ' stroke="%s" stroke-width="%.2f" stroke-linecap="round" stroke-linejoin="round"' % (stroke, width) if stroke else ""))
    return "".join(out)


class Sheet:
    def __init__(self, cx, cy, radius):
        self.cx, self.cy, self.k = cx, cy, 225 / radius

    def unit(self, x, y):
        """A point of the sheet in face units."""
        return 225 + (x - self.cx) * self.k, 225 + (y - self.cy) * self.k

    def cut(self, box, shapes, outline=None):
        """The part of the picture in box (x, y, width, height in face units); outline is in face units too."""
        x, y, w, h = box
        return ('<svg xmlns="http://www.w3.org/2000/svg" viewBox="%.3f %.3f %.3f %.3f">%s</svg>'
                % (self.cx + (x - 225) / self.k, self.cy + (y - 225) / self.k, w / self.k, h / self.k,
                   svg_of(shapes, outline / self.k if outline else None)))


def smooth_loop(points):
    """A closed path through the points without a corner."""
    n = len(points)
    d = "M%.1f %.1f" % points[0]
    for i in range(n):
        a, b, c, e = (points[(i + k) % n] for k in (-1, 0, 1, 2))
        d += " C%.1f %.1f %.1f %.1f %.1f %.1f" % (b[0] + (c[0] - a[0]) / 6, b[1] + (c[1] - a[1]) / 6,
                                                  c[0] - (e[0] - b[0]) / 6, c[1] - (e[1] - b[1]) / 6, *c)
    return d + "Z"


# ---------------------------------------------------------------------------------------------------------------
# The digits, 100 high: fat round strokes and ovals, with counters as small as they can be and still be seen.
# Each is (width, strokes as (path, width), ovals, holes), ovals and holes as (cx, cy, rx, ry).
# ---------------------------------------------------------------------------------------------------------------
DIGITS = {
    "0": (77, [], [(38.5, 50, 38.5, 50)], [(38.5, 50, 11, 22)]),
    "1": (57, [("M17 30 Q31 28 39.5 18 V82.5", 35)], [], []),
    "2": (74, [("M19 30 Q22 16 38 16 Q57 16 57 32 Q57 46 40 58 L21 80", 32), ("M21 83 H57", 34)], [], []),
    "3": (72, [("M18 19 Q26 15 35 15 Q54 15 54 30 Q54 45 34 48 Q56 50 56 67 Q56 84.5 36 84.5 Q25 84.5 17 79", 31)], [], []),
    "4": (77, [("M45 17.5 L17.5 60 H59.5", 34), ("M51 17.5 V82.5", 35)], [], [(35, 44, 4.5, 6.5)]),
    "5": (74, [("M57 16 H26 L22 46 Q30 42 38 42 Q58 42 58 62 Q58 84 36 84 Q24 84 16 78", 31)], [], []),
    "6": (75, [("M48 17 Q28 30 22 54", 34)], [(37.5, 66, 37.5, 34)], [(38.5, 68, 9, 10)]),
    "7": (70, [("M17 18 H53 Q38 48 33 82", 34)], [], []),
    "8": (76, [], [(38, 27.5, 34, 27.5), (38, 69, 38, 31)], [(38, 28.5, 7.5, 7.5), (38, 69.5, 8.5, 8.5)]),
    "9": (75, [("M27 83 Q47 70 53 46", 34)], [(37.5, 34, 37.5, 34)], [(36.5, 32, 9, 10)]),
    ":": (30, [], [(15, 32, 14, 14), (15, 70, 14, 14)], []),
}
DIGIT_GAP, DIGIT_PAD = 4, 2


def digit_cell(ch):
    """Width and height of a digit's cell; the gap to the next digit is in it."""
    return DIGITS[ch][0] + DIGIT_GAP, 100 + 2 * DIGIT_PAD


def digit_svg(ch, colour):
    """One digit, or with no colour its grey outline on black."""
    _, strokes, ovals, holes = DIGITS[ch]
    w, h = digit_cell(ch)

    def body(fill, inset, mask=""):
        return ("<g%s>" % mask
                + "".join('<path d="%s" fill="none" stroke="%s" stroke-width="%.2f" stroke-linecap="round" stroke-linejoin="round"/>' % (d, fill, s - 2 * inset) for d, s in strokes)
                + "".join('<ellipse cx="%.2f" cy="%.2f" rx="%.2f" ry="%.2f" fill="%s"/>' % (x, y, a - inset, b - inset, fill) for x, y, a, b in ovals) + "</g>")

    def mask(name, grow):
        return ('<mask id="%s" maskUnits="userSpaceOnUse" x="-5" y="-5" width="120" height="120"><rect x="-5" y="-5" width="120" height="120" fill="#fff"/>%s</mask>'
                % (name, "".join('<ellipse cx="%.2f" cy="%.2f" rx="%.2f" ry="%.2f" fill="#000"/>' % (x, y, a + grow, b + grow) for x, y, a, b in holes)))
    inner = body(colour, 0, ' mask="url(#a)"') if colour else body(GREY, 0, ' mask="url(#a)"') + body("#000", 2.2, ' mask="url(#b)"')
    return ('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 %d %d"><defs>%s%s</defs><g transform="translate(%.1f %d)">%s</g></svg>'
            % (w, h, mask("a", 0), mask("b", 2.2), DIGIT_GAP / 2, DIGIT_PAD, inner))


# ---------------------------------------------------------------------------------------------------------------
# Egg
# ---------------------------------------------------------------------------------------------------------------
EGG = Sheet(312.5, 315.5, 307)
EGG_WHITE = [path("#ffffff", smooth_loop([
    (340, 261), (398, 283), (436, 338), (481, 371), (532, 400), (541, 450), (500, 500), (447, 533), (414, 583), (348, 605),
    (284, 593), (226, 571), (166, 566), (124, 528), (122, 478), (120, 424), (97, 378), (118, 317), (170, 293), (232, 298), (285, 274)]))]
YOLK_AT = (312, 444)
YOLK_BODY = [ellipse("#ffb000", *YOLK_AT, 102, 98)]
# asleep the eyes are shut in a smile; awake they are googly eyes of their own (generate-watchface-styles.py)
YOLK = YOLK_BODY + [line(INK, "M257 431 Q274 450 290 431", 7), line(INK, "M335 431 Q352 450 369 431", 7)]
HUM = [ellipse(INK, 313, 476, 13.5, 20)]

# ---------------------------------------------------------------------------------------------------------------
# Bunny. The floppy ear is a picture of its own, to twitch about its root.
# ---------------------------------------------------------------------------------------------------------------
BUNNY = Sheet(937.5, 317.5, 309)
FUR = "#fffafa"
EAR_ROOT = (972, 232)
BUNNY_EAR = [path(FUR, "M936 200 C955 152 988 127 1030 127 C1097 127 1149 194 1149 240 C1149 268 1131 283 1109 283 "
                       "C1070 283 1058 246 1026 209 L1000 262 L950 262 Z")]
BUNNY_HEAD = [path(FUR, "M838 236 C796 172 793 52 855 52 C914 52 909 146 908 214 Z"),
              path(FUR, "M919 193 C1012 193 1057 258 1057 314 C1057 358 1004 377 919 377 C834 377 781 358 781 314 C781 258 826 193 919 193Z"),
              ellipse("#ffb9c6", 846, 322, 21, 17), ellipse("#ffb9c6", 1007, 322, 21, 17),
              line(INK, "M915.5 312.5 L937 331.5", 6), line(INK, "M937 312.5 L915.5 331.5", 6)]
BUNNY_EYES = [ellipse(INK, 878, 296, 10.5), ellipse(INK, 974, 296, 10.5)]
BUNNY_ASLEEP = [line(INK, "M866 296 Q878 306 890 296", 6), line(INK, "M962 296 Q974 306 986 296", 6)]
BUNNY_PAWS = [ellipse("#e2d8de", x, 370, 32.5, 29.5) for x in (806, 1039)] + [ellipse("#ffffff", x, 369, 30.5, 27.5) for x in (806, 1039)]

# ---------------------------------------------------------------------------------------------------------------
# Caterpillar, curled along the left edge at one distance from the middle, so that it can creep round it
# ---------------------------------------------------------------------------------------------------------------
GARDEN = Sheet(309.5, 939.5, 303)
TWIG, SOIL = "#2a2522", "#2a2522"
APPLE = [path("#eb4036", "M313 686 C324 677 355 676 355 708 C355 734 338 750 326 750 C319 750 317 746 313 746 C309 746 307 750 300 750 "
                         "C288 750 270 734 270 708 C270 676 302 677 313 686Z"),
         line("#7a4522", "M313 681 Q311 671 306 664", 12),
         path("#5fb13a", "M325 674 C326 655 342 648 360 651 C359 667 344 679 325 674Z"), line("#5fb13a", "M313 681 Q320 678 328 672", 4)]
LIME, LEAF = "#cdde50", "#5fb13a"
BODY_R = 41
# from the neck to the tail, evenly round the middle of the face, ending clear of the dot at seven
BODY = [(GARDEN.cx + 237 * math.sin(math.radians(a)), GARDEN.cy - 237 * math.cos(math.radians(a)), LEAF if k % 2 else LIME)
        for k, a in enumerate((283, 268.5, 254, 239.5, 225.5))]
HEAD = [line(TWIG, "M121 790 V762", 6.5), line(TWIG, "M141 796 L155 772", 6.5), ellipse(TWIG, 121, 761, 9.5), ellipse(TWIG, 157, 770, 9.5),
        ellipse(LEAF, 119, 827, 45), line(INK, "M111 837 Q122 849 132 839", 5)]
HEAD_EYES = [ellipse(INK, 108, 822, 7.5), ellipse(INK, 139, 825, 7.5)]
HEAD_ASLEEP = [line(INK, "M100 822 Q108 829 116 822", 5), line(INK, "M131 825 Q139 832 147 825", 5)]

# ---------------------------------------------------------------------------------------------------------------
# Fish
# ---------------------------------------------------------------------------------------------------------------
POND = Sheet(936, 939.5, 310)
TAIL_ROOT = (846, 1104)
BUBBLES = [(1067, 1062, 12), (1083, 1022, 18)]


def fish_tail(fin):
    return [path(fin, "M858 1078 C846 1052 818 1048 800 1050 C776 1053 768 1076 776 1090 C780 1098 786 1101 790 1104 "
                      "C784 1108 777 1114 774 1124 C770 1146 786 1158 804 1157 C826 1156 846 1148 858 1128Z")]


def fish_body(skin, fin):
    return [path(fin, "M872 1034 C868 1004 882 986 906 986 C926 986 940 998 946 1018 Z"),
            path(fin, "M1024 1096 C1030 1080 1042 1079 1049 1085 C1055 1092 1050 1098 1045 1099 C1051 1101 1056 1108 1049 1115 C1041 1120 1030 1116 1024 1102Z"),
            ellipse(skin, 934, 1104, 100, 98), ellipse(INK, 998, 1083, 10.5),
            path(fin, "M911 1121 C926 1114 944 1113 958 1116 C964 1117 962 1123 959 1130 C953 1146 943 1156 932 1156 C918 1156 905 1124 911 1121Z")]
