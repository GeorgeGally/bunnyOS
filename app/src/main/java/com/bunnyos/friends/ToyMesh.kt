package com.bunnyos.friends

import com.bunnyos.friends.face.FaceRig
import kotlin.math.*

internal fun mix(a: Int, b: Int, weight: Float): Int {
    val w = weight.coerceIn(0f, 1f)
    fun channel(shift: Int): Int {
        val from = (a shr shift) and 255
        return (from + (((b shr shift) and 255) - from) * w).roundToInt() shl shift
    }
    return channel(16) or channel(8) or channel(0)
}

/**
 * A toy is a set of surfaces swept along curves. Model coordinates are in head radii,
 * +Y down and +Z towards the viewer. Compute smooth normals once, including for bent
 * parts like the cat's tail, then only turn and relight the vertices during a drag.
 */
internal class ToyMesh(private val top: Float, private val bottom: Float) {
    internal class Point(var x: Float, var y: Float, var z: Float, val color: Int) {
        var nx = 0f
        var ny = 0f
        var nz = 0f
        var sx = 0f
        var sy = 0f
        var depth = 0f
        var occlusion = 0f
        var red = 0f
        var green = 0f
        var blue = 0f

        fun normal(top: Point, bottom: Point, left: Point, right: Point) {
            val ux = bottom.x - top.x
            val uy = bottom.y - top.y
            val uz = bottom.z - top.z
            val vx = right.x - left.x
            val vy = right.y - left.y
            val vz = right.z - left.z
            nx = uy * vz - uz * vy
            ny = uz * vx - ux * vz
            nz = ux * vy - uy * vx
            val length = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-12f)
            nx /= length
            ny /= length
            nz /= length
        }

        /** Pose the vertex with the bone matrix at [o] in [m], then light and project it. */
        fun project(m: FloatArray, o: Int, scale: Float, cx: Float, cy: Float) {
            val px = m[o] * x + m[o + 1] * y + m[o + 2] * z + m[o + 3]
            val py = m[o + 4] * x + m[o + 5] * y + m[o + 6] * z + m[o + 7]
            val pz = m[o + 8] * x + m[o + 9] * y + m[o + 10] * z + m[o + 11]
            val tx = m[o] * nx + m[o + 1] * ny + m[o + 2] * nz
            val ty = m[o + 4] * nx + m[o + 5] * ny + m[o + 6] * nz
            val tz = m[o + 8] * nx + m[o + 9] * ny + m[o + 10] * nz
            depth = pz
            sx = cx + px * scale
            sy = cy + (py + .065f * depth) * scale

            val right = tx
            val front = (tz - .065f * ty).coerceIn(0f, 1f)
            // Large warm softbox, cool rim, and light reflected from the floor.
            val light = -.51f * right - .64f * ty + .57f * front
            val rim = (1f - front).pow(3)
            val shine = max(0f, -.28f * right - .38f * ty + .88f * front).pow(12)
            val shade = .81f + .255f * light + .105f * max(0f, ty) - occlusion
            val gloss = (18f * shine + 28f * rim) * (1f - occlusion * 2f)
            red = (color shr 16) * shade + gloss + 7f
            green = (color shr 8 and 255) * shade + gloss + 4f * rim
            blue = (color and 255) * shade + gloss + 14f * rim + 12f * (1f - light) + 35f * occlusion
        }
    }

    internal class Surface(val rows: Int, val sides: Int, val vertices: Array<Point>, val castsShadow: Boolean, val part: Int) {
        var visible = true

        fun at(i: Int, j: Int) = vertices[i * sides + j.mod(sides)]

        /** Recompute after moving vertices. */
        fun normals() {
            for (i in 0..rows) for (j in 0 until sides) {
                at(i, j).normal(at(max(0, i - 1), j), at(min(rows, i + 1), j), at(i, j - 1), at(i, j + 1))
            }
        }
    }

    private val surfaces = mutableListOf<Surface>()
    private val still = Rig()

    /** The parts of the face that change shape; null until a model has one. */
    var face: FaceRig? = null

    fun surfaces(part: Int) = surfaces.filter { it.part == part }

    /** The bone that surfaces added from now on belong to. */
    var part = Part.BODY

    fun sweep(rows: Int, sides: Int, castsShadow: Boolean = true, section: (t: Float, cosA: Float, sinA: Float) -> Point): Surface {
        val ring = Surface(rows, sides, Array((rows + 1) * sides) { index ->
            val angle = (index % sides) * (2f * PI.toFloat() / sides)
            val t = (index / sides / rows.toFloat()).coerceIn(.0001f, .9999f)
            section(t, cos(angle), sin(angle))
        }, castsShadow, part)
        ring.normals()
        surfaces.add(ring)
        return ring
    }

    /** Approximate each solid by an ellipsoid for soft contact shadows. Bake once so
     * turning costs the same regardless of how many parts touch a given surface. */
    fun shadeContacts() {
        for (part in surfaces) {
            if (!part.castsShadow) continue
            val points = part.vertices
            val rx = (points.maxOf { it.x } - points.minOf { it.x }) * .5f
            val ry = (points.maxOf { it.y } - points.minOf { it.y }) * .5f
            val rz = (points.maxOf { it.z } - points.minOf { it.z }) * .5f
            val r = minOf(rx, ry, rz)
            if (r < .055f) continue
            val x = points.minOf { it.x } + rx
            val y = points.minOf { it.y } + ry
            val z = points.minOf { it.z } + rz
            val fade = min(.32f, r * .85f)
            for (other in surfaces) {
                if (other === part) continue
                for (p in other.vertices) {
                    val dx = x - p.x
                    val dy = y - p.y
                    val dz = z - p.z
                    if (abs(dx) > rx + fade || abs(dy) > ry + fade || abs(dz) > rz + fade) continue
                    val facing = (dx * p.nx + dy * p.ny + dz * p.nz) / r
                    if (facing < -.5f) continue
                    val distance = sqrt((dx / rx).pow(2) + (dy / ry).pow(2) + (dz / rz).pow(2))
                    val proximity = (1f - (distance - 1f) * r / fade).coerceIn(0f, 1f)
                    val shade = proximity * proximity * (.11f + .15f * facing.coerceIn(-.5f, 1f))
                    p.occlusion = max(p.occlusion, shade)
                }
            }
        }
    }

    /** Frame an isolated head or accessory, including its projected depth. */
    fun thumbnail(size: Int): IntArray {
        val left = surfaces.minOf { it.vertices.minOf { p -> p.x } }
        val right = surfaces.maxOf { it.vertices.maxOf { p -> p.x } }
        val top = surfaces.minOf { it.vertices.minOf { p -> p.y + .065f * p.z } }
        val bottom = surfaces.maxOf { it.vertices.maxOf { p -> p.y + .065f * p.z } }
        val scale = .96f * size / max(right - left, bottom - top)
        val pixels = IntArray(size * size)
        still.reset()
        draw(still, size, pixels, FloatArray(pixels.size) { Float.NEGATIVE_INFINITY }, scale,
            (size - (left + right) * scale) / 2f, (size - (top + bottom) * scale) / 2f)
        return pixels
    }

    /** The caller owns the buffers and can reuse them across outfits and frames. */
    fun render(angle: Float, size: Int, pixels: IntArray, depths: FloatArray) {
        still.reset()
        still[Part.ROOT, Ch.RY] = angle
        still.solve()
        render(still, size, pixels, depths, top, bottom)
    }

    /** Draw the posed toy. Widen [from] and [to] (model units) to leave room to hop. */
    fun render(rig: Rig, size: Int, pixels: IntArray, depths: FloatArray, from: Float = top, to: Float = bottom) {
        pixels.fill(0, 0, size * size)
        depths.fill(Float.NEGATIVE_INFINITY, 0, size * size)
        val scale = .94f * size / (to - from)
        draw(rig, size, pixels, depths, scale, size * .5f, size * .5f - (from + to) * .5f * scale)
    }

    private fun draw(rig: Rig, size: Int, pixels: IntArray, depths: FloatArray, scale: Float, cx: Float, cy: Float) {
        for (surface in surfaces) {
            if (!surface.visible) continue
            val o = surface.part * 12
            for (p in surface.vertices) p.project(rig.world, o, scale, cx, cy)
            for (i in 0 until surface.rows) for (j in 0 until surface.sides) {
                val a = surface.at(i, j)
                val b = surface.at(i + 1, j)
                val d = surface.at(i, j + 1)
                val e = surface.at(i + 1, j + 1)
                triangle(a, b, d, size, pixels, depths)
                triangle(b, e, d, size, pixels, depths)
            }
        }
    }

    private fun triangle(a: Point, b: Point, c: Point, width: Int, rgb: IntArray, z: FloatArray) {
        val bx = b.sx - a.sx
        val by = b.sy - a.sy
        val cx = c.sx - a.sx
        val cy = c.sy - a.sy
        val area = bx * cy - by * cx
        if (area <= .00001f) return
        val left = max(0, minOf(a.sx, b.sx, c.sx).toInt())
        val right = min(width - 1, maxOf(a.sx, b.sx, c.sx).toInt())
        val top = max(0, minOf(a.sy, b.sy, c.sy).toInt())
        val bottom = min(width - 1, maxOf(a.sy, b.sy, c.sy).toInt())
        for (y in top..bottom) {
            val py = y + .5f - a.sy
            for (x in left..right) {
                val px = x + .5f - a.sx
                val u = (px * cy - py * cx) / area
                val v = (bx * py - by * px) / area
                val w = 1f - u - v
                if (u < 0f || v < 0f || w < 0f) continue
                val pos = y * width + x
                val depth = a.depth * w + b.depth * u + c.depth * v
                if (depth <= z[pos]) continue
                z[pos] = depth
                fun blend(r: Float, s: Float, t: Float) = (r * w + s * u + t * v).toInt().coerceIn(0, 255)
                rgb[pos] = -0x1000000 or (blend(a.red, b.red, c.red) shl 16) or
                    (blend(a.green, b.green, c.green) shl 8) or blend(a.blue, b.blue, c.blue)
            }
        }
    }
}
