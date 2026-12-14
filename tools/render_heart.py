"""Renders the puffy heart on the heart rate screen. Run: python3 tools/render_heart.py"""
import math, pathlib, struct, zlib

N = 420                      # picture size in pixels
C, W = (210.0, 205.0), 168.0  # centre and half-width unit, as in the on-screen drawing


def bezier(a, b, c, d, steps=90):
    for i in range(steps):
        t = i / steps
        u = 1 - t
        yield tuple(u * u * u * a[k] + 3 * u * u * t * b[k] + 3 * u * t * t * c[k] + t * t * t * d[k] for k in (0, 1))


def at(x, y):
    return (C[0] + x * W, C[1] + y * W)


outline = [*bezier(at(0, .86), at(-1.5, -.05), at(-.9, -1.15), at(0, -.55)),
           *bezier(at(0, -.55), at(.9, -1.15), at(1.5, -.05), at(0, .86))]


def spans(y):
    xs = sorted(a[0] + (y - a[1]) / (b[1] - a[1]) * (b[0] - a[0])
                for a, b in zip(outline, outline[1:] + outline[:1]) if (a[1] <= y) != (b[1] <= y))
    return zip(xs[::2], xs[1::2])


# coverage, four samples each way, for a smooth edge
alpha = [[0.0] * N for _ in range(N)]
for row in range(N):
    for s in range(4):
        for left, right in spans(row + (s + .5) / 4):
            for col in range(max(0, int(left)), min(N, int(right) + 1)):
                alpha[row][col] += max(0.0, min(col + 1, right) - max(col, left)) / 4

# distance from the edge, then a dome over it
far = 1e9
dist = [[far if alpha[y][x] > .5 else 0.0 for x in range(N)] for y in range(N)]
for ys, xs, back in ((range(1, N - 1), range(1, N - 1), -1), (range(N - 2, 0, -1), range(N - 2, 0, -1), 1)):
    for y in ys:
        for x in xs:
            dist[y][x] = min(dist[y][x], dist[y][x + back] + 1, dist[y + back][x] + 1,
                             dist[y + back][x - 1] + 1.4142, dist[y + back][x + 1] + 1.4142)
reach = 105.0
height = [[reach * .95 * math.sqrt(max(0.0, 1 - (1 - min(d / reach, 1)) ** 2)) for d in line] for line in dist]


def blur(grid, r):
    def run(line):
        total, out = sum(line[:r]), []
        for i in range(len(line)):
            total += (line[i + r] if i + r < len(line) else 0) - (line[i - r - 1] if i - r - 1 >= 0 else 0)
            out.append(total / (2 * r + 1))
        return out
    grid = [run(line) for line in grid]
    return [list(col) for col in zip(*[run(list(col)) for col in zip(*grid)])]


# enough smoothing to lose the creases a distance field leaves down the middle
for _ in range(4):
    height = blur(height, 16)


def unit(v):
    n = math.sqrt(sum(c * c for c in v))
    return tuple(c / n for c in v)


light = unit((-.5, -.65, .57))
half = unit((light[0], light[1], light[2] + 1))


def mix(a, b, t):
    t = max(0.0, min(1.0, t))
    return tuple(a[k] + (b[k] - a[k]) * t for k in range(3))


deep, base, lit = (150, 22, 34), (236, 66, 62), (255, 140, 118)
rows = []
for y in range(N):
    line = bytearray([0])
    for x in range(N):
        a = min(1.0, alpha[y][x])
        if a <= 0:
            line += bytes(4)
            continue
        dx = height[y][min(x + 1, N - 1)] - height[y][max(x - 1, 0)]
        dy = height[min(y + 1, N - 1)][x] - height[max(y - 1, 0)][x]
        n = unit((-dx / 2, -dy / 2, 1))
        diffuse = sum(n[k] * light[k] for k in range(3))
        colour = mix(deep, base, (diffuse + .25) / .9)
        colour = mix(colour, lit, (diffuse - .62) / .38)
        # light bouncing back off the dial along the underside
        colour = mix(colour, (255, 122, 100), max(0.0, n[1]) * (1 - n[2]) * .75)
        shine = max(0.0, sum(n[k] * half[k] for k in range(3)))
        colour = mix(colour, (255, 250, 244), shine ** 40 * .85 + shine ** 9 * .16)
        line += bytes([int(colour[0]), int(colour[1]), int(colour[2]), int(a * 255)])
    rows.append(bytes(line))


def chunk(kind, data):
    return struct.pack('>I', len(data)) + kind + data + struct.pack('>I', zlib.crc32(kind + data))


target = pathlib.Path(__file__).resolve().parent.parent / 'app/src/main/res/drawable-nodpi/heart_puffy.png'
target.write_bytes(b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', struct.pack('>IIBBBBB', N, N, 8, 6, 0, 0, 0))
                   + chunk(b'IDAT', zlib.compress(b''.join(rows), 9)) + chunk(b'IEND', b''))
print(target)
