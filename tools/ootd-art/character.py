"""Pim, in the same coordinate system as her clothes. Z is height above the floor."""

import math

from lib import curve_tube, ellipsoid, flat_material, lathe, loft, material, torus, tube
from mathutils import Vector


def build_body():
    skin = material("skin", "clay")
    body = [
        tube("neck", (0, 0, 2.09), (0, 0, 2.55), 0.135, 0.115, skin),
        ellipsoid("body", (0, 0, 1.83), (0.35, 0.25, 0.49), skin),
        ellipsoid("hips", (0, 0, 1.44), (0.35, 0.25, 0.23), skin),
    ]
    for s in [-1, 1]:
        body.extend(
            [
                tube("arm", (s * 0.38, 0, 2.09), (s * 0.555, -0.045, 1.46), 0.107, 0.085, skin),
                ellipsoid("hand", (s * 0.57, -0.06, 1.36), (0.097, 0.096, 0.155), skin),
                tube("thumb", (s * 0.53, -0.109, 1.41), (s * 0.494, -0.122, 1.325), 0.054, 0.043, skin),
                tube("leg", (s * 0.208, 0, 1.42), (s * 0.232, 0, 0.31), 0.139, 0.104, skin),
            ]
        )
    return {"main": body}


def head_front(x, z, lift=0):
    r = max(0.01, 1 - abs((z - 3.105) / 0.726) ** 2.34)
    y = -0.692 * math.sqrt(max(0.001, r ** (2 / 2.34) - (x / 0.818) ** 2))
    return Vector((x, y - lift, z))


def build_head():
    skin = material("porcelain", "clay", (0.99, 0.965, 0.94, 1))
    profile = []
    for i in range(65):
        a = math.pi * i / 64
        z = 3.105 - 0.726 * math.cos(a)
        radius = 0.818 * (1 - abs(math.cos(a)) ** 2.34) ** (1 / 2.34)
        profile.append((z, 0, 0, max(0.001, radius), max(0.001, 0.846 * radius)))
    head = loft("cheeks", profile, skin, seg=128)
    # Diffuse colour follows the cheek surface, including during a turn.
    blush = head.data.color_attributes.new(name="Rouge", type="FLOAT_COLOR", domain="POINT")
    for v in head.data.vertices:
        x, y, z = v.co
        k = math.exp(-(((abs(x) - 0.515) / 0.187) ** 2) - ((z - 2.815) / 0.146) ** 2)
        warm = 0.25 * max(0, (3.0 - z) / 0.65)
        blush.data[v.index].color = (0.95, 0.93 - 0.26 * k - warm, 0.92 - 0.21 * k - warm, 1)
    nt = skin.node_tree
    attr = nt.nodes.new("ShaderNodeVertexColor")
    attr.layer_name = "Rouge"
    nt.links.new(attr.outputs["Color"], nt.nodes["Principled BSDF"].inputs["Base Color"])
    peach = material("peach", "clay", (1, 0.77, 0.63, 1))
    parts = [head, ellipsoid("nose", head_front(0, 2.91), (0.048, 0.053, 0.042), peach)]
    for s in (-1, 1):
        ear = ellipsoid("ear", (s * 0.799, -0.244, 2.952), (0.137, 0.122, 0.16), peach)
        for v in ear.data.vertices:
            if v.co.y < 0:
                v.co.y += 0.086 * math.exp(-(((v.co.x - 0.026 * s) / 0.077) ** 2) - (v.co.z / 0.107) ** 2)
        parts.append(ear)
    return {"main": parts}


def signature_face():
    """Satin eyes under a low, slightly raised outer lid. The mouth stays visible under shades."""
    ink = flat_material("kohl", (0.005, 0.003, 0.007), 0.58)
    lip = flat_material("plum", (0.066, 0.015, 0.018), 0.62)
    freckles = flat_material("cinnamon", (0.43, 0.155, 0.088), 0.8)
    parts = []
    for s in (-1, 1):

        def stroke(name, points, w, taper):
            parts.append(curve_tube(name, [head_front(s * x, z, 0.029) for x, z in points], w, ink, taper=taper))

        stroke(
            "brow", [(0.248, 3.184), (0.366, 3.215 + 0.019 * s), (0.51, 3.19 + 0.018 * s)], 0.022, [0.46, 1, 0.18]
        )
        p = head_front(0.385 * s, 3.002, 0.015)
        eye = ellipsoid("eye", p, (0.102, 0.046, 0.105), ink, rot=(0, 0, 0.4 * s))
        for v in eye.data.vertices:
            if v.co.z > 0.042:
                v.co.z = 0.042 + 0.014 * (v.co.z - 0.042) / 0.063
        parts.append(eye)
        stroke("lash", [(0.258, 3.039), (0.37, 3.056), (0.477, 3.061), (0.55, 3.102)], 0.021, [0.2, 0.95, 1, 0.12])
        for x, z, r in [(0.416, 2.848, 0.009), (0.483, 2.805, 0.012), (0.548, 2.86, 0.008), (0.588, 2.823, 0.009)]:
            parts.append(
                ellipsoid("freckle", head_front(s * x, z, 0.006), (r, r * 0.6, r), freckles, seg=16, rings=8)
            )
    parts.append(
        curve_tube(
            "pout",
            [head_front(x, z, 0.014) for x, z in [(-0.075, 2.724), (-0.004, 2.744), (0.065, 2.729)]],
            0.017,
            lip,
            taper=[0.66, 1, 0.66],
        )
    )
    return {"main": parts}


def build_face(kind):
    if kind == "dot":
        return signature_face()
    ink = material("lacquer", "dark")
    brow = flat_material("espresso", (0.034, 0.014, 0.012))
    lip = flat_material("lip", (0.115, 0.022, 0.02))
    objs = []
    for s in (-1, 1):
        objs.append(
            curve_tube(
                "brow",
                [head_front(s * x, z, 0.014) for x, z in [(0.223, 3.207), (0.339, 3.223), (0.46, 3.187)]],
                0.021,
                brow,
                taper=[0.68, 1, 0.28],
            )
        )
        if kind == "sleepy":
            objs.append(
                curve_tube(
                    "lid",
                    [head_front(s * x, z, 0.012) for x, z in [(0.224, 3.036), (0.335, 2.99), (0.46, 3.043)]],
                    0.029,
                    brow,
                    taper=[0.48, 1, 0.4],
                )
            )
        else:
            r = 0.115
            p = head_front(s * 0.347, 3.018, 0.016)
            objs.append(ellipsoid("eye", p, (r, r * 0.57, r * 1.17), ink, rot=(0, 0, s * 0.35)))
            objs.append(
                ellipsoid(
                    "glint",
                    p + Vector((-r * 0.23, -r * 0.52, r * 0.39)),
                    (r * 0.16, r * 0.12, r * 0.16),
                    flat_material("light", (1, 1, 1)),
                )
            )
    if kind == "wide":
        objs.append(ellipsoid("smile", head_front(0, 2.767, 0.01), (0.082, 0.023, 0.057), lip))
    else:
        d = -0.018
        objs.append(
            curve_tube(
                "smirk",
                [head_front(x, z, 0.013) for x, z in [(-0.082, 2.763), (0, 2.763 - d), (0.089, 2.775)]],
                0.016,
                lip,
                taper=[0.63, 1, 0.6],
            )
        )
    return {"main": objs}


def hair_cap(top_cut, lift, mat):
    prof = []
    for i in range(33):
        z = top_cut + (3.83 + lift - top_cut) * i / 32
        r = (0.85 + lift) * math.sqrt(max(0.00001, 1 - ((z - 3.09) / (0.74 + lift)) ** 2))
        prof.append((i / 32, r))
    return lathe("crown", prof, (0, 0, top_cut), (0, 0, 3.83 + lift), ratio=0.88, mat=mat, subsurf=1)


def build_hair(style):
    import more

    if style in more.HAIR_STYLES:
        return more.build_hair(style)
    silk = material("satin", "vinyl", (0.49, 0.49, 0.49, 1))
    bsdf = silk.node_tree.nodes["Principled BSDF"]
    bsdf.inputs["Roughness"].default_value = 0.46
    bsdf.inputs["Coat Weight"].default_value = 0.095
    bsdf.inputs["Coat Roughness"].default_value = 0.38
    dark = material("underlayer", "clay", (0.24, 0.24, 0.24, 1))
    back, front, trim = [], [], []
    bob = style == "bob"
    long = style == "long"
    ends = (
        [(2.9, 0.96), (2.53, 1.04), (2.29, 1.01), (2.215, 0.89), (2.21, 0.59)]
        if bob
        else [(2.85, 0.96), (2.35, 0.89), (1.91, 1.07), (1.57, 0.95), (1.43, 0.75), (1.38, 0.38)]
        if long
        else [(2.9, 0.91), (2.58, 0.78), (2.41, 0.47)]
    )
    back.append(
        loft(
            "fall",
            [
                (z, 0, 0.213, r, r * 0.68)
                for z, r in [(3.94, 0.11), (3.88, 0.51), (3.6, 0.846), (3.29, 0.957)] + ends
            ],
            dark,
        )
    )
    if style == "braids":
        return braided_knots(back, silk)
    front.append(hair_cap(3.73, 0.106, silk))
    for s in (-1, 1):

        def lock(rows):
            return loft(
                "lock", [(z, s * x, y, w, d) for z, x, y, w, d in rows], silk, seg=56, ribs=27, depth=0.005
            )

        side = [
            (3.89, 0.33, -0.09, 0.096, 0.118),
            (3.75, 0.531, -0.132, 0.23, 0.33),
            (3.52, 0.693, -0.182, 0.219, 0.4),
            (3.21, 0.806, -0.159, 0.149, 0.327),
        ]
        if bob:
            side += [
                (3.05, 0.889, 0.004, 0.104, 0.219),
                (2.78, 0.913, -0.107, 0.128, 0.25),
                (2.42, 0.876, -0.143, 0.175, 0.266),
                (2.215, 0.776, -0.177, 0.139, 0.171),
                (2.208, 0.738, -0.18, 0.04, 0.06),
            ]
            # Separated, bevelled sections give the fringe a soft, slightly uneven edge.
            for i in range(2):
                x = 0.164 + i * 0.315
                y = -0.761 + i * 0.138
                z = 3.289 + 0.033 * i + 0.011 * s
                front.append(
                    lock(
                        [
                            (3.956 - 0.048 * i, x * 0.53, -0.08, 0.036, 0.067),
                            (3.91 - 0.028 * i, x * 0.69, -0.301, 0.172, 0.23),
                            (3.771, x * 0.91, -0.46 + 0.075 * i, 0.21, 0.234),
                            (3.557, x, y + 0.126, 0.196, 0.164),
                            (z + 0.061, x, y + 0.067, 0.18, 0.127),
                            (z, x + 0.016 * s, y + 0.069, 0.14, 0.082),
                            (z - 0.006, x + 0.02 * s, y + 0.07, 0.052, 0.034),
                        ]
                    )
                )
        else:
            side += [(3.08, 0.817, -0.016, 0.126, 0.197), (2.79, 0.76, 0.05, 0.099, 0.127)]
            if long:
                side += [
                    (2.47, 0.779, -0.101, 0.192, 0.217),
                    (2.11, 0.944, -0.147, 0.196, 0.206),
                    (1.84, 0.88, -0.206, 0.142, 0.171),
                    (1.62, 0.723, -0.256, 0.111, 0.112),
                    (1.495, 0.836, -0.296, 0.008, 0.015),
                ]
            # Side-swept locks part a little off centre.
            part = -0.09 * s
            front.append(
                lock(
                    [
                        (3.95, part + 0.12, -0.15, 0.087, 0.118),
                        (3.915, part + 0.24, -0.355, 0.28, 0.209),
                        (3.766, part + 0.266, -0.5, 0.352, 0.207),
                        (3.555, 0.395 + part, -0.567, 0.305, 0.218),
                        (3.337, 0.612, -0.515, 0.171, 0.149),
                        (3.22, 0.778, -0.384, 0.094, 0.098),
                        (3.116, 0.82, -0.272, 0.009, 0.018),
                    ]
                )
            )
        front.append(lock(side))
    return {"back": back, "front": front, "trim": trim}


def braided_knots(back, silk):
    """The braids loop up into twin knots. Keep the old style ID for saved outfits."""
    front = [hair_cap(3.55, 0.103, silk)]
    trim = []
    pin = material("enamel", "vinyl")
    for s in (-1, 1):
        # Coils sit just behind the crown and leave room for a hat.
        back.append(ellipsoid("knot", (s * 0.816, 0.115, 3.549), (0.341, 0.361, 0.362), silk))
        for offset in [-0.12, 0, 0.12]:
            back.append(
                torus(
                    "coil",
                    (s * 0.814, 0.091, 3.554 + offset),
                    0.278,
                    0.079,
                    silk,
                    rot=(0.62, s * 0.428, 0.19 * s),
                    scale=(1.02, 1, 0.96),
                )
            )
        front.append(
            loft(
                "sidelock",
                [
                    (z, s * x, y, w, d)
                    for z, x, y, w, d in [
                        (3.84, 0.436, -0.07, 0.074, 0.19),
                        (3.622, 0.643, -0.243, 0.238, 0.357),
                        (3.422, 0.761, -0.236, 0.186, 0.315),
                        (3.196, 0.808, -0.244, 0.122, 0.276),
                        (3.034, 0.76, -0.309, 0.098, 0.188),
                        (2.872, 0.722, -0.408, 0.081, 0.102),
                        (2.684, 0.728, -0.429, 0.059, 0.057),
                        (2.568, 0.614, -0.425, 0.005, 0.009),
                    ]
                ],
                silk,
                seg=52,
            )
        )
        # Tunnel a pair of candy-coloured crossed barrettes into the fringe.
        if s == -1:
            for sign in [-1, 1]:
                trim.append(
                    tube(
                        "pin",
                        (-0.759, -0.582, 3.403 + 0.066 * sign),
                        (-0.615, -0.703, 3.406 - 0.066 * sign),
                        0.022,
                        mat=pin,
                    )
                )
    for i, (x, w, hem) in enumerate(
        [
            (-0.6, 0.166, 3.173),
            (-0.324, 0.175, 3.238),
            (-0.062, 0.147, 3.21),
            (0.184, 0.147, 3.25),
            (0.454, 0.19, 3.178),
            (0.667, 0.116, 3.118),
        ]
    ):
        sweep = 0.062 if i < 3 else -0.031
        hem += 0.082
        y = -0.787 + x * x * 0.565
        z = 3.938 - x * x * 0.387
        front.append(
            loft(
                "bang",
                [
                    (z, x * 0.67, -0.116, 0.042, 0.082),
                    (z - 0.029, x * 0.73, -0.274, w * 1.03, 0.225),
                    (3.671 - x * x * 0.125, x * 0.935, -0.514 + x * x * 0.32, w * 1.085, 0.232),
                    (3.39, x, y + 0.072, w * 1.027, 0.15),
                    (hem + 0.054, x + sweep * 0.58, y + 0.052, w * 0.974, 0.125),
                    (hem + 0.004, x + sweep, y + 0.053, w * 0.792, 0.085),
                    (hem, x + sweep, y + 0.054, w * 0.354, 0.035),
                ],
                silk,
                seg=48,
                ribs=22,
                depth=0.008,
            )
        )
    return {"back": back, "front": front, "trim": trim}
