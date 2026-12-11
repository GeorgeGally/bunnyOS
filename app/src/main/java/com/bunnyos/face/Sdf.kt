package com.bunnyos.face

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Signed distance primitives in layout units (60 across the screen), y pointing down.
 * Negative inside, positive outside.
 */
object Sdf {
    fun circle(px: Float, py: Float, cx: Float, cy: Float, r: Float): Float {
        val dx = px - cx
        val dy = py - cy
        return sqrt(dx * dx + dy * dy) - r
    }

    fun roundBox(px: Float, py: Float, hw: Float, hh: Float, r: Float): Float {
        val rr = min(r, min(hw, hh))
        val qx = abs(px) - hw + rr
        val qy = abs(py) - hh + rr
        val ox = max(qx, 0f)
        val oy = max(qy, 0f)
        return sqrt(ox * ox + oy * oy) + min(max(qx, qy), 0f) - rr
    }

    fun ellipse(px: Float, py: Float, rx: Float, ry: Float): Float {
        // Cheap, well-behaved approximation (exact on the axes).
        val k0 = sqrt((px / rx) * (px / rx) + (py / ry) * (py / ry))
        val k1 = sqrt((px / (rx * rx)) * (px / (rx * rx)) + (py / (ry * ry)) * (py / (ry * ry)))
        if (k1 < 1e-5f) return -min(rx, ry)
        return k0 * (k0 - 1f) / k1
    }

    fun segment(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
        val pax = px - ax
        val pay = py - ay
        val bax = bx - ax
        val bay = by - ay
        val len2 = bax * bax + bay * bay
        val h = if (len2 < 1e-6f) 0f else ((pax * bax + pay * bay) / len2).coerceIn(0f, 1f)
        val dx = pax - bax * h
        val dy = pay - bay * h
        return sqrt(dx * dx + dy * dy)
    }

    /** Distance to a polyline stored as x0,y0,x1,y1,... between [from, to) point indices. */
    fun polyline(px: Float, py: Float, pts: FloatArray, count: Int): Float {
        var d = Float.MAX_VALUE
        var i = 0
        while (i < count - 1) {
            val s = segment(px, py, pts[i * 2], pts[i * 2 + 1], pts[i * 2 + 2], pts[i * 2 + 3])
            if (s < d) d = s
            i++
        }
        if (count == 1) d = sqrt((px - pts[0]) * (px - pts[0]) + (py - pts[1]) * (py - pts[1]))
        return d
    }

    /** Stroke of a circular arc from angle a0 to a1 (radians, a0 < a1, y-down screen angles). */
    fun arc(px: Float, py: Float, cx: Float, cy: Float, r: Float, a0: Float, a1: Float): Float {
        val dx = px - cx
        val dy = py - cy
        var a = atan2(dy, dx)
        val mid = (a0 + a1) * 0.5f
        // wrap a near mid
        while (a < mid - PI.toFloat()) a += (2 * PI).toFloat()
        while (a > mid + PI.toFloat()) a -= (2 * PI).toFloat()
        return if (a in a0..a1) {
            abs(sqrt(dx * dx + dy * dy) - r)
        } else {
            val e0x = cx + cos(a0) * r
            val e0y = cy + sin(a0) * r
            val e1x = cx + cos(a1) * r
            val e1y = cy + sin(a1) * r
            min(
                sqrt((px - e0x) * (px - e0x) + (py - e0y) * (py - e0y)),
                sqrt((px - e1x) * (px - e1x) + (py - e1y) * (py - e1y))
            )
        }
    }

    /**
     * Heart with its lobes up, centred on (0,0) and spanning about [-1,1] in x and y.
     * Based on Inigo Quilez's exact heart distance.
     */
    fun heart(px: Float, py: Float): Float {
        // map: y-down centred -> iq space (y-up, tip at origin, top near 1.0)
        val x = abs(px) * 0.62f
        val y = (-py) * 0.62f + 0.55f
        val s = 1f / 0.62f
        return if (y + x > 1f) {
            (sqrt((x - 0.25f) * (x - 0.25f) + (y - 0.75f) * (y - 0.75f)) - 0.35355339f) * s
        } else {
            val d1 = (x) * (x) + (y - 1f) * (y - 1f)
            val m = 0.5f * max(x + y, 0f)
            val d2 = (x - m) * (x - m) + (y - m) * (y - m)
            sqrt(min(d1, d2)) * (if (x - y > 0f) 1f else -1f) * s
        }
    }

    /** Archimedean spiral stroke distance, r = pitch * theta / 2PI, out to maxR. */
    fun spiral(px: Float, py: Float, pitch: Float, maxR: Float, phase: Float): Float {
        val r = sqrt(px * px + py * py)
        if (r > maxR + pitch) return r - maxR
        var t = atan2(py, px) + phase
        val twoPi = (2 * PI).toFloat()
        t = ((t % twoPi) + twoPi) % twoPi
        val base = t / twoPi * pitch
        val k = floor((r - base) / pitch)
        var best = Float.MAX_VALUE
        for (j in -1..1) {
            val rr = base + (k + j) * pitch
            if (rr < 0f || rr > maxR) continue
            val d = abs(r - rr)
            if (d < best) best = d
        }
        if (best == Float.MAX_VALUE) best = abs(r - maxR)
        return best
    }

    fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t

    /** Smooth intersection: like max(a, b) but with a rounded crease of size k. */
    fun smax(a: Float, b: Float, k: Float): Float {
        val h = max(k - abs(a - b), 0f) / k
        return max(a, b) + h * h * k * 0.25f
    }
}
