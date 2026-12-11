"""Bake the circuit's flat-shaded car sprites. Run with Python 3 and Pillow."""

from pathlib import Path

from PIL import Image, ImageChops, ImageDraw, ImageFilter

OUTPUT = Path(__file__).resolve().parents[1] / "app/src/main/res/drawable-nodpi"
SCALE = 8
SIZE = (240, 360)
IVORY = "#f4e6c9"
STONE = "#c6b599"
INK = "#201e22"


def car(body, shade, light, player=False):
    # Overhead model in a 100 x 150 frame. Each polygon is one painted face.
    sprite = Image.new("RGBA", (100 * SCALE, 150 * SCALE))
    pen = ImageDraw.Draw(sprite)

    def face(colour, *vertices):
        pen.polygon([(x * SCALE, y * SCALE) for x, y in vertices], fill=colour)

    # Open space between the axle, nose and front wing is part of the silhouette.
    face(INK, (9, 30), (50, 41), (91, 30), (90, 34), (50, 51), (10, 34))
    face(INK, (9, 119), (50, 108), (91, 119), (91, 123), (50, 117), (9, 123))
    for x, y, width, length in [(2, 20, 18, 27), (80, 20, 18, 27),
                                 (0, 105, 21, 33), (79, 105, 21, 33)]:
        face(INK, (x + 3, y), (x + width - 3, y), (x + width, y + 4),
             (x + width, y + length - 4), (x + width - 3, y + length),
             (x + 3, y + length), (x, y + length - 4), (x, y + 4))
        face("#464247", (x + 3, y), (x + width - 3, y), (x + width, y + 4),
             (x + 5, y + 5), (x, y + length - 4), (x, y + 4))

    # A scarf of ivory across the player's wing, a swept arrow on the rivals.
    sweep = 4 if player else 11
    face(IVORY, (15, sweep), (50, 1), (85, sweep), (85, sweep + 7),
         (55, 13), (45, 13), (15, sweep + 7))
    face(STONE, (15, sweep + 7), (45, 13), (55, 13), (85, sweep + 7),
         (83, sweep + 11), (50, 18), (17, sweep + 11))

    shoulder = 20 if player else 16
    face(shade, (47, 0), (53, 0), (61, 49), (100 - shoulder, 64),
         (100 - shoulder, 98), (61, 121), (57, 141), (43, 141), (39, 121),
         (shoulder, 98), (shoulder, 64), (39, 49))
    face(body, (47, 0), (53, 0), (61, 49), (100 - shoulder, 64),
         (68, 91), (53, 123), (47, 123), (32, 91), (shoulder, 64), (39, 49))
    face(light, (50, 4), (53, 0), (61, 49), (100 - shoulder, 64),
         (63, 66), (51, 48))
    # The two broad sidepods carry the livery; the dark sill gives them depth.
    face(IVORY if player else light, (shoulder, 67), (38, 75), (42, 112),
         (shoulder, 98))
    face(IVORY if player else body, (100 - shoulder, 67), (100 - shoulder, 98),
         (58, 112), (62, 75))
    face(STONE if player else shade, (shoulder, 67), (shoulder + 6, 91),
         (42, 112), (shoulder, 98))
    face(IVORY, (39, 81), (61, 81), (57, 113), (50, 128), (43, 113))
    face(STONE, (39, 81), (48, 99), (50, 128), (43, 113))
    face(INK, (44, 55), (56, 55), (61, 67), (58, 81), (51, 87),
         (43, 82), (39, 69))
    face("#ffce42" if player else IVORY, (45, 65), (52, 62), (57, 67),
         (56, 74), (50, 78), (44, 74), (43, 69))
    face("#a8691e" if player else STONE, (43, 69), (50, 73), (57, 69),
         (56, 74), (50, 78), (44, 74))
    face(body if player else IVORY, (20, 135), (80, 135), (80, 149), (20, 149))
    face(IVORY if player else light, (20, 135), (80, 135), (77, 143), (22, 143))

    return sprite.resize(SIZE, Image.Resampling.LANCZOS)


def cast_shadow(sprite):
    # Match the padding and light direction used by RaceScene.drawCar.
    w, h = SIZE
    mask = Image.new("L", (round(w * 1.6), round(h * 1.4)))
    for step in range(13):
        fraction = step / 12
        layer = Image.new("L", mask.size)
        layer.paste(sprite.getchannel("A"), (round(w * (.30 - .23 * fraction)),
                                             round(h * (.20 + .20 * fraction))))
        layer = layer.filter(ImageFilter.GaussianBlur(1.5 + 7 * fraction))
        layer = layer.point(lambda alpha: round(alpha * (.92 - .72 * fraction)))
        mask = ImageChops.lighter(mask, layer)
    shadow = Image.new("RGBA", mask.size)
    shadow.putalpha(mask)
    return shadow.resize((mask.width // 2, mask.height // 2), Image.Resampling.LANCZOS)


if __name__ == "__main__":
    player = car("#e13f30", "#942a2b", "#ff7760", player=True)
    sprites = {
        "race": player,
        "rival": car("#246080", "#19364b", "#5691a6"),
        "ochre": car("#dc982f", "#915323", "#f4c365"),
        "jade": car("#397b69", "#25473e", "#7bab88"),
        "shadow": cast_shadow(player),
    }
    for name, sprite in sprites.items():
        sprite.save(OUTPUT / f"circuit_{name}.webp", lossless=True, method=6)
