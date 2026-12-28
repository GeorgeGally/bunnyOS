"""Render every view of each wardrobe layer to raw PNGs.

    blender -b --python art/render_all.py -- OUT_DIR [--angles 0,10] [--res 504] [--samples 18] [--only id,id] [--skip-base]

Raw PNGs are straight-alpha, 3:4, white-albedo shade images (faces carry real colours). `bake.py`
shrinks them to WebP and writes items.json.
"""

import os
import sys
import time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import lib  # noqa
import character  # noqa
import items  # noqa
import catalog  # noqa

argv = sys.argv[sys.argv.index("--") + 1 :]
out = argv[0]
opt = {"--res": "504", "--samples": "18", "--only": "", "--skip-base": None}
i = 1
while i < len(argv):
    if argv[i] == "--skip-base":
        opt["--skip-base"] = True
        i += 1
    else:
        opt[argv[i]] = argv[i + 1]
        i += 2
W = int(opt["--res"])
H = W * 4 // 3
only = set(filter(None, opt["--only"].split(",")))

lib.reset()
lib.setup_scene(W, H, int(opt["--samples"]))
os.makedirs(os.path.join(out, "base"), exist_ok=True)
os.makedirs(os.path.join(out, "items"), exist_ok=True)

t0 = time.time()


angles = [int(a) for a in opt["--angles"].split(",")] if "--angles" in opt else catalog.ANGLES
scene = lib.bpy.context.scene
lib.bpy.context.view_layer.update()
camera = scene.camera.matrix_world.copy()
scene.render.use_persistent_data = True


def shot(file, objs, holdouts=(), shadows=()):
    for angle in angles:
        scene.camera.matrix_world = lib.Matrix.Rotation(lib.math.radians(-angle), 4, "Z") @ camera
        path = os.path.join(out, f"turn/{angle}" if angle else "", file + ".png")
        lib.render_layer(path, objs, holdouts, shadows)
        print(f"[{time.time() - t0:6.1f}s] {os.path.relpath(path, out)}", flush=True)


head = character.build_head()["main"]
if not opt["--skip-base"]:

    def wants(name):
        return not only or "base" in only or name in only

    if wants("head"):
        shade = character.build_hair("long")["front"]
        shot("base/head", head, shadows=shade)
    body = character.build_body()["main"]
    if wants("body"):
        shot("base/body", body, shadows=head)
    for kind in catalog.BASES["face"]["ids"]:
        if wants("face_" + kind):
            f = character.build_face(kind)
            shot(f"base/face_{kind}", f["main"])
    for style in catalog.BASES["hair"]["ids"]:
        if not wants("hair_" + style):
            continue
        h = character.build_hair(style)
        shot(f"base/hair_{style}.back", h["back"], shadows=head + body)
        shot(f"base/hair_{style}.front", h["front"] + h["trim"], holdouts=head)
        if h["trim"]:
            shot(f"base/hair_{style}.trim", h["trim"], holdouts=h["front"])
    for obj in list(scene.objects):
        if obj.type in {"MESH", "CURVE"} and obj not in head:
            lib.bpy.data.objects.remove(obj, do_unlink=True)

for it in items.ITEMS:
    if only and it["id"] not in only:
        continue
    r = it["build"]()
    cover = it.get("cover", True)
    shadows = head if it["z"] < 90 else []
    shot(f"items/{it['id']}.shade", r["main"] + (r["trim"] if cover else []), shadows=shadows)
    if r["trim"]:
        shot(f"items/{it['id']}.trim", r["trim"], holdouts=r["main"], shadows=shadows)
    for obj in r["main"] + r["trim"]:
        lib.bpy.data.objects.remove(obj, do_unlink=True)
print("done", round(time.time() - t0, 1), "s")
