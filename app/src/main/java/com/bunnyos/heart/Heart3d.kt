package com.bunnyos.heart

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A puffy heart as a real solid, so it can be turned. Units are half-widths: x right, y down,
 * z towards you. It is lit from the top left and drawn as shaded triangles.
 */
internal class Heart3d {
    private val around: List<Pair<Float, Float>> = buildList {
        fun curve(vararg p: Float) {
            for (i in 0 until STEPS) {
                val t = i / STEPS.toFloat()
                val u = 1 - t
                fun at(k: Int) = u * u * u * p[k] + 3 * u * u * t * p[k + 2] + 3 * u * t * t * p[k + 4] + t * t * t * p[k + 6]
                add(at(0) to at(1))
            }
        }
        curve(0f, .86f, -1.5f, -.05f, -.9f, -1.15f, 0f, -.55f)
        curve(0f, -.55f, .9f, -1.15f, 1.5f, -.05f, 0f, .86f)
    }
    private val sides = around.size
    private val count = 2 * (RINGS + 1) * sides
    private val points = FloatArray(count * 3)
    private val normals = FloatArray(count * 3)
    private val triangles: IntArray

    private fun vertex(face: Int, ring: Int, side: Int) = (face * (RINGS + 1) + ring) * sides + side % sides

    init {
        for (face in 0..1) for (ring in 0..RINGS) {
            // rings crowd towards the rim, where the surface turns over fastest
            val r = sin(ring / RINGS.toFloat() * HALF_PI)
            val z = DEPTH * sqrt(max(0f, 1f - r.pow(2.3f))) * if (face == 0) 1f else -1f
            around.forEachIndexed { side, (x, y) ->
                val i = vertex(face, ring, side) * 3
                points[i] = x * r
                points[i + 1] = CENTRE + (y - CENTRE) * r
                points[i + 2] = z
            }
        }
        val list = ArrayList<Int>()
        for (face in 0..1) for (ring in 0 until RINGS) for (side in 0 until sides) {
            val a = vertex(face, ring, side)
            val b = vertex(face, ring, side + 1)
            val c = vertex(face, ring + 1, side)
            val d = vertex(face, ring + 1, side + 1)
            // wound the same way seen from outside, so the far side can be told apart
            val quad = if (face == 0) intArrayOf(a, c, b, b, c, d) else intArrayOf(a, b, c, b, d, c)
            for (v in quad) list.add(v)
        }
        triangles = list.toIntArray()
        for (t in triangles.indices step 3) {
            val (a, b, c) = Triple(triangles[t] * 3, triangles[t + 1] * 3, triangles[t + 2] * 3)
            val ux = points[b] - points[a]; val uy = points[b + 1] - points[a + 1]; val uz = points[b + 2] - points[a + 2]
            val vx = points[c] - points[a]; val vy = points[c + 1] - points[a + 1]; val vz = points[c + 2] - points[a + 2]
            val nx = uy * vz - uz * vy; val ny = uz * vx - ux * vz; val nz = ux * vy - uy * vx
            for (v in intArrayOf(a, b, c)) { normals[v] += nx; normals[v + 1] += ny; normals[v + 2] += nz }
        }
        // the two halves meet at the rim: share their normals so no seam shows
        for (side in 0 until sides) {
            val f = vertex(0, RINGS, side) * 3
            val b = vertex(1, RINGS, side) * 3
            for (k in 0..2) { val both = normals[f + k] + normals[b + k]; normals[f + k] = both; normals[b + k] = both }
        }
        for (i in normals.indices step 3) {
            val n = sqrt(normals[i] * normals[i] + normals[i + 1] * normals[i + 1] + normals[i + 2] * normals[i + 2])
            if (n > 0f) for (k in 0..2) normals[i + k] /= n
        }
    }

    private val screen = FloatArray(count * 2)
    private val depth = FloatArray(count)
    private val shade = IntArray(count)
    private val order = LongArray(triangles.size / 3)
    private val outVerts = FloatArray(triangles.size * 2)
    private val outShades = IntArray(triangles.size * 2)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }

    /** Draws the heart turned by [angle] radians about its upright axis, one half-width being [w] pixels. */
    fun draw(canvas: Canvas, cx: Float, cy: Float, w: Float, angle: Float) {
        val ca = cos(angle); val sa = sin(angle)
        for (v in 0 until count) {
            val i = v * 3
            screen[v * 2] = cx + (points[i] * ca + points[i + 2] * sa) * w
            screen[v * 2 + 1] = cy + points[i + 1] * w
            depth[v] = points[i + 2] * ca - points[i] * sa
            shade[v] = light(normals[i] * ca + normals[i + 2] * sa, normals[i + 1], normals[i + 2] * ca - normals[i] * sa)
        }
        // keep the triangles that face us, furthest first
        var kept = 0
        for (t in order.indices) {
            val a = triangles[t * 3]; val b = triangles[t * 3 + 1]; val c = triangles[t * 3 + 2]
            val turn = (screen[b * 2] - screen[a * 2]) * (screen[c * 2 + 1] - screen[a * 2 + 1]) -
                (screen[b * 2 + 1] - screen[a * 2 + 1]) * (screen[c * 2] - screen[a * 2])
            if (turn <= 0f) continue
            val far = ((depth[a] + depth[b] + depth[c] + 6f) * 100_000f).toLong()
            order[kept++] = (far shl 20) or t.toLong()
        }
        order.sort(0, kept)
        var n = 0
        for (k in 0 until kept) {
            val t = (order[k] and 0xFFFFF).toInt()
            for (j in 0..2) {
                val v = triangles[t * 3 + j]
                outVerts[n] = screen[v * 2]
                outVerts[n + 1] = screen[v * 2 + 1]
                outShades[n / 2] = shade[v]
                n += 2
            }
        }
        canvas.drawVertices(Canvas.VertexMode.TRIANGLES, n, outVerts, 0, null, 0, outShades, 0, null, 0, 0, paint)
    }

    /** Where a point on the front of the heart ends up, and whether it faces us: x, y, facing. */
    fun onFront(x: Float, y: Float, angle: Float): Triple<Float, Float, Float> {
        val z = DEPTH * .93f
        return Triple(x * cos(angle) + z * sin(angle), y, cos(angle))
    }

    private fun light(nx: Float, ny: Float, nz: Float): Int {
        val diffuse = nx * LX + ny * LY + nz * LZ
        var r = 150f; var g = 22f; var b = 34f
        fun mix(toR: Float, toG: Float, toB: Float, t: Float) {
            val k = t.coerceIn(0f, 1f)
            r += (toR - r) * k; g += (toG - g) * k; b += (toB - b) * k
        }
        mix(236f, 66f, 62f, (diffuse + .25f) / .9f)
        mix(255f, 140f, 118f, (diffuse - .62f) / .38f)
        // light bouncing back off the dial along the underside
        mix(255f, 122f, 100f, max(0f, ny) * (1f - nz.coerceIn(0f, 1f)) * .75f)
        val shine = max(0f, nx * HX + ny * HY + nz * HZ)
        val tight = shine.pow(40)
        mix(255f, 250f, 244f, tight * .85f + shine.pow(9) * .16f)
        return Color.rgb(r.toInt(), g.toInt(), b.toInt())
    }

    private companion object {
        const val STEPS = 56
        const val RINGS = 14
        const val DEPTH = .46f
        const val CENTRE = .02f
        const val HALF_PI = 1.5707964f
        // the light, and halfway between it and the eye, for the shine
        const val LX = -.502f; const val LY = -.652f; const val LZ = .568f
        const val HX = -.284f; const val HY = -.368f; const val HZ = .886f
    }
}
