#!/usr/bin/env python3
"""Shrink raw renders to small WebP and write items.json.

    python3 art/bake.py RAW_DIR ASSET_DIR      (needs ImageMagick `magick` and `cwebp`)

Raw views are 3:4 PNGs. Each WebP is a crop on a 480x640 canvas. The manifest records its origin.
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
raw, out = sys.argv[1], sys.argv[2]
angles = catalog.ANGLES


def sh(*args):
    return subprocess.run(args, check=True, capture_output=True, text=True).stdout.strip()


def render_crop(job):
    """Only ship visible pixels. Remember each origin in full-canvas coordinates."""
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
            raise ValueError(f"empty layer: {src}")
        x, y = int(left), int(top)
        os.makedirs(os.path.dirname(dst), exist_ok=True)
        sh(
            "cwebp",
            "-quiet",
            "-q",
            "93",
            "-alpha_q",
            "95",
            "-m",
            "5",
            "-exact",
            "-crop",
            left,
            top,
            str(width),
            str(height),
            small,
            "-o",
            dst,
        )
        return file, [x, y, x + width, y + height]


names = ["base/body", "base/head"]
names += [f"base/face_{fid}" for fid in catalog.BASES["face"]["ids"]]
for hid in catalog.BASES["hair"]["ids"]:
    names.extend([f"base/hair_{hid}.back", f"base/hair_{hid}.front"])
    if hid == "braids":
        names.append(f"base/hair_{hid}.trim")
for item in catalog.ITEMS:
    names.extend([f"items/{item['id']}.shade", f"items/{item['id']}.trim"])

with ThreadPoolExecutor(max_workers=4) as pool:
    boxes = dict(pool.map(render_crop, [(a, n) for a in angles for n in names]))
total = sum(os.path.getsize(f"{out}/{file}") for file in boxes)

man = {
    "version": 2,
    "angles": angles,
    "origins": {file: box[:2] for file, box in boxes.items()},
    "canvas": {"w": W, "h": H},
    "swatches": catalog.SWATCHES,
    "patterns": catalog.PATTERNS,
    "look": catalog.DEFAULT_LOOK,
    "categories": catalog.CATEGORIES,
}
b = catalog.BASES
man["body"] = {"file": "base/body.webp", "z": b["body"]["z"]}
man["head"] = {"file": "base/head.webp", "z": b["head"]["z"]}
man["faces"] = []
for fid in b["face"]["ids"]:
    man["faces"].append({"id": fid, "file": f"base/face_{fid}.webp", "z": b["face"]["z"]})
man["hair"] = []
for hid in b["hair"]["ids"]:
    e = {"id": hid, "backZ": b["hair"]["back_z"], "frontZ": b["hair"]["front_z"]}
    if f"base/hair_{hid}.back.webp" in boxes:
        e["back"] = f"base/hair_{hid}.back.webp"
    if f"base/hair_{hid}.front.webp" in boxes:
        e["front"] = f"base/hair_{hid}.front.webp"
    if f"base/hair_{hid}.trim.webp" in boxes:
        e["trim"] = f"base/hair_{hid}.trim.webp"
        e["trimColour"] = "#EE8FA7"
    man["hair"].append(e)
man["items"] = []
for it in catalog.ITEMS:
    iid = it["id"]
    box = boxes[f"items/{iid}.shade.webp"]
    tbox = boxes[f"items/{iid}.trim.webp"]
    box = [min(box[0], tbox[0]), min(box[1], tbox[1]), max(box[2], tbox[2]), max(box[3], tbox[3])]
    man["items"].append(
        {
            "id": iid,
            "slot": it["slot"],
            "z": it["z"],
            "tints": ["main", "trim"],
            "main": it["main"],
            "trim": it["trim"],
            "patternable": it["pattern"],
            "hides": it["hides"],
            "tags": it["tags"],
            "shade": f"items/{iid}.shade.webp",
            "trimFile": f"items/{iid}.trim.webp",
            "bounds": box,
        }
    )
with open(f"{out}/items.json", "w") as f:
    json.dump(man, f, separators=(",", ":"))
print(f"baked {len(man['items'])} items, {total / 1024:.0f} KB of WebP")
