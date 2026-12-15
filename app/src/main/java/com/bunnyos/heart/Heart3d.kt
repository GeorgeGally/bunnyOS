package com.bunnyos.heart

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A plump heart as a real solid, so it can be turned. Units are half-widths: x right, y down,
 * z towards you. It is lit from the top left and drawn as shaded triangles.
 */
internal class Heart3d {
    private val sides = OUTLINE.size
    // the two halves share the rim, and each has one point in its middle
    private val count = (2 * RINGS - 1) * sides + 2
    private val points = FloatArray(count * 3)
    private val normals = FloatArray(count * 3)
    private val triangles: IntArray
    /** Every edge as four numbers: its two ends, then the two triangles that meet there. */
    private val edges: IntArray

    private fun vertex(face: Int, ring: Int, side: Int) = when (ring) {
        0 -> count - 2 + face
        RINGS -> (RINGS - 1) * sides + side % sides
        else -> (if (face == 0) ring - 1 else RINGS + ring - 1) * sides + side % sides
    }

    init {
        for (face in 0..1) for (ring in 0..RINGS) {
            val t = ring / RINGS.toFloat() * HALF_PI
            val r = sin(t)
            OUTLINE.forEachIndexed { side, (x, y) ->
                // round in the middle and only a heart towards the rim, so no crease runs down it
                val a = atan2(y, x)
                val heart = r * r
                val i = vertex(face, ring, side) * 3
                points[i] = r * (cos(a) * CORE + (x - cos(a) * CORE) * heart)
                points[i + 1] = r * (sin(a) * CORE + (y - sin(a) * CORE) * heart)
                points[i + 2] = DEPTH * cos(t) * if (face == 0) 1f else -1f
            }
        }
        val list = ArrayList<Int>()
        fun add(a: Int, b: Int, c: Int) {
            if (a != b && b != c && a != c) { list.add(a); list.add(b); list.add(c) }
        }
        for (face in 0..1) for (ring in 0 until RINGS) for (side in 0 until sides) {
            val a = vertex(face, ring, side)
            val b = vertex(face, ring, side + 1)
            val c = vertex(face, ring + 1, side)
            val d = vertex(face, ring + 1, side + 1)
            // wound the same way seen from outside, so the far side can be told apart
            if (face == 0) { add(a, c, b); add(b, c, d) } else { add(a, b, c); add(b, d, c) }
        }
        triangles = list.toIntArray()
        val met = HashMap<Long, Int>()
        val pairs = ArrayList<Int>()
        for (t in 0 until triangles.size / 3) for (j in 0..2) {
            val a = triangles[t * 3 + j]; val b = triangles[t * 3 + (j + 1) % 3]
            val other = met.put(minOf(a, b).toLong() * count + maxOf(a, b), t)
            if (other != null) { pairs.add(a); pairs.add(b); pairs.add(other); pairs.add(t) }
        }
        edges = pairs.toIntArray()
        for (t in triangles.indices step 3) {
            val (a, b, c) = Triple(triangles[t] * 3, triangles[t + 1] * 3, triangles[t + 2] * 3)
            val ux = points[b] - points[a]; val uy = points[b + 1] - points[a + 1]; val uz = points[b + 2] - points[a + 2]
            val vx = points[c] - points[a]; val vy = points[c + 1] - points[a + 1]; val vz = points[c + 2] - points[a + 2]
            val nx = uy * vz - uz * vy; val ny = uz * vx - ux * vz; val nz = ux * vy - uy * vx
            for (v in intArrayOf(a, b, c)) { normals[v] += nx; normals[v + 1] += ny; normals[v + 2] += nz }
        }
        for (i in normals.indices step 3) {
            val n = sqrt(normals[i] * normals[i] + normals[i + 1] * normals[i + 1] + normals[i + 2] * normals[i + 2])
            if (n > 0f) for (k in 0..2) normals[i + k] /= n
        }
    }

    private val screen = FloatArray(count * 2)
    private val depth = FloatArray(count)
    private val shade = IntArray(count)
    private val facing = BooleanArray(triangles.size / 3)
    private val order = LongArray(triangles.size / 3)
    private val outVerts = FloatArray(triangles.size * 2)
    private val outShades = IntArray(triangles.size * 2)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 2f; strokeCap = Paint.Cap.ROUND }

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
            facing[t] = turn > 0f
            if (!facing[t]) continue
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
        // triangles are not smoothed, so the outline gets a fine smooth line of its own colour
        for (e in edges.indices step 4) {
            if (facing[edges[e + 2]] == facing[edges[e + 3]]) continue
            val a = edges[e]; val b = edges[e + 1]
            rim.color = shade[a]
            canvas.drawLine(screen[a * 2], screen[a * 2 + 1], screen[b * 2], screen[b * 2 + 1], rim)
        }
    }

    /** Where a point on the front of the heart ends up, and how squarely it faces us: x, y, facing. */
    fun onFront(x: Float, y: Float, angle: Float): Triple<Float, Float, Float> {
        val z = DEPTH * sqrt(max(0f, 1f - (x * x + y * y) / .8f))
        return Triple(x * cos(angle) + z * sin(angle), y, cos(angle))
    }

    private fun light(nx: Float, ny: Float, nz: Float): Int {
        val diffuse = nx * LX + ny * LY + nz * LZ
        var r = 190f; var g = 40f; var b = 70f
        fun mix(toR: Float, toG: Float, toB: Float, t: Float) {
            val k = t.coerceIn(0f, 1f)
            r += (toR - r) * k; g += (toG - g) * k; b += (toB - b) * k
        }
        // soft and matte, like the clay of the rest of bunnyOS
        mix(244f, 82f, 98f, (diffuse + .45f) / 1.05f)
        mix(255f, 136f, 138f, (diffuse - .5f) / .5f)
        // light bouncing back off the dial along the underside
        mix(255f, 140f, 140f, max(0f, ny) * (1f - nz.coerceIn(0f, 1f)) * .7f)
        val shine = max(0f, nx * HX + ny * HY + nz * HZ)
        mix(255f, 226f, 222f, shine.pow(24) * .6f + shine.pow(6) * .14f)
        return Color.rgb(r.toInt(), g.toInt(), b.toInt())
    }

    companion object {
        private const val STEPS = 22
        private const val RINGS = 14
        private const val DEPTH = .58f
        /** How big the round middle is. */
        private const val CORE = .76f
        private const val HALF_PI = 1.5707964f
        // the light, and halfway between it and the eye, for the shine
        private const val LX = -.502f; private const val LY = -.652f; private const val LZ = .568f
        private const val HX = -.284f; private const val HY = -.368f; private const val HZ = .886f

        /** The outline, once round: a soft cleft, two full lobes and a rounded bottom. */
        val OUTLINE: List<Pair<Float, Float>> = buildList {
            fun curve(vararg p: Float) {
                for (i in 0 until STEPS) {
                    val t = i / STEPS.toFloat()
                    val u = 1 - t
                    fun at(k: Int) = u * u * u * p[k] + 3 * u * u * t * p[k + 2] + 3 * u * t * t * p[k + 4] + t * t * t * p[k + 6]
                    add(at(0) to at(1))
                }
            }
            // from the cleft down the left and up the right
            curve(0f, -.58f, -.12f, -.58f, -.22f, -.84f, -.52f, -.84f)
            curve(-.52f, -.84f, -.82f, -.84f, -1.04f, -.57f, -1.04f, -.22f)
            curve(-1.04f, -.22f, -1.04f, .32f, -.36f, .86f, 0f, .86f)
            curve(0f, .86f, .36f, .86f, 1.04f, .32f, 1.04f, -.22f)
            curve(1.04f, -.22f, 1.04f, -.57f, .82f, -.84f, .52f, -.84f)
            curve(.52f, -.84f, .22f, -.84f, .12f, -.58f, 0f, -.58f)
        }.asReversed() // the triangles are wound for this direction
    }
}
