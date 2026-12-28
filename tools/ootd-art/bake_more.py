#!/usr/bin/env python3
"""Add newly rendered layers to bunnyOS's dress-up art without re-baking the rest.

    python3 tools/ootd-art/bake_more.py RAW_DIR app/src/main/assets/ootd ID [ID ...]

Each ID is an item id from catalog.ITEMS or hair_<style> for a style in catalog.BASES. RAW_DIR holds that layer's
renders at every angle (render_all.py --only ...). The WebPs are cropped like bake.py does, and items.json gains the
new origins, hair styles and items, in catalog order; everything already there is kept as it is.
"""

import json
import os
import subprocess
import sys
import tempfile
from concurrent.futures import ThreadPoolExecutor

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import catalog  # noqa: E402

W, H = 480, 640
raw, out, ids = sys.argv[1], sys.argv[2], sys.argv[3:]
angles = catalog.ANGLES


def sh(*args):
    return subprocess.run(args, check=True, capture_output=True, text=True).stdout.strip()


def crop(job):
    angle, name = job
    prefix = f"turn/{angle}/" if angle else ""
    src = f"{raw}/{prefix}{name}.png"
    file = f"{prefix}{name}.webp"
    dst = f"{out}/{file}"
    with tempfile.TemporaryDirectory() as tmp:
        small = os.path.join(tmp, "s.png")
        sh("magick", src, "-filter", "Lanczos", "-resize", f"{W}x{H}!", small)
        box = sh("magick", small, "-alpha", "extract", "-threshold", "1%", "-format", "%@", "info:")
        size, left, top = box.split("+")
        width, height = map(int, size.split("x"))
        if not width or not height:
            # a hair trim hidden at some angle (the ties inside side buns) is left out; anything else is an error
            if name.startswith("base/hair_") and name.endswith(".trim"):
                return file, None
            raise ValueError(f"empty layer: {src}")
        os.makedirs(os.path.dirname(dst), exist_ok=True)
        sh("cwebp", "-quiet", "-q", "93", "-alpha_q", "95", "-m", "5", "-exact", "-crop", left, top, str(width), str(height), small, "-o", dst)
        x, y = int(left), int(top)
        return file, [x, y, x + width, y + height]


names = []
for i in ids:
    if i.startswith("hair_"):
        names += [f"base/{i}.back", f"base/{i}.front"]
        if os.path.exists(f"{raw}/base/{i}.trim.png"):
            names.append(f"base/{i}.trim")
    else:
        names += [f"items/{i}.shade", f"items/{i}.trim"]
with ThreadPoolExecutor(max_workers=4) as pool:
    boxes = dict(pool.map(crop, [(a, n) for a in angles for n in names]))
for name in [n for n in names if n.endswith(".trim") and n.startswith("base/")]:
    files = [f"turn/{a}/{name}.webp" if a else f"{name}.webp" for a in angles]
    if any(boxes.get(f) is None for f in files):
        for f in files:
            boxes.pop(f, None)
            if os.path.exists(f"{out}/{f}"):
                os.remove(f"{out}/{f}")

path = f"{out}/items.json"
man = json.load(open(path))
for file, box in boxes.items():
    man["origins"][file] = box[:2]
b = catalog.BASES["hair"]
for i in ids:
    if not i.startswith("hair_"):
        continue
    hid = i[len("hair_"):]
    e = {"id": hid, "backZ": b["back_z"], "frontZ": b["front_z"], "back": f"base/{i}.back.webp", "front": f"base/{i}.front.webp"}
    if f"base/{i}.trim.webp" in boxes:
        e["trim"] = f"base/{i}.trim.webp"
        e["trimColour"] = "#EE8FA7"
    man["hair"] = [h for h in man["hair"] if h["id"] != hid] + [e]
for it in catalog.ITEMS:
    iid = it["id"]
    if iid not in ids:
        continue
    box = boxes[f"items/{iid}.shade.webp"]
    tbox = boxes[f"items/{iid}.trim.webp"]
    box = [min(box[0], tbox[0]), min(box[1], tbox[1]), max(box[2], tbox[2]), max(box[3], tbox[3])]
    entry = {
        "id": iid, "slot": it["slot"], "z": it["z"], "tints": ["main", "trim"], "main": it["main"], "trim": it["trim"],
        "patternable": it["pattern"], "hides": it["hides"], "tags": it["tags"],
        "shade": f"items/{iid}.shade.webp", "trimFile": f"items/{iid}.trim.webp", "bounds": box,
    }
    rest = [x for x in man["items"] if x["id"] != iid]
    # dresses stay last among shirts: stepping back from the first shirt lands on a dress
    at = next((n for n, x in enumerate(rest) if x["slot"] == "dress"), len(rest)) if it["slot"] == "top" else len(rest)
    man["items"] = rest[:at] + [entry] + rest[at:]
with open(path, "w") as f:
    json.dump(man, f, separators=(",", ":"))
print(f"added {len(ids)} layers sets, {len(boxes)} WebPs; {len(man['items'])} items, {len(man['hair'])} hair styles")
