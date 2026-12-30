"""Preview compositor (runs inside Blender's python, which has numpy).

Mirrors what the app does: lit dyes with reflected highlights and straight-alpha over. Used for the contact sheet and for
checking looks before shipping.

    blender -b --python compose.py -- out.png "#bg" layer.png:#tint layer2.png:#tint ...
"""

import sys

import bpy
import numpy as np


def load(path):
    img = bpy.data.images.load(path)
    img.colorspace_settings.name = "Non-Color"
    img.alpha_mode = "STRAIGHT"
    w, h = img.size
    a = np.array(img.pixels[:], dtype=np.float32).reshape(h, w, 4)
    bpy.data.images.remove(img)
    return a[::-1]  # top row first


def save(arr, path):
    h, w, _ = arr.shape
    img = bpy.data.images.new("out", w, h, alpha=True)
    img.colorspace_settings.name = "Non-Color"
    img.alpha_mode = "STRAIGHT"
    img.pixels.foreach_set(arr[::-1].reshape(-1))
    img.filepath_raw = path
    img.file_format = "PNG"
    img.save()


def hex_rgb(h):
    h = h.lstrip("#")
    return np.array([int(h[i : i + 2], 16) / 255.0 for i in (0, 2, 4)], dtype=np.float32)


def over(dst, src_rgb, src_a):
    a = src_a[..., None]
    dst[..., :3] = src_rgb * a + dst[..., :3] * (1 - a)
    dst[..., 3:] = a + dst[..., 3:] * (1 - a)
    return dst


def composite(layers, bg=None, size=None):
    """layers: list of (path or array, tint hex or None). Returns float image."""
    out = None
    for src, tint in layers:
        a = load(src) if isinstance(src, str) else src
        if out is None:
            h, w, _ = a.shape
            out = np.zeros((h, w, 4), dtype=np.float32)
            if bg:
                out[..., :3] = hex_rgb(bg)
                out[..., 3] = 1.0
        rgb = a[..., :3]
        if tint:
            dye = hex_rgb(tint)
            light = np.maximum(0, (rgb - 0.71) / 0.29)
            rgb = np.minimum(1, rgb * dye * 1.13 + light**2 * (1 - dye) * 0.52)
        over(out, rgb, a[..., 3])
    return out


if __name__ == "__main__":
    args = sys.argv[sys.argv.index("--") + 1 :]
    out_path, bg = args[0], args[1]
    layers = []
    for spec in args[2:]:
        p, _, t = spec.partition(":")
        layers.append((p, t or None))
    save(composite(layers, bg), out_path)
