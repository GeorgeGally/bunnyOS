package com.bunnyos.weather

import android.graphics.Bitmap
import kotlin.math.*

/** Smooth rings form each solid. All pieces share a depth buffer as the toy turns. */
internal class WeatherSculpture(private val sky: Sky, private val pixels: Int) {
    private data class Vertex(
        val x: Float,
        val y: Float,
        val z: Float,
        val nx: Float,
        val ny: Float,
        val nz: Float,
        val color: Int,
    )

    private val vertices = ArrayList<Vertex>()
    private val triangles = ArrayList<Int>()
    private val bitmap = Bitmap.createBitmap(pixels, pixels, Bitmap.Config.ARGB_8888)
    private val colors = IntArray(pixels * pixels)
    private val depth = FloatArray(colors.size)
    private val gold = 0xffc34b
    private val ivory = 0xfff6ec
    private val ink = 0x45342e
    private val pink = 0xffa6a1

    /** Ellipsoidal cross sections along a curved centre line, with taper at both ends. */
    private data class Section(
        val x: Double,
        val y: Double,
        val z: Double,
        val rx: Double,
        val rz: Double,
        val angle: Double,
    )

    private fun solid(color: Int, rows: Int = 18, shape: (Double) -> Section) {
        val start = vertices.size
        val sides = 24
        fun point(s: Section, a: Double): DoubleArray {
            val side = s.rx * cos(a)
            return doubleArrayOf(
                s.x + side * cos(s.angle),
                s.y + side * sin(s.angle),
                s.z + s.rz * sin(a),
            )
        }
        for (i in 0..rows) {
            val t = (i.toDouble() / rows).coerceIn(0.0001, 0.9999)
            val section = shape(t)
            val next = shape(t + 0.00005)
            for (j in 0 until sides) {
                val a = j * 2 * PI / sides
                val p = point(section, a)
                val u = point(next, a)
                val v = point(section, a + 0.0001)
                for (k in 0..2) {
                    u[k] -= p[k]
                    v[k] -= p[k]
                }
                val nx = v[1] * u[2] - v[2] * u[1]
                val ny = v[2] * u[0] - v[0] * u[2]
                val nz = v[0] * u[1] - v[1] * u[0]
                val outward =
                    nx * (p[0] - section.x) + ny * (p[1] - section.y) + nz * (p[2] - section.z)
                val length = sqrt(nx * nx + ny * ny + nz * nz) * if (outward >= 0) 1 else -1
                vertices.add(
                    Vertex(
                        p[0].toFloat(),
                        p[1].toFloat(),
                        p[2].toFloat(),
                        (nx / length).toFloat(),
                        (ny / length).toFloat(),
                        (nz / length).toFloat(),
                        color,
                    )
                )
                if (i < rows) {
                    val b = start + i * sides + j
                    val c = start + i * sides + (j + 1) % sides
                    triangles.addAll(listOf(b, c, b + sides, c, c + sides, b + sides))
                }
            }
        }
    }

    private fun oval(
        x: Double,
        y: Double,
        z: Double,
        w: Double,
        h: Double,
        d: Double,
        color: Int,
        angle: Double = 0.0,
    ) {
        solid(color) { t ->
            val l = -cos(PI * t) * h
            Section(
                x - l * sin(angle),
                y + l * cos(angle),
                z,
                w * sin(PI * t),
                d * sin(PI * t),
                angle,
            )
        }
    }

    private fun face(x: Double, y: Double, z: Double, scale: Double, closed: Boolean = false) {
        for (sign in listOf(-1, 1)) {
            oval(
                x + sign * .19 * scale,
                y,
                z,
                .041 * scale,
                (if (closed) .023 else .064) * scale,
                .037 * scale,
                ink,
            )
            oval(
                x + sign * .28 * scale,
                y + .081 * scale,
                z - .034 * scale,
                .080 * scale,
                .039 * scale,
                .028 * scale,
                pink,
            )
        }
        solid(ink) { t ->
            val a = .17 * PI + t * .66 * PI
            val cap = min(1.0, sin(PI * t) * 5)
            Section(
                x - .10 * cos(a) * scale,
                y + .005 * scale + .082 * sin(a) * scale,
                z + .02 * scale,
                .020 * scale * cap,
                .021 * scale * cap,
                PI - a,
            )
        }
    }

    private fun sun(x: Double, y: Double, z: Double, s: Double) {
        for (i in 0..7) {
            val a = i * PI / 4 + .09
            oval(
                x - .65 * s * sin(a),
                y + .65 * s * cos(a),
                z,
                .096 * s,
                .165 * s,
                .095 * s,
                gold,
                a,
            )
        }
        oval(x, y, z, .54 * s, .54 * s, .48 * s, gold)
        face(x, y + .035 * s, z + .455 * s, s)
    }

    private fun moon(x: Double, y: Double, z: Double, s: Double) {
        solid(gold, rows = 44) { t ->
            val a = -.46 * PI - 1.38 * PI * (.5 - .5 * cos(PI * t))
            val taper = sin(PI * t).pow(.97)
            Section(
                x + .51 * s * cos(a),
                y + .51 * s * sin(a),
                z,
                .27 * s * taper,
                .29 * s * taper,
                a,
            )
        }
        face(x - .48 * s, y + .02 * s, z + .282 * s, .58 * s, sky == Sky.ASLEEP)
        solid(gold) { t ->
            val vertical = -cos(PI * t)
            val radius = (1.0 - abs(vertical)).pow(2) * .10 + sin(PI * t) * .028
            Section(x + .34 * s, y - .29 * s + .15 * s * vertical, z, radius * s, .54 * radius * s, .0)
        }
    }

    private fun cloud(x: Double, y: Double, z: Double, s: Double, tint: Int = ivory) {
        // A continuous scalloped top and a soft, level base share one surface.
        solid(tint, rows = 48) { t ->
            val u = -cos(PI * t)
            val rim = sin(PI * t).pow(.8)
            fun dome(center: Double, width: Double, height: Double): Double {
                val dx = (u - center) / width
                return height * sqrt(max(0.0, 1.0 - dx * dx))
            }
            fun blend(a: Double, b: Double): Double {
                val overlap = max(.0, .085 - abs(a - b))
                return max(a, b) + overlap * overlap / .34
            }
            val top = blend(dome(-.64, .36, .30), blend(dome(-.09, .53, .55), dome(.49, .51, .36)))
            val bottom = .30 * rim.pow(.60)
            Section(
                x + .80 * u * s,
                y + (bottom - top) * .5 * s,
                z,
                (top + bottom) * .5 * s,
                .34 * rim * s,
                -PI / 2,
            )
        }
        face(x, y + .024 * s, z + .328 * s, .94 * s, sky == Sky.ASLEEP)
    }

    init {
        when (sky) {
            Sky.SUN -> sun(0.0, 0.0, 0.0, 1.0)
            Sky.MOON,
            Sky.ASLEEP -> moon(.12, -.08, 0.0, 1.0)
            Sky.PEEK_SUN,
            Sky.PEEK_MOON -> {
                if (sky == Sky.PEEK_SUN) sun(.29, -.20, -.20, .72) else moon(.28, -.17, -.20, .76)
                cloud(-.13, .23, .20, .84)
            }
            else -> {
                val plain = sky == Sky.CLOUD
                cloud(
                    0.0,
                    if (plain) .09 else -.12,
                    0.0,
                    1.0,
                    if (sky == Sky.STORM) 0xd1ccdf else ivory,
                )
                when (sky) {
                    Sky.DRIZZLE,
                    Sky.RAIN ->
                        for (i in 0..1) {
                            val s = if (sky == Sky.DRIZZLE) .64 else 1.0
                            solid(0x70c9ff) { t ->
                                val width = sin(PI * t).pow(.72) * (.055 + .11 * t) * s
                                Section(
                                    -.33 + .55 * i,
                                    .26 + .46 * t * s + .06 * i,
                                    .07 - .06 * i,
                                    width,
                                    width,
                                    0.0,
                                )
                            }
                        }
                    Sky.SNOW ->
                        for (i in 0..2) oval(
                            (i - 1) * .33,
                            .42 + .15 * (i % 2),
                            .05,
                            .086,
                            .086,
                            .086,
                            0xbadff7,
                        )
                    Sky.FOG ->
                        for (i in 0..1) oval(
                            .08 - .14 * i,
                            .35 + .17 * i,
                            .08,
                            .43 - .10 * i,
                            .048,
                            .062,
                            0xbac9ce,
                        )
                    Sky.STORM -> {
                        oval(.034, .33, .04, .085, .23, .07, gold, .52)
                        oval(.0, .49, .04, .16, .064, .07, gold)
                        oval(.002, .63, .04, .069, .20, .07, gold, .62)
                    }
                    else -> Unit
                }
            }
        }
    }

    private val indices = triangles.toIntArray().also { triangles.clear() }
    private var renderedTurn = Float.NaN
    private val sx = FloatArray(vertices.size)
    private val sy = FloatArray(vertices.size)
    private val sz = FloatArray(vertices.size)
    private val light = FloatArray(vertices.size)

    fun render(turn: Float): Bitmap {
        if (renderedTurn == turn) return bitmap
        renderedTurn = turn
        val c = cos(turn)
        val s = sin(turn)
        colors.fill(0)
        depth.fill(Float.NEGATIVE_INFINITY)
        for ((i, v) in vertices.withIndex()) {
            sx[i] = pixels * (.5f + .54f * (v.x * c + v.z * s))
            sy[i] = pixels * (.5f + .54f * v.y)
            sz[i] = -v.x * s + v.z * c
            val diffuse =
                -.42f * (v.nx * c + v.nz * s) - .69f * v.ny + .59f * (-v.nx * s + v.nz * c)
            light[i] = diffuse.coerceIn(-1f, 1f)
        }
        for (i in indices.indices step 3) {
            val a = indices[i]
            val b = indices[i + 1]
            val d = indices[i + 2]
            val bx = sx[b] - sx[a]
            val by = sy[b] - sy[a]
            val dx = sx[d] - sx[a]
            val dy = sy[d] - sy[a]
            val area = bx * dy - by * dx
            if (abs(area) < .00001f) continue
            val rgb = vertices[a].color
            val left = minOf(sx[a], sx[b], sx[d]).toInt().coerceAtLeast(0)
            val right = maxOf(sx[a], sx[b], sx[d]).toInt().coerceAtMost(pixels - 1)
            for (y in
                minOf(sy[a], sy[b], sy[d]).toInt().coerceAtLeast(0)..maxOf(sy[a], sy[b], sy[d])
                        .toInt()
                        .coerceAtMost(pixels - 1)) {
                val py = y + .5f - sy[a]
                for (x in left..right) {
                    val px = x + .5f - sx[a]
                    val u = (px * dy - py * dx) / area
                    val v = (bx * py - by * px) / area
                    if (u < 0 || v < 0 || u + v > 1) continue
                    val z = sz[a] + u * (sz[b] - sz[a]) + v * (sz[d] - sz[a])
                    val pos = y * pixels + x
                    if (z <= depth[pos]) continue
                    depth[pos] = z
                    val l = light[a] + u * (light[b] - light[a]) + v * (light[d] - light[a])
                    val shade = .86f + .14f * l
                    val shine = 28f * max(0f, l) * max(0f, l)
                    fun channel(value: Int) = (value * shade + shine).toInt().coerceIn(0, 255)
                    colors[pos] =
                        android.graphics.Color.rgb(
                            channel(rgb shr 16),
                            channel(rgb shr 8 and 255),
                            channel(rgb and 255),
                        )
                }
            }
        }
        bitmap.setPixels(colors, 0, pixels, 0, 0, pixels, pixels)
        return bitmap
    }
}
