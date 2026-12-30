"""Interchangeable pieces modelled on Pim. Each has a base and independently dyed details."""

import math

import catalog
from character import hair_cap
from lib import (
    box,
    bpy,
    curve_tube,
    ellipsoid,
    lathe,
    loft,
    material,
    mesh_from,
    torus,
    tube,
)


def piece(main, trim):
    return {"main": main, "trim": trim}


def rib(name, x, y, z, w, d, h, mat, count=44):
    return loft(
        name,
        [(z + h * t, x, y, w * f, d * f) for t, f in [(-0.5, 0.88), (-0.48, 1), (0.47, 1), (0.5, 0.9)]],
        mat,
        seg=max(136, count * 4),
        ribs=count,
        depth=0.014,
    )


def sweater(coat=False):
    knit = material("mohair", "fuzz")
    band = material("knit", "felt")
    trim = material("applique", "vinyl")
    width = 1.13 if coat else 1
    panel = loft(
        "pullover",
        [
            (z, 0, 0, w * width, d * width)
            for z, w, d in [
                (2.294, 0.165, 0.14),
                (2.245, 0.333, 0.275),
                (2.096, 0.426, 0.335),
                (1.76, 0.464, 0.366),
                (1.534, 0.527, 0.375),
                (1.414, 0.492, 0.367),
                (1.39, 0.434, 0.316),
            ]
        ],
        knit,
    )
    main = [panel]
    details = []
    for s in (-1, 1):
        main.append(
            loft(
                "balloon",
                [
                    (z, s * x * width, y, w * width, w * 1.11)
                    for z, x, y, w in [
                        (2.227, 0.29, 0, 0.048),
                        (2.172, 0.365, 0, 0.125),
                        (2.028, 0.426, 0, 0.159),
                        (1.78, 0.517, -0.03, 0.166),
                        (1.56, 0.563, -0.066, 0.211),
                        (1.462, 0.57, -0.071, 0.16),
                        (1.437, 0.57, -0.073, 0.094),
                    ]
                ],
                knit,
            )
        )
    # Fabric grain is rendered in the shader so all angles share the same surface.
    for s in (-1, 1):
        main.append(rib("cuff", s * 0.57 * width, -0.075, 1.428, 0.13 * width, 0.152, 0.111, band, 24))
    main.append(rib("hem", 0, 0, 1.399, 0.467 * width, 0.352 * width, 0.123, band, 72))
    if coat:
        main.append(rib("collar", 0, 0, 2.268, 0.248, 0.224, 0.112, band))
        for s in (-1, 1):
            main.append(
                box(
                    "patch pocket",
                    (s * 0.304, -0.337, 1.596),
                    (0.229, 0.084, 0.211),
                    band,
                    rot=(0, 0, s * 0.36),
                    bevel=0.04,
                )
            )
        main.append(
            curve_tube(
                "binding", [(0, -0.214, 2.29), (0, -0.38, 2.08), (0, -0.428, 1.65), (0, -0.405, 1.36)], 0.038, band
            )
        )
        for z, y in [(2.079, -0.417), (1.882, -0.447), (1.684, -0.46), (1.486, -0.45)]:
            details.append(ellipsoid("button", (0, y, z), (0.047, 0.023, 0.047), trim))
    else:
        main.append(torus("hood", (0, 0.055, 2.266), 0.264, 0.118, knit, rot=(0, 0, 0), scale=(1, 0.91, 1.16)))
        for s in (-1, 1):
            main.append(
                curve_tube(
                    "fold",
                    [(s * 0.31, -0.106, 2.293), (s * 0.166, -0.238, 2.234), (-s * 0.059, -0.319, 2.16)],
                    0.071,
                    knit,
                    taper=[1.3, 1, 0.31],
                )
            )
            main.append(
                curve_tube(
                    "cord",
                    [(s * 0.113, -0.31, 2.18), (s * 0.123, -0.367, 2.086), (s * 0.131, -0.37, 2.035)],
                    0.012,
                    band,
                )
            )
        # Raised varsity lettering, built as strokes so there is no system font dependency.
        glyphs = [
            [(0.93, 0.91), (0.47, 1), (0.08, 0.82), (0.08, 0.18), (0.45, 0), (0.93, 0.08)],
            [(0, 1), (0, 0.3), (0.2, 0.04), (0.79, 0.04), (1, 0.3), (1, 1)],
            [(0, 1), (1, 1)],
            [(0.5, 1), (0.5, 0)],
            [(1, 1), (0, 1)],
            [(0, 1), (0, 0)],
            [(0, 0.52), (0.87, 0.52)],
            [(0, 0), (1, 0)],
        ]
        for glyph, i in zip(glyphs, [0, 1, 2, 2, 3, 3, 3, 3]):
            pts = []
            for u, v in glyph:
                x = (i - 1.5) * 0.145 + (u - 0.5) * 0.097
                pts.append((x, -0.365 + 0.74 * x * x, 1.788 + 0.15 * v - 0.44 * x * x))
            details.append(curve_tube("CUTE", pts, 0.019, trim))
        main.append(
            loft(
                "pouch",
                [
                    (1.48, 0, -0.334, 0.324, 0.056),
                    (1.534, 0, -0.344, 0.285, 0.057),
                    (1.649, 0, -0.349, 0.197, 0.044),
                    (1.682, 0, -0.346, 0.206, 0.037),
                ],
                knit,
            )
        )
    return piece(main, details)


def bottom_skirt():
    felt = material("pleats", "felt")
    skirt = lathe(
        "pleats",
        [(0, 0.568), (0.04, 0.568), (0.62, 0.47), (1, 0.39)],
        (0, 0, 1.013),
        (0, 0, 1.57),
        ratio=0.74,
        mat=felt,
        seg=256,
        thickness=0.018,
        fn=lambda a, t: 1 + (0.098 - 0.07 * t) * abs(math.sin(a * 8)),
    )
    return piece([skirt], [rib("waist", 0, 0, 1.496, 0.429, 0.323, 0.116, felt)])


def footwear(boots=True):
    upper = material("patent" if boots else "suede", "vinyl" if boots else "felt")
    rubber = material("rubber", "clay")
    lace = material("laces", "felt")
    main, trim = [], []
    for s in (-1, 1):
        x = 0.246 * s
        toe = x + s * 0.039
        sole = [
            (z, toe, -0.124, w, d)
            for z, w, d in [
                (0.111, 0.206, 0.301),
                (0.118, 0.236, 0.369),
                (0.221, 0.239, 0.37),
                (0.241, 0.224, 0.358),
            ]
        ]
        base = loft("platform", sole, rubber)
        (main if boots else trim).append(base)
        main.append(
            loft(
                "toe",
                [
                    (z, toe, -0.137, w, d)
                    for z, w, d in [
                        (0.221, 0.224, 0.345),
                        (0.306, 0.224, 0.351),
                        (0.38, 0.202, 0.307),
                        (0.433, 0.157, 0.204),
                        (0.45, 0.125, 0.12),
                    ]
                ],
                upper,
            )
        )
        height = 0.649 if boots else 0.453
        main.append(
            loft(
                "ankle",
                [
                    (0.253, x, 0, 0.185, 0.211),
                    (0.36, x, 0, 0.182, 0.217),
                    (height - 0.082, x, 0, 0.166, 0.171),
                    (height, x, 0, 0.183, 0.179),
                ],
                upper,
            )
        )
        main.append(torus("collar", (x, 0, height), 0.161, 0.031, upper, rot=(0, 0, 0)))
        if boots:
            for i in range(-2, 3):
                main.append(
                    box("lug", (toe + i * 0.079, -0.239, 0.113), (0.066, 0.36, 0.064), rubber, bevel=0.014)
                )
        for i in range(3 if boots else 2):
            z = height - 0.065 - i * (0.076 if boots else 0.044)
            y = -0.186 - 0.025 * i if boots else -0.331 - 0.072 * i
            for sign in [-1, 1]:
                trim.append(
                    tube(
                        "laces",
                        (x - 0.092, y, z - 0.028 * sign),
                        (x + 0.092, y, z + 0.028 * sign),
                        0.014,
                        mat=lace,
                        seg=12,
                    )
                )
    return piece(main, trim)


def shades(kind):
    """Cambered front surface, rolled rim, inset lens and a curved bridge."""
    plastic = material("acetate", "gloss")
    lens = material("smoke", "gloss", (0.015, 0.012, 0.019, 1))
    cat = kind == "cat"
    clear = kind == "round"
    if clear:
        lens = bpy.data.materials.new("glass")
        lens.use_nodes = True
        nt = lens.node_tree
        tr = nt.nodes.new("ShaderNodeBsdfTransparent")
        mix = nt.nodes.new("ShaderNodeMixShader")
        mix.inputs[0].default_value = 0.10
        nt.links.new(tr.outputs[0], mix.inputs[1])
        nt.links.new(nt.nodes["Principled BSDF"].outputs[0], mix.inputs[2])
        nt.links.new(mix.outputs[0], nt.nodes["Material Output"].inputs[0])
    main, trim = [], []
    for s in (-1, 1):

        def surface(name, rings, mat):
            verts, faces = [], []
            n = 80
            for i, (r, offset) in enumerate(rings):
                for j in range(n):
                    a = math.tau * j / n
                    power = 1.0 if clear else 0.87 if cat else 0.655

                    def signed(v):
                        return math.copysign(abs(v) ** power, v)

                    u, v = signed(math.cos(a)) * r, signed(math.sin(a)) * r
                    x = 0.398 + (0.359 if not clear else 0.30) * u
                    z = 3.04 + (0.218 if cat else 0.296) * v
                    if cat:
                        x += 0.019 * v
                        z += 0.044 * u + 0.025 * u * v
                    y = -0.82 + 0.27 * x * x + offset
                    verts.append((s * x, y, z))
                    if i:
                        b = i * n + j
                        c = i * n + (j + 1) % n
                        f = (b - n, c - n, c, b)
                        faces.append(f if s < 0 else f[::-1])
            return mesh_from(name, verts, faces, mat, subsurf=1)

        main.append(
            surface(
                "frame",
                [
                    (0.77, 0.05),
                    (0.75, 0.013),
                    (0.79, -0.035),
                    (0.95, -0.036),
                    (1.02, -0.02),
                    (1.025, 0.037),
                    (0.98, 0.067),
                    (0.77, 0.05),
                ],
                plastic,
            )
        )
        trim.append(surface("lens", [(0.8, 0.019), (0.63, -0.007), (0.33, -0.036), (0.001, -0.045)], lens))
        main.append(
            curve_tube(
                "arm",
                [
                    (s * 0.68, -0.658, 3.078),
                    (s * 0.796, -0.544, 3.095),
                    (s * 0.861, -0.303, 3.096),
                    (s * 0.87, -0.155, 3.051),
                ],
                0.038,
                plastic,
            )
        )
    main.append(
        curve_tube(
            "bridge",
            [(-0.148, -0.802, 3.099), (0, -0.817, 3.126), (0.148, -0.802, 3.099)],
            0.044,
            plastic,
            taper=[1.52, 1.09, 1.52],
        )
    )
    return piece(main, trim)


def earrings():
    metal = material("gold", "gloss")
    stud = material("stud", "vinyl")
    main, trim = [], []
    for s in (-1, 1):
        main.append(torus("hoop", (s * 0.857, -0.341, 2.728), 0.096, 0.022, metal, scale=(0.85, 1.21, 1)))
        trim.append(ellipsoid("stud", (s * 0.851, -0.37, 2.84), (0.032, 0.029, 0.033), stud))
    return piece(main, trim)


def bag():
    leather = material("nappa", "vinyl")
    chrome = material("silver", "gloss")
    x = -0.716
    main = [
        loft(
            "purse",
            [
                (z, x, -0.275, w, d)
                for z, w, d in [
                    (0.604, 0.233, 0.113),
                    (0.618, 0.287, 0.146),
                    (0.918, 0.246, 0.124),
                    (0.982, 0.216, 0.099),
                ]
            ],
            leather,
        ),
        box("flap", (x, -0.393, 0.877), (0.46, 0.069, 0.189), leather, bevel=0.034),
    ]
    trim = [box("clasp", (x, -0.442, 0.803), (0.081, 0.038, 0.107), chrome, bevel=0.017)]
    for s in (-1, 1):
        for i in range(11):
            t = i / 10
            trim.append(
                torus(
                    "chain",
                    (x + 0.122 * t + s * 0.177 * (1 - t), -0.289 + 0.117 * t, 0.958 + 0.354 * t),
                    0.027,
                    0.009,
                    chrome,
                    rot=(math.pi / 2, s * 0.31, i % 2 * 0.99),
                    seg=16,
                    minseg=6,
                )
            )
    return piece(main, trim)


def tee():
    jersey = material("jersey", "felt")
    patch = material("patch", "vinyl")
    body = loft(
        "boxy tee",
        [
            (z, 0, 0, w, d)
            for z, w, d in [
                (1.386, 0.43, 0.317),
                (1.421, 0.485, 0.35),
                (1.828, 0.425, 0.329),
                (2.13, 0.41, 0.298),
                (2.228, 0.284, 0.23),
                (2.27, 0.165, 0.156),
            ]
        ],
        jersey,
    )
    main = [body, rib("neckline", 0, 0, 2.249, 0.21, 0.177, 0.067, jersey)]
    for s in [-1, 1]:
        main.append(
            loft(
                "sleeve",
                [
                    (z, s * x, 0, w, w * 1.23)
                    for z, x, w in [
                        (1.841, 0.461, 0.162),
                        (1.88, 0.471, 0.166),
                        (2.117, 0.392, 0.145),
                        (2.21, 0.309, 0.084),
                    ]
                ],
                jersey,
            )
        )
    petals = []
    for i in range(6):
        a = i * math.tau / 6
        petals.append(
            ellipsoid(
                "daisy",
                (0.116 * math.sin(a), -0.329, 1.864 + 0.116 * math.cos(a)),
                (0.069, 0.024, 0.099),
                patch,
                rot=(0, a, 0),
            )
        )
    return piece(main, petals)


def dress():
    denim = material("denim", "felt")
    hardware = material("hardware", "gloss")
    main = [
        loft(
            "bib",
            [
                (z, 0, 0, w, d)
                for z, w, d in [
                    (1.461, 0.467, 0.387),
                    (1.49, 0.486, 0.407),
                    (1.675, 0.463, 0.391),
                    (1.818, 0.389, 0.388),
                    (1.935, 0.331, 0.358),
                    (2.054, 0.31, 0.345),
                    (2.067, 0.302, 0.332),
                ]
            ],
            denim,
        ),
        lathe(
            "knife pleats",
            [(0, 0.575), (0.035, 0.577), (0.51, 0.512), (1, 0.46)],
            (0, 0, 1.091),
            (0, 0, 1.544),
            ratio=0.828,
            mat=denim,
            seg=224,
            thickness=0.018,
            fn=lambda a, t: 1 + (0.106 - 0.074 * t) * abs(math.sin(a * 9)),
        ),
        rib("waistband", 0, 0, 1.527, 0.507, 0.428, 0.099, denim, 36),
    ]
    trim = []
    for s in [-1, 1]:
        main.append(
            loft(
                "webbing",
                [
                    (z, s * x, y, w, d)
                    for z, x, y, w, d in [
                        (1.982, 0.213, -0.302, 0.053, 0.026),
                        (2.014, 0.215, -0.305, 0.065, 0.027),
                        (2.148, 0.238, -0.281, 0.064, 0.029),
                        (2.226, 0.254, -0.203, 0.061, 0.024),
                        (2.245, 0.262, -0.084, 0.048, 0.024),
                    ]
                ],
                denim,
            )
        )
        trim.append(ellipsoid("stud", (s * 0.213, -0.335, 2.025), (0.034, 0.025, 0.034), hardware))
        for x in [0.09, 0.31]:
            main.append(
                box(
                    "belt loop",
                    (s * x, -0.43 * math.sqrt(1 - (x / 0.51) ** 2), 1.53),
                    (0.048, 0.041, 0.129),
                    denim,
                    bevel=0.014,
                )
            )
    # A raised embroidered star on the bib.
    pts = []
    for i in range(10):
        a = math.pi / 2 + i * math.pi / 5
        r = 0.139 if i % 2 == 0 else 0.067
        x = r * math.cos(a)
        z = 1.811 + r * math.sin(a)
        pts.append((x, -0.395 + 0.89 * x * x + 0.119 * (z - 1.81), z))
    trim.append(curve_tube("star", pts, 0.022, hardware, cyclic=True))
    return piece(main, trim)


def pants():
    denim = material("denim", "felt")
    main = []
    for s in [-1, 1]:
        main.append(
            loft(
                "trousers",
                [
                    (z, s * x, 0, w, d)
                    for z, x, w, d in [
                        (0.375, 0.261, 0.241, 0.26),
                        (0.425, 0.266, 0.255, 0.26),
                        (0.88, 0.245, 0.22, 0.231),
                        (1.31, 0.197, 0.226, 0.305),
                        (1.589, 0.182, 0.231, 0.312),
                    ]
                ],
                denim,
                seg=96,
                ribs=6,
                depth=0.038,
            )
        )
    return piece(main, [rib("belt", 0, 0, 1.516, 0.427, 0.347, 0.12, denim)])


def socks():
    cloth = material("sock", "felt")
    main, trim = [], []
    for s in [-1, 1]:
        main.append(rib("stocking", s * 0.224, 0, 0.674, 0.151, 0.147, 0.746, cloth, 33))
        for z in [0.838, 0.944]:
            trim.append(rib("stripe", s * 0.224, 0, z, 0.154, 0.149, 0.056, cloth, 33))
    return piece(main, trim)


def cap():
    denim = material("cap", "felt")
    button = material("enamel", "vinyl")
    crown = hair_cap(3.401, 0.143, denim)
    bill = ellipsoid("peak", (0.066, -0.694, 3.411), (0.796, 0.51, 0.059), denim, rot=(0.107, 0, 0.124))
    return piece(
        [crown, bill],
        [
            ellipsoid("button", (0, 0, 3.971), (0.069, 0.069, 0.033), button),
            torus("badge", (0, -0.684, 3.643), 0.109, 0.027, button, rot=(1.04, 0, 0)),
        ],
    )


def flower():
    resin = material("petal", "vinyl")
    petals = []
    for i in range(6):
        a = i * math.tau / 6
        petals.append(
            ellipsoid(
                "petal",
                (0.625 + 0.156 * math.sin(a), -0.649, 3.455 + 0.156 * math.cos(a)),
                (0.093, 0.071, 0.133),
                resin,
                rot=(0, a, 0),
            )
        )
    return piece(petals, [ellipsoid("pollen", (0.625, -0.71, 3.455), (0.109, 0.082, 0.109), resin)])


_BUILD = {
    "top_tee_01": tee,
    "dress_pinafore_01": dress,
    "bottom_trousers_wide_01": pants,
    "socks_striped_knee_01": socks,
    "hat_cap_01": cap,
    "clip_flower_01": flower,
    "glasses_cat_01": lambda: shades("cat"),
    "glasses_square_01": lambda: shades("square"),
    "glasses_round_01": lambda: shades("round"),
    "bag_bucket_01": bag,
    "earrings_hoop_01": earrings,
    "top_hoodie_01": sweater,
    "outer_cardigan_01": lambda: sweater(True),
    "shoes_boots_chunky_01": footwear,
    "shoes_sneakers_01": lambda: footwear(False),
    "bottom_skirt_pleat_01": bottom_skirt,
}
import more  # noqa: E402

_BUILD.update(more.BUILD)
ITEMS = [dict(it, build=_BUILD[it["id"]]) for it in catalog.ITEMS]
