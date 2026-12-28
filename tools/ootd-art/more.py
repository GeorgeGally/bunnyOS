"""More pieces for Pim, made for bunnyOS: five hair styles, three tops, two dresses, rain boots and roller skates.

Same clay look and the same rules as items.py and character.py: a "main" layer dyed in the main colour and a
"trim" layer dyed in the trim colour. Coordinates are Pim's: z up from the floor (feet 0.1, shoulders 2.2, head
centre 3.1, crown 3.95), x to her left, -y towards the camera.
"""

import math


from lib import box, curve_tube, ellipsoid, lathe, loft, material, torus, tube

def rib(name, x, y, z, w, d, h, mat, count=44):
    """A ribbed band, as items.rib (kept here so items.py can import this file)."""
    return loft(
        name,
        [(z + h * t, x, y, w * f, d * f) for t, f in [(-0.5, 0.88), (-0.48, 1), (0.47, 1), (0.5, 0.9)]],
        mat,
        seg=max(136, count * 4),
        ribs=count,
        depth=0.014,
    )


HAIR_STYLES = ["side_buns", "ponytail", "pigtails", "plaits", "curls"]


def _silk():
    silk = material("satin", "vinyl", (0.49, 0.49, 0.49, 1))
    bsdf = silk.node_tree.nodes["Principled BSDF"]
    bsdf.inputs["Roughness"].default_value = 0.46
    bsdf.inputs["Coat Weight"].default_value = 0.095
    bsdf.inputs["Coat Roughness"].default_value = 0.38
    return silk


def _bun(center, radius, silk, back, scale=(1, 1, 1)):
    """A round bun wound from coils, so it reads as twisted hair and not a ball."""
    x, y, z = center
    back.append(ellipsoid("bun", center, (radius * scale[0], radius * scale[1], radius * scale[2]), silk))
    for i, off in enumerate([-0.42, 0, 0.42]):
        back.append(
            torus(
                "coil",
                (x, y, z + off * radius),
                radius * (0.78 if off else 0.92),
                radius * 0.24,
                silk,
                rot=(0.5 + 0.15 * i, 0.2, 0.3 * i),
                scale=(scale[0], scale[1], 1),
            )
        )


def build_hair(style):
    """A new style on the short base (cap, side-swept fringe, hair to the nape), so every style keeps her face clear."""
    import character

    base = character.build_hair("updo")
    back, front, trim = base["back"], base["front"], base["trim"]
    silk = _silk()
    band = material("scrunchie", "felt")
    if style == "side_buns":
        # two buns low on either side of her head, level with the tops of her ears, each with a scrunchie
        for s in (-1, 1):
            _bun((s * 0.93, 0.02, 3.2), 0.3, silk, front)
            trim.append(torus("scrunchie", (s * 0.8, 0.0, 3.2), 0.19, 0.07, band, rot=(0, math.radians(90), 0)))
    elif style == "ponytail":
        # one bouncy ponytail high on her left side, tied with a scrunchie, swinging down past her shoulder
        trim.append(torus("scrunchie", (0.74, 0.16, 3.5), 0.13, 0.07, band, rot=(0, math.radians(70), 0)))
        back.append(
            loft(
                "pony",
                [
                    (z, x, 0.2, w, w * 0.9)
                    for z, x, w in [(3.52, 0.8, 0.1), (3.45, 0.95, 0.2), (3.2, 1.13, 0.26), (2.8, 1.2, 0.25), (2.4, 1.12, 0.18), (2.15, 1.02, 0.07)]
                ],
                silk,
                seg=56,
                ribs=24,
                depth=0.012,
            )
        )
    elif style == "pigtails":
        for s in (-1, 1):
            trim.append(torus("tie", (s * 0.86, 0.1, 3.12), 0.11, 0.06, band, rot=(0, math.radians(90), 0)))
            back.append(
                loft(
                    "tail",
                    [
                        (z, s * x, 0.12, w, w * 0.9)
                        for z, x, w in [
                            (3.15, 0.9, 0.1),
                            (3.08, 1.0, 0.19),
                            (2.85, 1.16, 0.24),
                            (2.5, 1.2, 0.22),
                            (2.2, 1.13, 0.15),
                            (2.02, 1.05, 0.06),
                        ]
                    ],
                    silk,
                    seg=56,
                    ribs=24,
                    depth=0.012,
                )
            )
    elif style == "plaits":
        # two long plaits over her shoulders, down to her middle, tied at the ends
        for s in (-1, 1):
            for i in range(9):
                t = i / 8
                z = 2.9 - 1.05 * t
                x = s * (0.76 + 0.04 * math.sin(t * 3))
                y = -0.2 - 0.18 * t
                r = 0.13 - 0.03 * t
                front.append(ellipsoid("plait", (x + s * 0.03 * (-1) ** i, y, z), (r, r * 0.85, r * 1.2), silk, rot=(0, 0.45 * (-1) ** i * s, 0)))
            trim.append(torus("tie", (s * 0.79, -0.38, 1.8), 0.075, 0.04, band, rot=(0, 0, 0)))
            front.append(ellipsoid("tuft", (s * 0.79, -0.39, 1.67), (0.08, 0.07, 0.11), silk))
    elif style == "curls":
        # a cloud of springy curls all round her head, clear of her face
        back.clear()
        front.clear()
        trim.clear()
        front.append(character.hair_cap(3.6, 0.13, silk))
        rings = 8
        for j in range(rings):
            z = 2.6 + 1.22 * j / (rings - 1)
            reach = 0.98 * math.sqrt(max(0.08, 1 - ((z - 3.15) / 0.9) ** 2))
            n = max(6, int(22 * reach))
            for i in range(n):
                a = math.tau * (i + 0.5 * (j % 2)) / n
                x, y = reach * math.cos(a), reach * 0.9 * math.sin(a) + 0.12
                if y < -0.05 and z < 3.55 and abs(x) < 0.84:
                    continue  # her face and cheeks stay clear
                r = 0.16 + 0.03 * ((i * 7 + j * 3) % 3)
                curl = ellipsoid("curl", (x, y, z), (r, r, r * 0.95), silk, seg=24, rings=12)
                (back if y > 0.1 else front).append(curl)
        # a little bow on top
        for s in (-1, 1):
            trim.append(ellipsoid("bow", (s * 0.17, -0.42, 3.95), (0.16, 0.06, 0.1), band, rot=(0, s * 0.3, 0)))
        trim.append(ellipsoid("knot", (0, -0.45, 3.95), (0.07, 0.06, 0.07), band))
    else:
        raise ValueError(style)
    return {"back": back, "front": front, "trim": trim}


def _torso(name, mat, rows=None):
    rows = rows or [
        (1.386, 0.43, 0.317),
        (1.421, 0.485, 0.35),
        (1.828, 0.425, 0.329),
        (2.13, 0.41, 0.298),
        (2.228, 0.284, 0.23),
        (2.27, 0.165, 0.156),
    ]
    return loft(name, [(z, 0, 0, w, d) for z, w, d in rows], mat)


def _heart(name, center, size, mat, depth_y):
    """A puffy heart lying on a front surface at depth y."""
    x, z = center
    pts = []
    for i in range(40):
        t = math.tau * i / 40
        hx = 16 * math.sin(t) ** 3
        hz = 13 * math.cos(t) - 5 * math.cos(2 * t) - 2 * math.cos(3 * t) - math.cos(4 * t)
        pts.append((x + hx * size / 16, depth_y, z + hz * size / 16))
    return curve_tube(name, pts, size * 0.22, mat, cyclic=True)


def tank():
    """A sleeveless tank with a scooped neck and a big puffy heart."""
    jersey = material("jersey", "felt")
    patch = material("patch", "vinyl")
    main = [
        _torso("tank", jersey, [(1.386, 0.43, 0.317), (1.421, 0.485, 0.35), (1.85, 0.42, 0.33), (2.06, 0.38, 0.3), (2.1, 0.36, 0.28)]),
    ]
    for s in (-1, 1):
        main.append(loft("strap", [(z, s * x, y, 0.07, 0.05) for z, x, y in [(2.07, 0.25, -0.24), (2.2, 0.24, -0.12), (2.24, 0.24, 0.05), (2.2, 0.24, 0.2)]], jersey, seg=32))
    return {"main": main, "trim": [_heart("heart", (0, 1.76), 0.15, patch, -0.36)]}


def longsleeve():
    """A long-sleeved top with a round collar and three buttons."""
    jersey = material("jersey", "felt")
    patch = material("collar", "vinyl")
    main = [_torso("longsleeve", jersey)]
    for s in (-1, 1):
        main.append(
            loft(
                "sleeve",
                [(z, s * x, y, w, w * 1.15) for z, x, y, w in [(1.42, 0.56, -0.05, 0.11), (1.5, 0.555, -0.045, 0.122), (1.85, 0.47, -0.02, 0.15), (2.12, 0.39, 0, 0.16), (2.22, 0.31, 0, 0.09)]],
                jersey,
            )
        )
        main.append(torus("cuff", (s * 0.556, -0.047, 1.47), 0.11, 0.03, jersey, rot=(0.1, s * 0.25, 0)))
    trim = []
    for s in (-1, 1):
        trim.append(ellipsoid("collar", (s * 0.12, -0.2, 2.23), (0.15, 0.09, 0.07), patch, rot=(0, s * 0.35, s * 0.3)))
    for i in range(3):
        trim.append(ellipsoid("button", (0, -0.335, 2.05 - 0.18 * i), (0.035, 0.02, 0.035), patch))
    return {"main": main, "trim": trim}


def puff():
    """A blouse with big puffed sleeves and a bow at the neck."""
    cotton = material("cotton", "felt")
    satin = material("ribbon", "vinyl")
    main = [_torso("blouse", cotton), torus("neck frill", (0, 0, 2.24), 0.2, 0.035, cotton, rot=(0, 0, 0))]
    for s in (-1, 1):
        main.append(ellipsoid("puff", (s * 0.44, 0, 2.05), (0.2, 0.19, 0.21), cotton, rot=(0, s * 0.35, 0)))
        main.append(torus("sleeve band", (s * 0.5, -0.02, 1.89), 0.1, 0.03, cotton, rot=(0, s * 0.5, 0)))
    trim = [ellipsoid("knot", (0, -0.2, 2.19), (0.045, 0.035, 0.04), satin)]
    for s in (-1, 1):
        trim.append(ellipsoid("loop", (s * 0.1, -0.19, 2.2), (0.09, 0.035, 0.055), satin, rot=(0, s * 0.35, 0)))
        trim.append(tube("tail", (s * 0.03, -0.2, 2.17), (s * 0.08, -0.25, 2.03), 0.025, 0.018, satin))
    return {"main": main, "trim": trim}


def tutu():
    """A party dress: a fitted bodice on thin straps over a big frilly tutu, a bow at the waist."""
    satin = material("bodice", "vinyl")
    tulle = material("tulle", "felt")
    main = [
        loft("bodice", [(z, 0, 0, w, d) for z, w, d in [(1.46, 0.47, 0.39), (1.5, 0.48, 0.4), (1.7, 0.45, 0.385), (1.86, 0.4, 0.37), (1.98, 0.36, 0.34), (2.0, 0.355, 0.33)]], satin)
    ]
    for s in (-1, 1):
        main.append(loft("strap", [(z, s * x, y, 0.035, 0.025) for z, x, y in [(1.98, 0.22, -0.3), (2.15, 0.24, -0.2), (2.24, 0.25, -0.05), (2.2, 0.25, 0.15)]], satin, seg=24))
    for k, (top, bot, r) in enumerate([(1.52, 1.18, 0.72), (1.5, 1.24, 0.66), (1.48, 1.3, 0.6)]):
        main.append(
            lathe(
                "tutu",
                [(0, 0.5), (0.25, r * 0.85), (1, r)],
                (0, 0, top),
                (0, 0, bot),
                ratio=0.8,
                mat=tulle,
                seg=200,
                thickness=0.02,
                fn=lambda a, t, k=k: 1 + 0.08 * t * math.sin(a * (13 + 2 * k) + k),
            )
        )
    trim = [ellipsoid("knot", (0, -0.42, 1.5), (0.06, 0.04, 0.06), satin)]
    for s in (-1, 1):
        trim.append(ellipsoid("bow", (s * 0.14, -0.41, 1.51), (0.13, 0.05, 0.08), satin, rot=(0, s * 0.3, 0)))
    return {"main": main, "trim": trim}


def sundress():
    """A long swingy sundress on straps, down to her knees, with a big flower on the front."""
    cotton = material("sundress", "felt")
    petal = material("petal", "vinyl")
    main = [
        loft("bodice", [(z, 0, 0, w, d) for z, w, d in [(1.5, 0.47, 0.39), (1.7, 0.45, 0.385), (1.88, 0.4, 0.37), (2.0, 0.36, 0.34), (2.02, 0.35, 0.33)]], cotton),
        lathe(
            "skirt",
            [(0, 0.47), (0.4, 0.56), (1, 0.7)],
            (0, 0, 1.52),
            (0, 0, 0.88),
            ratio=0.82,
            mat=cotton,
            seg=200,
            thickness=0.02,
            fn=lambda a, t: 1 + 0.07 * t * abs(math.sin(a * 5)),
        ),
    ]
    for s in (-1, 1):
        main.append(loft("strap", [(z, s * x, y, 0.05, 0.03) for z, x, y in [(2.0, 0.2, -0.3), (2.15, 0.23, -0.2), (2.24, 0.24, -0.05), (2.2, 0.24, 0.15)]], cotton, seg=24))
    trim = []
    for i in range(6):
        a = i * math.tau / 6
        trim.append(ellipsoid("petal", (0.3 + 0.1 * math.sin(a), -0.47, 1.25 + 0.1 * math.cos(a)), (0.07, 0.03, 0.095), petal, rot=(0, a, 0)))
    trim.append(ellipsoid("middle", (0.3, -0.5, 1.25), (0.06, 0.04, 0.06), petal))
    return {"main": main, "trim": trim}


def rainboots():
    """Tall glossy wellies up to just under her knees, with a pale band round the top and a rubber sole."""
    gloss = material("welly", "vinyl")
    band = material("welly band", "vinyl")
    main, trim = [], []
    for s in (-1, 1):
        x = 0.24 * s
        toe = x + s * 0.03
        main.append(loft("welly foot", [(z, toe, -0.13, w, d) for z, w, d in [(0.11, 0.2, 0.3), (0.13, 0.23, 0.36), (0.3, 0.22, 0.34), (0.4, 0.19, 0.26), (0.45, 0.17, 0.18)]], gloss))
        main.append(loft("welly leg", [(z, x, 0, w, d) for z, w, d in [(0.2, 0.19, 0.22), (0.5, 0.185, 0.2), (0.85, 0.19, 0.19), (0.98, 0.205, 0.2), (1.0, 0.2, 0.19)]], gloss))
        trim.append(torus("band", (x, 0, 0.94), 0.2, 0.045, band, rot=(0, 0, 0)))
        trim.append(loft("sole", [(z, toe, -0.13, w, d) for z, w, d in [(0.1, 0.205, 0.31), (0.115, 0.235, 0.37), (0.14, 0.235, 0.37)]], band))
    return {"main": main, "trim": trim}


def skates():
    """Roller skates: high-top boots on a plate with four round wheels each and a toe stop."""
    leather = material("skate", "vinyl")
    wheel = material("wheel", "vinyl")
    main, trim = [], []
    for s in (-1, 1):
        x = 0.246 * s
        toe = x + s * 0.035
        main.append(loft("skate toe", [(z, toe, -0.14, w, d) for z, w, d in [(0.2, 0.22, 0.34), (0.3, 0.22, 0.35), (0.38, 0.2, 0.3), (0.44, 0.16, 0.2), (0.46, 0.12, 0.12)]], leather))
        main.append(loft("skate ankle", [(z, x, 0, w, d) for z, w, d in [(0.22, 0.19, 0.22), (0.4, 0.185, 0.22), (0.66, 0.17, 0.18), (0.7, 0.185, 0.185)]], leather))
        main.append(torus("collar", (x, 0, 0.7), 0.165, 0.032, leather, rot=(0, 0, 0)))
        trim.append(loft("plate", [(z, toe, -0.13, w, d) for z, w, d in [(0.16, 0.12, 0.36), (0.2, 0.13, 0.37)]], wheel))
        for wy in (-0.38, 0.12):
            for wx in (-0.1, 0.1):
                trim.append(ellipsoid("wheel", (toe + wx, -0.13 + wy, 0.1), (0.045, 0.065, 0.065), wheel))
        trim.append(ellipsoid("toe stop", (toe, -0.55, 0.16), (0.07, 0.05, 0.06), wheel))
        for i in range(3):
            z = 0.62 - 0.08 * i
            for sign in (-1, 1):
                trim.append(tube("laces", (x - 0.09, -0.19 - 0.02 * i, z - 0.026 * sign), (x + 0.09, -0.19 - 0.02 * i, z + 0.026 * sign), 0.013, mat=wheel, seg=12))
    return {"main": main, "trim": trim}


BUILD = {
    "top_tank_heart_01": tank,
    "top_longsleeve_01": longsleeve,
    "top_puff_01": puff,
    "dress_tutu_01": tutu,
    "dress_sun_01": sundress,
    "shoes_rainboots_01": rainboots,
    "shoes_skates_01": skates,
}


def jersey_star():
    """A sporty raglan tee with contrast sleeves and a big star on the front."""
    jersey = material("sport", "felt")
    patch = material("star", "vinyl")
    main = [_torso("sport tee", jersey), torus("neck band", (0, 0, 2.245), 0.19, 0.03, jersey, rot=(0, 0, 0))]
    for s in (-1, 1):
        main.append(loft("raglan", [(z, s * x, 0, w, w * 1.2) for z, x, w in [(1.78, 0.48, 0.15), (1.82, 0.48, 0.16), (2.1, 0.39, 0.15), (2.22, 0.27, 0.09)]], jersey))
    pts = []
    for i in range(10):
        a = math.pi / 2 + i * math.pi / 5
        r = 0.17 if i % 2 == 0 else 0.075
        pts.append((r * math.cos(a), -0.345, 1.83 + r * math.sin(a)))
    star = [curve_tube("star", pts, 0.035, patch, cyclic=True), ellipsoid("star middle", (0, -0.335, 1.84), (0.08, 0.02, 0.08), patch)]
    return {"main": main, "trim": star}


def jumper_cloud():
    """A chunky knit jumper with ribbed cuffs and hem and a fluffy cloud on the front."""
    knit = material("chunky knit", "felt")
    puff = material("cloud", "fuzz")
    main = [
        _torso("jumper", knit, [(1.39, 0.44, 0.33), (1.43, 0.5, 0.37), (1.84, 0.45, 0.35), (2.13, 0.43, 0.32), (2.23, 0.3, 0.25), (2.27, 0.17, 0.16)]),
        rib("hem", 0, 0, 1.42, 0.5, 0.37, 0.09, knit, 40),
        rib("collar", 0, 0, 2.25, 0.2, 0.17, 0.07, knit, 30),
    ]
    for s in (-1, 1):
        main.append(loft("sleeve", [(z, s * x, y, w, w * 1.15) for z, x, y, w in [(1.45, 0.56, -0.05, 0.12), (1.52, 0.555, -0.045, 0.135), (1.85, 0.48, -0.02, 0.17), (2.12, 0.4, 0, 0.17), (2.22, 0.31, 0, 0.1)]], knit))
        main.append(rib("cuff", s * 0.556, -0.047, 1.48, 0.12, 0.13, 0.07, knit, 24))
    cloud = [ellipsoid("cloud", (x, -0.36, z), (r, 0.05, r * 0.85), puff) for x, z, r in [(-0.12, 1.8, 0.11), (0.0, 1.86, 0.14), (0.13, 1.8, 0.1), (0.0, 1.76, 0.12)]]
    return {"main": main, "trim": cloud}


def ruffle_top():
    """A sleeveless top with big ruffles over the shoulders and a ruffled hem."""
    cotton = material("ruffle cotton", "felt")
    ribbon = material("ruffle ribbon", "vinyl")
    main = [_torso("ruffle top", cotton, [(1.4, 0.43, 0.32), (1.44, 0.48, 0.35), (1.85, 0.42, 0.33), (2.08, 0.38, 0.3), (2.14, 0.33, 0.27)])]
    for s in (-1, 1):
        main.append(
            lathe("shoulder ruffle", [(0, 0.06), (1, 0.2)], (s * 0.3, 0, 2.18), (s * 0.5, 0, 2.02), ratio=0.9, mat=cotton, seg=120, thickness=0.015,
                  fn=lambda a, t: 1 + 0.18 * t * abs(math.sin(a * 6)), side=(0, 1, 0))
        )
    main.append(lathe("hem ruffle", [(0, 0.47), (1, 0.55)], (0, 0, 1.5), (0, 0, 1.36), ratio=0.76, mat=cotton, seg=200, thickness=0.015,
                      fn=lambda a, t: 1 + 0.08 * t * abs(math.sin(a * 10))))
    trim = [torus("neck ribbon", (0, 0, 2.12), 0.25, 0.025, ribbon, rot=(0, 0, 0)), ellipsoid("bow", (0, -0.3, 2.1), (0.08, 0.03, 0.05), ribbon)]
    return {"main": main, "trim": trim}


def _skirt(name, mat, top, bottom, flare, waves=8, depth=0.09, rings=None):
    return lathe(
        name,
        rings or [(0, 0.43), (0.05, 0.44), (1, flare)],
        (0, 0, top),
        (0, 0, bottom),
        ratio=0.76,
        mat=mat,
        seg=240,
        thickness=0.018,
        fn=lambda a, t: 1 + depth * t * abs(math.sin(a * waves)),
    )


def _waist(mat):
    return rib("waist", 0, 0, 1.5, 0.43, 0.325, 0.11, mat)


def skirt_tutu():
    """A short, puffy tulle tutu in three layers, with a satin waistband."""
    tulle = material("tutu tulle", "felt")
    satin = material("tutu band", "vinyl")
    main = [_skirt(f"tutu {k}", tulle, 1.5, 1.12 + 0.05 * k, 0.72 - 0.06 * k, 14 + 2 * k, 0.1) for k in range(3)]
    return {"main": main, "trim": [_waist(satin)]}


def skirt_denim():
    """A denim A-line mini with stitched pockets and two buttons."""
    denim = material("denim mini", "felt")
    brass = material("brass", "gloss")
    main = [_skirt("denim mini", denim, 1.52, 1.08, 0.53, 6, 0.02), _waist(denim)]
    trim = [ellipsoid("button", (s * 0.12, -0.34, 1.5), (0.03, 0.02, 0.03), brass) for s in (-1, 1)]
    for s in (-1, 1):
        pts = [(s * x, -0.37 - 0.02 * (1.4 - z), z) for x, z in [(0.12, 1.38), (0.12, 1.22), (0.3, 1.22), (0.34, 1.38)]]
        trim.append(curve_tube("pocket stitch", pts, 0.011, brass))
    return {"main": main, "trim": trim}


def skirt_tiers():
    """A long tiered skirt, three frilled tiers stepping out, each edged in the trim colour."""
    cotton = material("tier cotton", "felt")
    edge = material("tier edge", "felt")
    main, trim = [], []
    for k, (top, bot, r0, r1) in enumerate([(1.52, 1.25, 0.43, 0.5), (1.27, 1.0, 0.49, 0.58), (1.02, 0.74, 0.57, 0.67)]):
        main.append(lathe(f"tier {k}", [(0, r0), (1, r1)], (0, 0, top), (0, 0, bot), ratio=0.78, mat=cotton, seg=220, thickness=0.016,
                          fn=lambda a, t: 1 + 0.06 * t * abs(math.sin(a * 9))))
        trim.append(torus(f"edge {k}", (0, 0, bot + 0.01), r1 * 1.02, 0.018, edge, rot=(0, 0, 0), scale=(1, 0.78, 1)))
    main.append(_waist(cotton))
    return {"main": main, "trim": trim}


def skirt_bubble():
    """A puffy bubble skirt that curls in at the hem, with a big bow at the side."""
    satin = material("bubble satin", "vinyl")
    bow = material("bubble bow", "vinyl")
    main = [lathe("bubble", [(0, 0.44), (0.45, 0.62), (0.85, 0.6), (1, 0.48)], (0, 0, 1.52), (0, 0, 1.08), ratio=0.78, mat=satin, seg=200,
                  fn=lambda a, t: 1 + 0.03 * abs(math.sin(a * 7)), closed_bottom=False), _waist(satin)]
    trim = [ellipsoid("bow loop", (0.33 + 0.1 * s, -0.27, 1.5), (0.1, 0.04, 0.07), bow, rot=(0, s * 0.4, 0)) for s in (-1, 1)]
    trim.append(ellipsoid("bow knot", (0.33, -0.3, 1.5), (0.05, 0.04, 0.05), bow))
    return {"main": main, "trim": trim}


def skirt_maxi():
    """A long flowing maxi skirt down past her knees, with flowers round the hem."""
    cotton = material("maxi cotton", "felt")
    petal = material("maxi petal", "vinyl")
    main = [_skirt("maxi", cotton, 1.52, 0.62, 0.7, 7, 0.06), _waist(cotton)]
    trim = []
    for i in range(7):
        a = math.pi * (0.15 + 0.7 * i / 6)
        cx, cy = 0.66 * math.cos(a), -0.53 * math.sin(a)
        for j in range(5):
            b = j * math.tau / 5
            trim.append(ellipsoid("petal", (cx + 0.05 * math.cos(b), cy - 0.02, 0.78 + 0.05 * math.sin(b)), (0.035, 0.02, 0.035), petal))
    return {"main": main, "trim": trim}


def skirt_tulip():
    """A wrap skirt whose front panels cross in a curve, held with one big button."""
    wool = material("tulip wool", "felt")
    button = material("tulip button", "gloss")
    main = [_skirt("tulip", wool, 1.52, 1.1, 0.5, 4, 0.03), _waist(wool)]
    pts = [(-0.3 + 0.6 * t, -0.39 - 0.03 * math.sin(t * math.pi), 1.12 + 0.36 * t * t) for t in [i / 10 for i in range(11)]]
    main.append(curve_tube("wrap edge", pts, 0.022, wool))
    return {"main": main, "trim": [ellipsoid("button", (0.3, -0.36, 1.45), (0.055, 0.025, 0.055), button)]}


def _hand_bag(name, mat, rows, x=-0.716):
    return loft(name, [(z, x, -0.275, w, d) for z, w, d in rows], mat)


def heart_purse():
    """A puffy heart-shaped purse hanging just under her hand on a thin strap."""
    vinyl = material("heart purse", "vinyl")
    strap = material("heart strap", "gloss")
    x, y, z = -0.66, -0.3, 1.0
    # a heart is two round lobes over a point, filled in so it reads as one shape
    main = [ellipsoid("lobe", (x + s * 0.085, y, z + 0.04), (0.11, 0.075, 0.1), vinyl) for s in (-1, 1)]
    main.append(loft("heart point", [(zz, x, y, w, 0.07) for zz, w in [(z + 0.05, 0.19), (z - 0.04, 0.15), (z - 0.12, 0.07), (z - 0.16, 0.012)]], vinyl))
    trim = [curve_tube("strap", [(x - 0.12, y, z + 0.08), (x - 0.06, y + 0.01, z + 0.25), (x + 0.04, y + 0.03, 1.34), (x + 0.1, y + 0.01, z + 0.25), (x + 0.12, y, z + 0.08)], 0.014, strap)]
    trim.append(ellipsoid("clasp", (x, y - 0.075, z + 0.06), (0.03, 0.02, 0.03), strap))
    return {"main": main, "trim": trim}


def tote():
    """A big square tote bag carried in her hand, with two handles and a pocket band."""
    canvas = material("tote canvas", "felt")
    band = material("tote band", "felt")
    x, z = -0.68, 0.98
    main = [box("tote", (x, -0.25, z), (0.4, 0.13, 0.42), canvas, bevel=0.045)]
    trim = [box("pocket band", (x, -0.318, z - 0.05), (0.4, 0.02, 0.12), band, bevel=0.01)]
    for s in (-1, 1):
        trim.append(curve_tube("handle", [(x + s * 0.12, -0.25, z + 0.2), (x + s * 0.09, -0.25, z + 0.33), (x + s * 0.03, -0.24, 1.37)], 0.022, band))
    return {"main": main, "trim": trim}


def bunny_satchel():
    """A round satchel with bunny ears, on a strap across her body, sitting at her hip."""
    felt = material("bunny felt", "fuzz")
    strap = material("satchel strap", "felt")
    x, y, z = -0.5, -0.33, 1.25
    main = [ellipsoid("satchel", (x, y, z), (0.2, 0.08, 0.19), felt)]
    for s in (-1, 1):
        main.append(ellipsoid("ear", (x + s * 0.08, y, z + 0.25), (0.05, 0.035, 0.13), felt, rot=(0, s * 0.2, 0)))
    trim = [curve_tube("strap", [(x + 0.12, y + 0.02, z + 0.12), (0.0, -0.36, 1.75), (0.3, -0.3, 2.15), (0.34, -0.15, 2.25)], 0.025, strap)]
    trim += [ellipsoid("eye", (x + s * 0.07, y - 0.075, z + 0.04), (0.02, 0.01, 0.025), strap) for s in (-1, 1)]
    trim.append(ellipsoid("nose", (x, y - 0.08, z - 0.02), (0.025, 0.012, 0.018), strap))
    return {"main": main, "trim": trim}


BUILD.update({
    "top_jersey_star_01": jersey_star,
    "top_jumper_cloud_01": jumper_cloud,
    "top_ruffle_01": ruffle_top,
    "bottom_skirt_tutu_01": skirt_tutu,
    "bottom_skirt_denim_01": skirt_denim,
    "bottom_skirt_tiers_01": skirt_tiers,
    "bottom_skirt_bubble_01": skirt_bubble,
    "bottom_skirt_maxi_01": skirt_maxi,
    "bottom_skirt_tulip_01": skirt_tulip,
    "bag_heart_01": heart_purse,
    "bag_tote_01": tote,
    "bag_bunny_01": bunny_satchel,
})


def _low_shoe(x, toe, mat, sole_mat, top=0.37):
    """A low shoe round the end of her leg: a thin sole, a round toe and a heel cup, open above."""
    sole = loft("sole", [(z, toe, -0.124, w, d) for z, w, d in [(0.1, 0.2, 0.3), (0.11, 0.232, 0.365), (0.15, 0.234, 0.367)]], sole_mat)
    shoe = loft("shoe", [(z, toe, -0.13, w, d) for z, w, d in [(0.14, 0.226, 0.355), (0.24, 0.226, 0.35), (0.31, 0.205, 0.31), (top, 0.155, 0.21), (top + 0.015, 0.11, 0.11)]], mat)
    cup = loft("heel cup", [(z, x, 0, w, d) for z, w, d in [(0.15, 0.17, 0.2), (0.28, 0.16, 0.19), (0.33, 0.165, 0.19)]], mat)
    return sole, shoe, cup


def mary_janes():
    """Shiny round-toed mary janes with a strap over the instep and a button at its end."""
    patent = material("patent", "vinyl")
    trim_mat = material("mary jane trim", "clay")
    main, trim = [], []
    for s in (-1, 1):
        x = 0.246 * s
        toe = x + s * 0.039
        sole, _, cup = _low_shoe(x, toe, patent, trim_mat)
        # a low, flat toe, so the strap over her ankle stands clear above it
        shoe = loft("shoe", [(z, toe, -0.13, w, d) for z, w, d in [(0.14, 0.226, 0.355), (0.22, 0.226, 0.35), (0.275, 0.2, 0.3), (0.305, 0.15, 0.2), (0.315, 0.1, 0.1)]], patent)
        trim.append(sole)
        main += [shoe, cup]
        # the strap over the front of her ankle, shiny like the shoe against her skin, with a pale button
        main.append(curve_tube("strap", [(x - 0.16, 0.0, 0.3), (x - 0.11, -0.1, 0.4), (x, -0.135, 0.45), (x + 0.11, -0.1, 0.4), (x + 0.16, 0.0, 0.3)], 0.036, patent))
        trim.append(ellipsoid("button", (x + s * 0.11, -0.115, 0.405), (0.035, 0.025, 0.035), trim_mat))
        trim.append(ellipsoid("toe bow", (toe, -0.47, 0.3), (0.05, 0.025, 0.03), trim_mat))
    return {"main": main, "trim": trim}


def ballet_slippers():
    """Soft satin ballet slippers with ribbons criss-crossed up her shins and a little bow on each toe."""
    satin = material("satin", "felt")
    ribbon = material("ribbon", "vinyl")
    main, trim = [], []
    for s in (-1, 1):
        x = 0.246 * s
        toe = x + s * 0.035
        sole, shoe, cup = _low_shoe(x, toe, satin, satin, top=0.33)
        main += [sole, shoe, cup]
        for turn in (1, -1):
            pts = []
            for i in range(9):
                a = turn * i * math.pi / 2.0 - math.pi / 2
                r = 0.128 + 0.003 * i
                pts.append((x + r * math.cos(a), r * math.sin(a), 0.3 + 0.055 * i))
            trim.append(curve_tube("ribbon", pts, 0.017, ribbon))
        trim.append(torus("ankle tie", (x, 0, 0.78), 0.126, 0.017, ribbon, rot=(0, 0, 0)))
        for b in (-1, 1):
            trim.append(ellipsoid("bow loop", (toe + b * 0.045, -0.44, 0.34), (0.04, 0.02, 0.025), ribbon, rot=(0, b * 0.5, 0)))
        trim.append(ellipsoid("bow knot", (toe, -0.455, 0.34), (0.02, 0.02, 0.02), ribbon))
    return {"main": main, "trim": trim}


def cowboy_boots():
    """Cowboy boots: a pointed toe, a block heel, a tall leg with a dip at the front and a star on each."""
    leather = material("western", "vinyl")
    detail = material("western trim", "vinyl")
    main, trim = [], []
    for s in (-1, 1):
        x = 0.24 * s
        toe = x + s * 0.03
        main.append(loft("toe", [(z, toe, -0.16, w, d) for z, w, d in [(0.15, 0.2, 0.36), (0.3, 0.205, 0.37), (0.38, 0.17, 0.3), (0.43, 0.115, 0.17), (0.445, 0.07, 0.07)]], leather))
        main.append(loft("shaft", [(z, x, 0, w, d) for z, w, d in [(0.2, 0.19, 0.22), (0.5, 0.18, 0.2), (0.8, 0.195, 0.2), (0.88, 0.215, 0.215)]], leather))
        trim.append(loft("sole", [(z, toe, -0.16, w, d) for z, w, d in [(0.11, 0.2, 0.36), (0.12, 0.21, 0.375), (0.155, 0.21, 0.375)]], detail))
        trim.append(box("heel", (x, 0.08, 0.13), (0.3, 0.2, 0.09), detail, bevel=0.02))
        # the dip at the top of the shaft, front and back, and the stitching under it
        trim.append(curve_tube("top", [(x - 0.2, -0.04, 0.9), (x - 0.1, -0.19, 0.86), (x, -0.215, 0.8), (x + 0.1, -0.19, 0.86), (x + 0.2, -0.04, 0.9)], 0.022, detail))
        trim.append(curve_tube("stitch", [(x - 0.17, -0.1, 0.66), (x - 0.08, -0.19, 0.6), (x, -0.205, 0.53), (x + 0.08, -0.19, 0.6), (x + 0.17, -0.1, 0.66)], 0.014, detail))
        pts = []
        for i in range(10):
            a = math.pi / 2 + i * math.pi / 5
            r = 0.075 if i % 2 == 0 else 0.032
            pts.append((x + r * math.cos(a), -0.205, 0.7 + r * math.sin(a)))
        trim.append(curve_tube("star", pts, 0.018, detail, cyclic=True))
        trim.append(ellipsoid("star middle", (x, -0.2, 0.705), (0.035, 0.012, 0.035), detail))
    return {"main": main, "trim": trim}


BUILD.update({
    "shoes_maryjanes_01": mary_janes,
    "shoes_ballet_01": ballet_slippers,
    "shoes_cowboy_01": cowboy_boots,
})
