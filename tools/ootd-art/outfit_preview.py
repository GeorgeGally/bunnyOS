"""Dress Pim from raw renders and write a preview PNG (or a contact sheet).

blender -b --python art/outfit_preview.py -- RAW_DIR OUT.png [item_id ...] [--hair bob] [--face dot] [--skin #hex] [--haircol #hex]
  [--sheet]   one tile per item id instead of a single outfit
"""

import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import compose
import items
import numpy as np

a = sys.argv[sys.argv.index("--") + 1 :]
raw, out = a[0], a[1]
ids, opt, sheet = (
    [],
    {"--hair": "bob", "--face": "dot", "--skin": "#FFDBC1", "--haircol": "#23212B", "--bg": "#F6F1EC"},
    False,
)
i = 2
while i < len(a):
    if a[i] == "--sheet":
        sheet = True
        i += 1
    elif a[i].startswith("--"):
        opt[a[i]] = a[i + 1]
        i += 2
    else:
        ids.append(a[i])
        i += 1
by_id = {it["id"]: it for it in items.ITEMS}


def layers_for(item_ids):
    L = []  # (z, path, tint)
    L.append((10, f"{raw}/base/hair_{opt['--hair']}.back.png", opt["--haircol"]))
    L.append((20, f"{raw}/base/body.png", opt["--skin"]))
    L.append((90, f"{raw}/base/head.png", opt["--skin"]))
    L.append((95, f"{raw}/base/face_{opt['--face']}.png", None))
    L.append((120, f"{raw}/base/hair_{opt['--hair']}.front.png", opt["--haircol"]))
    if opt["--hair"] == "braids":
        L.append((120.1, f"{raw}/base/hair_braids.trim.png", "#EE8FA7"))
    for iid in item_ids:
        it = by_id[iid]
        L.append((it["z"], f"{raw}/items/{iid}.shade.png", it["main"]))
        t = f"{raw}/items/{iid}.trim.png"
        if os.path.exists(t):
            L.append((it["z"] + 0.5, t, it["trim"]))
    L.sort(key=lambda x: x[0])
    return [(p, t) for _, p, t in L if os.path.exists(p)]


if sheet:
    tiles = []
    for iid in ids:
        tiles.append(compose.composite(layers_for([iid]), opt["--bg"]))
    cols = 5
    rows = (len(tiles) + cols - 1) // cols
    h, w, _ = tiles[0].shape
    img = np.ones((rows * h, cols * w, 4), dtype=np.float32)
    for k, t in enumerate(tiles):
        r, c = divmod(k, cols)
        img[r * h : (r + 1) * h, c * w : (c + 1) * w] = t
    compose.save(img, out)
else:
    compose.save(compose.composite(layers_for(ids), opt["--bg"]), out)
