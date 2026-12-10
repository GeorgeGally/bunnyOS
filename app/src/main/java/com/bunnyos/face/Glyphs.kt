package com.bunnyos.face

import kotlin.math.max
import kotlin.math.min

/**
 * Rounded-stroke numerals drawn from the same primitives as the face. Each glyph lives in a
 * 6 × 10 box (y down) and is a handful of segments, arcs, rings and one rounded rectangle.
 */
object Glyphs {
    private const val SEG = 0
    private const val ARC = 1
    private const val RING = 2
    private const val RBOX = 3

    private class G(val advance: Float, val shift: Float, val prims: Array<FloatArray>)

    private fun seg(ax: Float, ay: Float, bx: Float, by: Float) = floatArrayOf(SEG.toFloat(), ax, ay, bx, by)
    private fun arc(cx: Float, cy: Float, r: Float, a0: Float, a1: Float) = floatArrayOf(ARC.toFloat(), cx, cy, r, a0, a1)
    private fun ring(cx: Float, cy: Float, r: Float) = floatArrayOf(RING.toFloat(), cx, cy, r)
    private fun rbox(cx: Float, cy: Float, hw: Float, hh: Float, r: Float) = floatArrayOf(RBOX.toFloat(), cx, cy, hw, hh, r)

    private val digits = arrayOf(
        G(6f, 0f, arrayOf(rbox(3f, 5f, 3f, 5f, 3f))),
        G(4.0f, -1.1f, arrayOf(seg(1.2f, 2.3f, 3.7f, 0f), seg(3.7f, 0f, 3.7f, 10f))),
        G(6f, 0f, arrayOf(arc(3f, 3f, 3f, -3.1f, 0.62f), seg(5.45f, 4.75f, 0f, 10f), seg(0f, 10f, 6f, 10f))),
        G(6f, 0f, arrayOf(arc(3f, 2.6f, 2.6f, -2.8f, 1.5708f), arc(3f, 7.35f, 2.65f, -1.5708f, 2.8f))),
        G(6f, 0f, arrayOf(seg(4.5f, 10f, 4.5f, 0f), seg(4.5f, 0f, 0f, 6.9f), seg(0f, 6.9f, 6f, 6.9f))),
        G(6f, 0f, arrayOf(seg(5.6f, 0f, 0.9f, 0f), seg(0.9f, 0f, 0.6f, 4.5f), arc(3f, 6.85f, 3.15f, -2.3f, 2.6f))),
        G(6f, 0f, arrayOf(ring(3f, 7f, 3f), seg(5.0f, 0f, 0.45f, 5.6f))),
        G(6f, 0f, arrayOf(seg(0f, 0f, 6f, 0f), seg(6f, 0f, 1.9f, 10f))),
        G(6f, 0f, arrayOf(ring(3f, 2.55f, 2.55f), ring(3f, 7.3f, 2.7f))),
        G(6f, 0f, arrayOf(ring(3f, 3f, 3f), seg(5.55f, 4.4f, 1.0f, 10f))),
    )

    private fun glyphDistance(g: G, x: Float, y: Float): Float {
        var d = Float.MAX_VALUE
        for (p in g.prims) {
            val dd = when (p[0].toInt()) {
                SEG -> Sdf.segment(x, y, p[1], p[2], p[3], p[4])
                ARC -> Sdf.arc(x, y, p[1], p[2], p[3], p[4], p[5])
                RING -> kotlin.math.abs(Sdf.circle(x, y, p[1], p[2], p[3]))
                else -> kotlin.math.abs(Sdf.roundBox(x - p[1], y - p[2], p[3], p[4], p[5]))
            }
            if (dd < d) d = dd
        }
        return d
    }

    const val GAP = 2.3f
    const val COLON_W = 1.2f

    /** Total width in glyph units of a string of digits and ':' */
    fun width(text: String): Float {
        var w = 0f
        text.forEachIndexed { i, ch ->
            w += if (ch == ':') COLON_W else digits[ch - '0'].advance
            if (i < text.length - 1) w += GAP
        }
        return w
    }

    /**
     * Stamp `text` centred at (cx, cy) in screen layout units with glyph height `h` and
     * stroke half-width `t` (layout units). `colonAlpha` lets the colon breathe.
     */
    fun stamp(raster: Raster, channel: FloatArray, text: String, cx: Float, cy: Float, h: Float, t: Float, alpha: Float, colonAlpha: Float) {
        val k = h / 10f
        var x = cx - width(text) * k / 2f
        val top = cy - h / 2f
        text.forEachIndexed { i, ch ->
            if (ch == ':') {
                val dx = x + COLON_W * k / 2f
                val r = max(t * 1.05f, 0.55f)
                raster.stamp(dx - r, top + 3.1f * k - r, dx + r, top + 3.1f * k + r, alpha * colonAlpha, channel) { px, py ->
                    Sdf.circle(px, py, dx, top + 3.1f * k, r)
                }
                raster.stamp(dx - r, top + 7.3f * k - r, dx + r, top + 7.3f * k + r, alpha * colonAlpha, channel) { px, py ->
                    Sdf.circle(px, py, dx, top + 7.3f * k, r)
                }
                x += COLON_W * k
            } else {
                val g = digits[ch - '0']
                val gx = x + g.shift * k
                raster.stamp(gx - t, top - t, gx + 6f * k + t, top + h + t, alpha, channel) { px, py ->
                    glyphDistance(g, (px - gx) / k, (py - top) / k) * k - t
                }
                x += g.advance * k
            }
            if (i < text.length - 1) x += GAP * k
        }
    }

    @Suppress("unused")
    private fun clamp(v: Float, lo: Float, hi: Float) = min(hi, max(lo, v))
}
