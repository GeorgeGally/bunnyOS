"""Pack the supplied overhead running and clearance drawings. Run with Python 3 and Pillow."""

from math import pi, sin, sqrt
from pathlib import Path
from statistics import median

from PIL import Image, ImageChops, ImageDraw

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "design/hurdles/runner-sheet.png"
OUTPUT = ROOT / "app/src/main/res/drawable-nodpi"
PITCH = 280
CELL = 144
PIVOT = (72, 80)
# Matte the equipment below each toe. On the landing drawings the shoe overlaps the bar.
# Coordinates are in the unscaled source cells: cut height and the visible toe contour.
SHOE_EDGES = {
    11: (229, [(140, 228), (153, 228), (151, 231), (143, 231)]),
    12: (225, []),
    13: (210, [(140, 209), (152, 209), (150, 211), (143, 212)]),
    14: (209, [(130, 208), (144, 208), (142, 213), (136, 214), (131, 212)]),
    15: (205, [(130, 204), (144, 204), (142, 207), (134, 207)]),
    16: (215, [(128, 214), (136, 214), (136, 222), (135, 227), (129, 228), (127, 225)]),
    17: (228, [(128, 227), (136, 227), (136, 239), (134, 243), (129, 243), (127, 240)]),
}
KITS = {"red": None, "blue": (0.22, 0.64, 0.79), "navy": (0.19, 0.30, 0.37)}


def prepare(source, index):
    x, y = index % 5 * PITCH, index // 5 * PITCH
    tile = source.crop((x, y, x + PITCH, y + PITCH))
    # The source has different margins and two different figure scales. Register by the crown
    # of the head so the hands and feet can extend without moving the whole athlete.
    hair = [(x, y) for y in range(75, 175) for x in range(100, 185)
            if max(tile.getpixel((x, y))[:3]) < 58 and tile.getpixel((x, y))[3] > 190]
    head = tuple(median(axis) for axis in zip(*hair))
    scale = 0.46 * sqrt(875 / len(hair))
    alpha = tile.getchannel("A").point(lambda a: max(0, min(255, (a - 92) * 3)))
    if index in SHOE_EDGES:
        cut, toe = SHOE_EDGES[index]
        matte = Image.new("L", tile.size)
        matte.paste(255, (0, 0, PITCH, cut))
        if toe:
            ImageDraw.Draw(matte).polygon(toe, fill=255)
        alpha = ImageChops.multiply(alpha, matte)
    tile.putalpha(alpha)
    return tile, head, scale


def pack_frame(tile, head, scale, kit, index):
    tile = tile.copy()
    if kit:
        # Limit the dye to the red singlet. Preserve shoes, skin, fabric highlights and shadows.
        pixels = tile.load()
        for y in range(int(head[1])-57, int(head[1])+42):
            for x in range(int(head[0])-55, int(head[0])+55):
                r, g, b, a = pixels[x, y]
                weight = min(1, max(0, (min(r-g, r-b)-38)/28)) * min(1, max(0, (b-g+13)/14))
                if weight and a:
                    rgb = tuple(round(v*(1-weight) + (r*k + min(g,b)*0.23)*weight)
                                for v, k in zip((r,g,b), kit))
                    pixels[x, y] = (*rgb, a)

    # Face up the track. A common pivot and scale preserve the original airborne poses.
    hx, hy = head
    cell = tile.transform((CELL, CELL), Image.Transform.AFFINE,
                          (-1/scale, 0, hx + PIVOT[0]/scale, 0, -1/scale, hy + PIVOT[1]/scale),
                          Image.Resampling.BICUBIC)
    if index < 10:
        # The running drawings all show the same lead foot extended. Shorten the two
        # visible legs on the passing beat. The renderer alternates lead sides each step.
        reach = 0.42 + 0.58 * sin(pi * (index+0.5)/10)**2
        row1, row2 = PIVOT[1] - 16, PIVOT[1] + 22
        step = Image.new("RGBA", cell.size)
        front = cell.crop((0, 0, CELL, row1))
        front = front.resize((CELL, round(front.height*reach)), Image.Resampling.LANCZOS)
        step.paste(front, (0, row1-front.height))
        step.paste(cell.crop((0, row1, CELL, row2)), (0, row1))
        back = cell.crop((0, row2, CELL, CELL))
        step.paste(back.resize((CELL, round(back.height*reach)), Image.Resampling.LANCZOS), (0, row2))
        cell = step
    return cell


def main():
    source = Image.open(SOURCE).convert("RGBA")
    frames = [prepare(source, i) for i in range(20)]
    for name, kit in KITS.items():
        sheet = Image.new("RGBA", (5*CELL, 4*CELL))
        for i, (tile, head, scale) in enumerate(frames):
            frame = pack_frame(tile, head, scale, kit, i)
            left, top, right, bottom = frame.getchannel("A").getbbox()
            if min(left, top, CELL - right, CELL - bottom) < 1:
                raise ValueError(f"Frame {i} touches a cell edge")
            sheet.paste(frame, (i%5*CELL, i//5*CELL))
        sheet.save(OUTPUT / f"hurdler_{name}.webp", lossless=True, method=6)


if __name__ == "__main__":
    main()
