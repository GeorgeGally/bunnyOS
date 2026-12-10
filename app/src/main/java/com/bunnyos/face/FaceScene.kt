package com.bunnyos.face

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tan

/** Base geometry of the face, in layout units (60 across the screen, origin at centre, y down). */
data class FaceLayout(
    val sep: Float, val eyeY: Float, val w: Float, val h: Float, val round: Float,
    val mouthGap: Float, val gazeX: Float, val gazeY: Float, val stroke: Float
) {
    companion object {
        /** Two round, inflated eyes (ovals and pills, never corners) sitting low and close on the dial. */
        val SOFT = FaceLayout(sep = 7.7f, eyeY = 4.6f, w = 6.2f, h = 7.0f, round = 1.0f, mouthGap = 2.6f, gazeX = 4.0f, gazeY = 2.8f, stroke = 0.8f)
    }
}

/**
 * Turns the brain's state into vector primitives and stamps them into a raster.
 * All shapes share one face transform (squash, tilt, bounce, clock zoom).
 */
class FaceScene {
    // face -> screen transform
    private var k = 1f
    private var sx = 1f
    private var sy = 1f
    private var cosT = 1f
    private var sinT = 0f
    private var ax = 0f
    private var ay = 0f
    private var ox = 0f
    private var oy = 0f
    private var dScale = 1f

    var layout = FaceLayout.SOFT; private set

    // screen -> face (inverse), written into fxOut/fyOut
    private var fxOut = 0f
    private var fyOut = 0f
    private fun toFace(x: Float, y: Float) {
        val qx = (x - ox) / k - ax
        val qy = (y - oy) / k - ay
        val rx = qx * cosT + qy * sinT
        val ry = -qx * sinT + qy * cosT
        fxOut = rx / sx + ax
        fyOut = ry / sy + ay
    }

    private val bx = FloatArray(4)
    private fun toScreenX(fx: Float, fy: Float): Float {
        val px = (fx - ax) * sx
        val py = (fy - ay) * sy
        return (px * cosT - py * sinT + ax) * k + ox
    }

    private fun toScreenY(fx: Float, fy: Float): Float {
        val px = (fx - ax) * sx
        val py = (fy - ay) * sy
        return (px * sinT + py * cosT + ay) * k + oy
    }

    /** Screen bounds of a face-space box, written into bx (x0,y0,x1,y1). */
    private fun bounds(x0: Float, y0: Float, x1: Float, y1: Float) {
        var mnx = Float.MAX_VALUE; var mny = Float.MAX_VALUE; var mxx = -Float.MAX_VALUE; var mxy = -Float.MAX_VALUE
        for (c in 0 until 4) {
            val fx = if (c and 1 == 0) x0 else x1
            val fy = if (c and 2 == 0) y0 else y1
            val sxv = toScreenX(fx, fy)
            val syv = toScreenY(fx, fy)
            mnx = min(mnx, sxv); mxx = max(mxx, sxv); mny = min(mny, syv); mxy = max(mxy, syv)
        }
        bx[0] = mnx; bx[1] = mny; bx[2] = mxx; bx[3] = mxy
    }

    private inline fun stampFace(
        r: Raster, x0: Float, y0: Float, x1: Float, y1: Float, alpha: Float, ch: FloatArray,
        crossinline sdf: (Float, Float) -> Float
    ) {
        bounds(x0, y0, x1, y1)
        r.stamp(bx[0], bx[1], bx[2], bx[3], alpha, ch) { x, y ->
            toFace(x, y)
            sdf(fxOut, fyOut) * dScale
        }
    }

    /**
     * @param scale overall size of the face (1 = full screen face page, ~0.45 on the clock dial)
     * @param eyesAt where the eyes' centre line sits, in screen layout units; NaN = natural place
     */
    fun compose(r: Raster, b: FaceBrain, scale: Float = 1f, eyesAt: Float = Float.NaN) {
        r.clear()
        val v = b.params
        val t = b.time
        val L = FaceLayout.SOFT
        layout = L

        // ---- transform
        k = scale
        sx = b.scaleX; sy = b.scaleY
        val tilt = v[P.TILT]
        cosT = cos(tilt); sinT = sin(tilt)
        ax = 0f
        ay = L.eyeY + L.h * (1f + v[P.EYES_Y])
        ox = (b.offsetX + v[P.SHIFT_X] * L.w) * k
        oy = b.offsetY * k + (if (eyesAt.isNaN()) 0f else eyesAt - L.eyeY * k)
        dScale = k * min(sx, sy)

        val gx = b.gazeX
        val gy = b.gazeY
        val blink = b.blink
        val eyeY = L.eyeY + v[P.EYES_Y] * L.h + gy * L.gazeY

        // ---- eyes
        for (side in intArrayOf(-1, 1)) {
            val left = side < 0
            val inner = -side.toFloat()
            val ex = side * L.sep + gx * L.gazeX
            val wMul = if (left) v[P.W_L] else v[P.W_R]
            val hMul = if (left) v[P.H_L] else v[P.H_R]
            val w = L.w * wMul * (1f + 0.06f * gx * side) * (1f - 0.04f * abs(gy))
            val h0 = L.h * hMul
            val h = max(0.35f, h0 * (1f - 0.92f * blink))
            val ey = eyeY + (h0 - h) * 0.55f
            val roundF = Sdf.mix(L.round, 1f, v[P.ROUND].coerceIn(0f, 1f))
            val lid = (if (left) v[P.LID_L] else v[P.LID_R]).coerceIn(0f, 0.95f)
            val ang = v[P.LID_ANG]
            val slope = tan(ang) * min(1f, lid * 4f + abs(ang) * 0.3f)
            // a heavy lid never cuts a flat edge: the eye becomes a shorter pill
            // whose top drops while its bottom stays put, tilted along the lid
            val hl = max(0.35f, h * (1f - 0.9f * lid))
            val lidDrop = h - hl
            val tilt = atan(slope * inner) * 0.85f
            val tc = cos(tilt)
            val ts = sin(tilt)
            val rad = roundF * min(w, hl)
            val bot = v[P.LID_BOT].coerceIn(0f, 0.8f)
            val arch = (if (left) v[P.ARCH_L] else v[P.ARCH_R]).coerceIn(0f, 1f)
            val heart = v[P.HEART].coerceIn(0f, 1f)
            val spiral = v[P.SPIRAL].coerceIn(0f, 1f)
            val stroke = L.stroke * 1.25f
            val rc = w * 4.2f
            val ext = max(w, h0) * 1.35f + 1.5f
            val squash = 1f - 0.9f * blink
            // love turns the eyes into hearts, and hearts are the orange accent
            val eyeChannel = if (heart > 0.5f) r.blush else r.light
            stampFace(r, ex - ext, ey - ext, ex + ext, ey + ext, 1f, eyeChannel) { fx, fy ->
                val lx = fx - ex
                val ly = fy - ey
                val py = ly - lidDrop
                var d = Sdf.roundBox(tc * lx + ts * py, -ts * lx + tc * py, w, hl, rad)
                if (bot > 0.002f) {
                    val ccy = h - 2f * h * bot + rc
                    d = Sdf.smax(d, rc - kotlin.math.sqrt(lx * lx + (ly - ccy) * (ly - ccy)), 2.6f)
                }
                if (arch > 0.002f) {
                    val ah = h0.coerceAtMost(w * 1.2f)
                    val da = Sdf.arc(lx, ly / max(squash, 0.4f), 0f, ah * 0.32f, w * 0.88f, (PI + 0.32).toFloat(), (2 * PI - 0.32).toFloat()) - stroke
                    d = Sdf.mix(d, da, arch)
                }
                if (heart > 0.002f) {
                    val s = max(w, h0) * 0.98f
                    val dh = Sdf.heart(lx / s, (ly / max(squash, 0.3f) + h0 * 0.06f) / s) * s
                    d = Sdf.mix(d, dh, heart)
                }
                if (spiral > 0.002f) {
                    val ds = Sdf.spiral(lx, ly / max(squash, 0.3f), 2.3f, min(w, h0) * 1.02f, t * 7f * side) - stroke * 0.8f
                    d = Sdf.mix(d, ds, spiral)
                }
                d
            }

            // brows
            val ba = v[P.BROW_A]
            if (ba > 0.01f) {
                val gap = (if (left) v[P.BROW_Y_L] else v[P.BROW_Y_R]) * L.h
                val by = eyeY - h0 - gap - 0.6f + gy * 0.6f
                val bxC = side * L.sep + gx * L.gazeX * 0.75f
                val hl = L.w * 0.72f
                val bang = v[P.BROW_ANG]
                val ix = bxC + inner * hl * cos(bang)
                val iy = by + hl * sin(bang)
                val oxb = bxC - inner * hl * cos(bang)
                val oyb = by - hl * sin(bang)
                val th = L.stroke * 1.22f
                stampFace(r, min(ix, oxb) - 2f, min(iy, oyb) - 2f, max(ix, oxb) + 2f, max(iy, oyb) + 2f, ba, r.light) { fx, fy ->
                    Sdf.segment(fx, fy, ix, iy, oxb, oyb) - th
                }
            }

            // blush
            val bl = v[P.BLUSH]
            if (bl > 0.01f) {
                val cx = side * (L.sep + L.w * 0.55f) + gx * L.gazeX * 0.6f
                val cy = eyeY + L.h * 1.0f + 1.6f
                val bs = kotlin.math.sqrt(min(1f, bl))
                stampFace(r, cx - 3f, cy - 2f, cx + 3f, cy + 2f, min(1f, bl * 3f), r.blush) { fx, fy ->
                    Sdf.ellipse(fx - cx, fy - cy, 1.45f * bs + 0.01f, 1.05f * bs + 0.01f)
                }
            }
        }

        // ---- mouth
        val listen = v[P.LISTEN].coerceIn(0f, 1f)
        val ma = v[P.MOUTH_A] * (1f - listen)
        val mx = v[P.MOUTH_X] * L.w + gx * L.gazeX * 0.55f
        val my = eyeY + L.h + L.mouthGap + 0.4f
        if (ma > 0.01f) {
            val mw = max(0.6f, v[P.MOUTH_W] * L.w)
            val curve = v[P.MOUTH_CURVE]
            val open = v[P.MOUTH_OPEN].coerceIn(0f, 1f)
            val oo = v[P.MOUTH_O].coerceIn(0f, 1f)
            val th = L.stroke * 0.85f
            val depth = 1.5f * curve
            stampFace(r, mx - mw - 2f, my - 3f, mx + mw + 2f, my + 5f, ma, r.light) { fx, fy ->
                val lx = fx - mx
                val ly = fy - my
                // parabola y = depth*(1 - (x/mw)^2) - depth/2, sampled as a short polyline
                var d = Float.MAX_VALUE
                var px = -mw
                var py = 0f
                val n = 10
                for (i in 0..n) {
                    val xx = -mw + 2f * mw * i / n
                    val u = xx / mw
                    val yy = depth * (1f - u * u) - depth * 0.5f
                    if (i > 0) {
                        val s = Sdf.segment(lx, ly, px, py, xx, yy)
                        if (s < d) d = s
                    }
                    px = xx; py = yy
                }
                d -= th
                if (open > 0.01f) {
                    val topY = -depth * 0.5f - 0.2f
                    val depthO = 3.4f * open
                    val dd = max(Sdf.ellipse(lx, ly - topY, mw * 1.02f, depthO), topY - ly)
                    d = min(d, dd)
                }
                if (oo > 0.01f) {
                    val ring = abs(Sdf.ellipse(lx, ly - 0.6f, 1.35f, 1.65f)) - th
                    d = Sdf.mix(d, ring, oo)
                }
                d
            }
        }

        // ---- listening: sound ripples travelling in towards both eyes
        if (listen > 0.01f) {
            for (side in intArrayOf(-1, 1)) {
                val cxr = side * (L.sep + L.w) + gx * L.gazeX
                for (i in 0 until 3) {
                    val u = ((t * 0.9f + i / 3f) % 1f)
                    val rad = 5.6f - u * 3.2f
                    val al = listen * (0.55f + 0.45f * sin(u * PI.toFloat()))
                    val a0 = if (side > 0) -0.62f else (PI - 0.62).toFloat()
                    val a1 = a0 + 1.24f
                    stampFace(r, cxr - 9f, eyeY - 7f, cxr + 9f, eyeY + 7f, al, r.light) { fx, fy ->
                        Sdf.arc(fx, fy, cxr - side * 2.6f, eyeY, rad + 2.6f, a0, a1) - 0.55f
                    }
                }
            }
        }

        val headTop = eyeY - L.h - 3f
        props(r, v, t, L, headTop, eyeY, gx)

        // ---- firefly (screen space, full face only)
        if (b.fireflyAlpha > 0.01f && scale > 0.9f) {
            val fx = b.fireflyX
            val fy = b.fireflyY
            r.stamp(fx - 2f, fy - 2f, fx + 2f, fy + 2f, b.fireflyAlpha, r.light) { x, y -> Sdf.circle(x, y, fx, fy, 0.75f) }
        }

    }

    private fun props(r: Raster, v: FloatArray, t: Float, L: FaceLayout, headTop: Float, eyeY: Float, gx: Float) {
        // coffee: a cup beside the face, steam curling up, a little question mark
        val coffee = v[P.COFFEE]
        if (coffee > 0.01f) {
            val cs = 1.45f
            val cx = L.sep + L.w + 6.4f
            val cy = eyeY + L.h * 0.55f + (1f - coffee) * 5f
            val a = coffee
            stampFace(r, cx - 5f * cs, cy - 4f * cs, cx + 6f * cs, cy + 5f * cs, a, r.light) { fx, fy ->
                val lx = (fx - cx) / cs
                val ly = (fy - cy) / cs
                // body: slightly tapered rounded box, a ring handle, a saucer
                val taper = 1f + ly * 0.05f
                val body = Sdf.roundBox(lx / taper, ly, 3.0f, 2.6f, 1.4f)
                val handle = abs(Sdf.ellipse(lx - 3.3f, ly - 0.1f, 1.45f, 1.2f)) - 0.5f
                val saucer = Sdf.roundBox(lx, ly - 3.45f, 4.3f, 0.42f, 0.42f)
                min(min(body, max(handle, -body - 0.15f)), saucer) * cs
            }
            // steam: two curling strands that rise and thin out
            val top = cy - 2.9f * cs
            for (s in 0 until 2) {
                val baseX = cx - 1.1f * cs + s * 2.2f * cs
                for (seg in 0 until 3) {
                    val y0 = top - 0.8f - seg * 2.6f
                    val y1 = y0 - 2.6f
                    val th = 0.5f - seg * 0.1f
                    val ph = t * 3.2f + s * 2.1f
                    stampFace(r, baseX - 2f, y1 - 1f, baseX + 2f, y0 + 1f, a, r.light) { fx, fy ->
                        var d = Float.MAX_VALUE
                        var px = 0f; var py = 0f
                        for (i in 0..6) {
                            val yy = y0 + (y1 - y0) * i / 6f
                            val xx = baseX + sin(yy * 0.85f + ph) * 0.75f
                            if (i > 0) { val dd = Sdf.segment(fx, fy, px, py, xx, yy); if (dd < d) d = dd }
                            px = xx; py = yy
                        }
                        d - th
                    }
                }
            }
            val q = if (sin(t * 1.3f) > -0.2f) coffee else 0f
            question(r, cx + 4.6f * cs, top - 6.5f, 0.9f, q)
        }

        val qn = v[P.QUESTION]
        if (qn > 0.01f) question(r, L.sep + L.w + 2.6f, headTop - 3.2f + sin(t * 2.4f) * 0.4f, 1f, qn)

        val ex = v[P.EXCLAIM]
        if (ex > 0.01f) {
            val x = L.sep + L.w + 2.2f
            val y = headTop - 4f
            stampFace(r, x - 2f, y - 4f, x + 2f, y + 4.5f, ex, r.light) { fx, fy ->
                min(Sdf.segment(fx, fy, x, y - 3f, x, y + 1.2f) - 0.62f, Sdf.circle(fx, fy, x, y + 3.2f, 0.72f))
            }
        }

        // Zzz: three letters drifting up and to the right, looping
        val zz = v[P.ZZZ]
        if (zz > 0.01f) {
            for (i in 0 until 3) {
                val u = ((t * 0.22f + i / 3f) % 1f)
                val size = 1.0f + u * 1.3f
                val x = L.sep * 0.6f + 4f + u * 9f + sin(u * 6f) * 0.8f
                val y = headTop - 1f - u * 11f
                val al = zz * sin(u * PI.toFloat())
                stampFace(r, x - size - 1f, y - size - 1f, x + size + 1f, y + size + 1f, al, r.night) { fx, fy ->
                    val a1 = Sdf.segment(fx, fy, x - size, y - size, x + size, y - size)
                    val a2 = Sdf.segment(fx, fy, x + size, y - size, x - size, y + size)
                    val a3 = Sdf.segment(fx, fy, x - size, y + size, x + size, y + size)
                    min(a1, min(a2, a3)) - 0.42f
                }
            }
        }

        // thinking: three dots climbing toward the upper right
        val th = v[P.THINK]
        if (th > 0.01f) {
            for (i in 0 until 3) {
                val ph = (t * 2.6f - i * 0.7f)
                val pulse = 0.8f + 0.35f * max(0f, sin(ph))
                val x = L.sep + L.w * 0.2f + i * 3.4f
                val y = headTop - 2.5f - i * 3.2f
                val rr = (0.7f + i * 0.35f) * pulse
                stampFace(r, x - 3f, y - 3f, x + 3f, y + 3f, th, r.light) { fx, fy -> Sdf.circle(fx, fy, x, y, rr) }
            }
        }

        // hearts floating up from below
        val hs = v[P.HEARTS]
        if (hs > 0.01f) {
            for (i in 0 until 3) {
                val u = ((t * 0.3f + i * 0.33f) % 1f)
                val side = if (i == 1) 1f else -1f
                val x = side * (L.sep + L.w + 4.6f + i * 0.8f) + sin(u * 9f + i) * 0.9f
                val y = eyeY + 1f - u * 15f
                val s = 1.3f + 0.3f * i
                val al = hs * sin(u * PI.toFloat())
                stampFace(r, x - s - 1f, y - s - 1f, x + s + 1f, y + s + 1f, al, r.blush) { fx, fy ->
                    Sdf.heart((fx - x) / s, (fy - y) / s) * s
                }
            }
        }

        // sparkles: four-point twinkles at the outer corners
        val sp = v[P.SPARK]
        if (sp > 0.01f) {
            for (i in 0 until 2) {
                val side = if (i == 0) 1f else -1f
                val x = side * (L.sep + L.w + 2.2f) + gx
                val y = eyeY - L.h * 0.9f - i * 1.2f
                val tw = 0.5f + 0.5f * sin(t * 6f + i * 2.1f)
                val s = (0.9f + 1.0f * tw) * sp
                stampFace(r, x - s - 1f, y - s - 1f, x + s + 1f, y + s + 1f, sp * (0.4f + 0.6f * tw), r.light) { fx, fy ->
                    star(fx - x, fy - y, s)
                }
            }
        }

        // dizzy: little stars orbiting over the head
        val st = v[P.STARS]
        if (st > 0.01f) {
            for (i in 0 until 3) {
                val a = t * 3.2f + i * (2f * PI.toFloat() / 3f)
                val x = cos(a) * (L.sep + L.w * 0.8f)
                val y = headTop - 1.5f + sin(a) * 1.8f
                val depth = 0.55f + 0.45f * sin(a)
                val s = 1.0f + 0.5f * depth
                stampFace(r, x - s - 1f, y - s - 1f, x + s + 1f, y + s + 1f, st * (0.35f + 0.65f * depth), r.light) { fx, fy ->
                    star(fx - x, fy - y, s)
                }
            }
        }

        // a single tear sliding from the inner corner of the left eye
        val tr = v[P.TEAR]
        if (tr > 0.01f) {
            val u = (t * 0.35f) % 1f
            val x = -L.sep + L.w * 0.55f
            val y = eyeY + L.h * 0.6f + u * 6f
            val al = tr * min(1f, (1f - u) * 3f) * min(1f, u * 6f)
            stampFace(r, x - 2f, y - 3f, x + 2f, y + 2f, al, r.light) { fx, fy ->
                val lx = fx - x
                val ly = fy - y
                min(Sdf.circle(lx, ly, 0f, 0f, 0.8f), max(Sdf.segment(lx, ly, 0f, -2.2f, 0f, 0f) - (0.8f * (ly + 2.2f) / 2.2f).coerceAtLeast(0.05f), -ly))
            }
        }
    }

    private fun question(r: Raster, x: Float, y: Float, scale: Float, alpha: Float) {
        if (alpha <= 0.01f) return
        val s = scale
        stampFace(r, x - 3f * s, y - 4f * s, x + 3f * s, y + 5f * s, alpha, r.light) { fx, fy ->
            val hook = Sdf.arc(fx, fy, x, y - 1.3f * s, 1.7f * s, (-PI + 0.2).toFloat(), (PI * 0.5).toFloat())
            val stem = Sdf.segment(fx, fy, x, y + 0.4f * s, x, y + 1.4f * s)
            val dot = Sdf.circle(fx, fy, x, y + 3.2f * s, 0.62f * s) + 0.55f * s
            min(min(hook, stem), dot) - 0.55f * s
        }
    }

    private fun star(x: Float, y: Float, s: Float): Float {
        // four-point twinkle: two thin crossed diamonds, rounded
        val ax = abs(x)
        val ay = abs(y)
        val d1 = (ax / (s * 0.32f) + ay / s) - 1f
        val d2 = (ax / s + ay / (s * 0.32f)) - 1f
        return min(d1, d2) * s * 0.3f
    }
}
