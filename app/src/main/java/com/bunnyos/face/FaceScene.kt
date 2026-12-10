package com.bunnyos.face

import kotlin.math.PI
import kotlin.math.abs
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
        /** Two flat, softly rounded rectangles sitting low and close on a dark face. */
        val SOFT = FaceLayout(sep = 7.7f, eyeY = 4.6f, w = 6.2f, h = 7.0f, round = 0.36f, mouthGap = 2.6f, gazeX = 4.0f, gazeY = 2.8f, stroke = 0.8f)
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
     * @param timeText e.g. "9:41"; shown with the brain's clock amount.
     * @param ambient low-power rendering: closed resting eyes and thin numerals only.
     * @param drift burn-in shift in layout units (applied by the renderer).
     */
    fun compose(r: Raster, b: FaceBrain, timeText: String, ambient: Boolean, colonAlpha: Float = 1f) {
        r.clear()
        if (ambient) { composeAmbient(r, timeText); return }

        val v = b.params
        val t = b.time
        val L = FaceLayout.SOFT
        layout = L
        val c = b.clock

        // ---- transform
        val clockScale = 0.66f
        k = Sdf.mix(1f, clockScale, c)
        val eyeYClock = -10.6f
        sx = b.scaleX; sy = b.scaleY
        val tilt = v[P.TILT]
        cosT = cos(tilt); sinT = sin(tilt)
        ax = 0f
        ay = L.eyeY + L.h * (1f + v[P.EYES_Y])
        ox = (b.offsetX + v[P.SHIFT_X] * L.w) * k
        oy = b.offsetY * k + Sdf.mix(0f, eyeYClock - L.eyeY * clockScale, c)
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
            val rad = roundF * min(w, h)
            val lid = (if (left) v[P.LID_L] else v[P.LID_R]).coerceIn(0f, 0.95f)
            val ang = v[P.LID_ANG]
            val slope = tan(ang) * min(1f, lid * 4f + abs(ang) * 0.3f)
            val bot = v[P.LID_BOT].coerceIn(0f, 0.8f)
            val arch = (if (left) v[P.ARCH_L] else v[P.ARCH_R]).coerceIn(0f, 1f)
            val heart = v[P.HEART].coerceIn(0f, 1f)
            val spiral = v[P.SPIRAL].coerceIn(0f, 1f)
            val stroke = L.stroke * 1.25f
            val rc = w * 2.4f
            val ext = max(w, h0) * 1.35f + 1.5f
            val squash = 1f - 0.9f * blink
            stampFace(r, ex - ext, ey - ext, ex + ext, ey + ext, 1f, r.light) { fx, fy ->
                val lx = fx - ex
                val ly = fy - ey
                var d = Sdf.roundBox(lx, ly, w, h, rad)
                if (lid > 0.002f || abs(slope) > 0.01f) {
                    val yLine = -h + 2f * h * lid + slope * lx * inner
                    d = Sdf.smax(d, (yLine - ly) * cos(ang), 1.1f)
                }
                if (bot > 0.002f) {
                    val ccy = h - 2f * h * bot + rc
                    d = Sdf.smax(d, rc - kotlin.math.sqrt(lx * lx + (ly - ccy) * (ly - ccy)), 1.4f)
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
                val th = L.stroke * 1.0f
                stampFace(r, min(ix, oxb) - 2f, min(iy, oyb) - 2f, max(ix, oxb) + 2f, max(iy, oyb) + 2f, ba, r.light) { fx, fy ->
                    Sdf.segment(fx, fy, ix, iy, oxb, oyb) - th
                }
            }

            // blush
            val bl = v[P.BLUSH]
            if (bl > 0.01f) {
                val cx = side * (L.sep + L.w * 0.55f) + gx * L.gazeX * 0.6f
                val cy = eyeY + L.h * 1.0f + 1.6f
                stampFace(r, cx - 3f, cy - 2f, cx + 3f, cy + 2f, min(1f, bl), r.blush) { fx, fy ->
                    Sdf.ellipse(fx - cx, fy - cy, 1.9f, 0.85f)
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
                    val al = listen * sin(u * PI.toFloat()) * (0.5f + 0.5f * (1f - u))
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

        // ---- firefly (screen space)
        if (b.fireflyAlpha > 0.01f) {
            val fx = b.fireflyX
            val fy = b.fireflyY
            r.stamp(fx - 2f, fy - 2f, fx + 2f, fy + 2f, b.fireflyAlpha, r.light) { x, y -> Sdf.circle(x, y, fx, fy, 0.75f) }
        }

        // ---- time
        if (c > 0.01f) {
            val h = 11.5f
            val cy = 6.9f + (1f - c) * 6f
            Glyphs.stamp(r, r.light, timeText, 0f, cy, h, 0.98f, c * c, colonAlpha)
        }
    }

    private fun props(r: Raster, v: FloatArray, t: Float, L: FaceLayout, headTop: Float, eyeY: Float, gx: Float) {
        // coffee: a cup beside the face, steam curling up, a little question mark
        val coffee = v[P.COFFEE]
        if (coffee > 0.01f) {
            val cx = L.sep + L.w + 6.2f
            val cy = eyeY + L.h * 0.55f + (1f - coffee) * 4f
            val a = coffee
            stampFace(r, cx - 5f, cy - 4f, cx + 6f, cy + 5f, a, r.light) { fx, fy ->
                val lx = fx - cx
                val ly = fy - cy
                // body: slightly tapered rounded box
                val taper = 1f + ly * 0.04f
                val body = Sdf.roundBox(lx / taper, ly, 3.1f, 2.7f, 1.3f)
                val handle = abs(Sdf.ellipse(lx - 3.4f, ly + 0.2f, 1.5f, 1.25f)) - 0.55f
                val saucer = Sdf.segment(lx, ly, -4.3f, 3.6f, 4.3f, 3.6f) - 0.5f
                min(min(body, max(handle, -body - 0.2f)), saucer)
            }
            // steam: two strands of soft puffs rising and fading
            for (s in 0 until 2) {
                val baseX = cx - 1.2f + s * 2.4f
                for (pIdx in 0 until 6) {
                    val u = ((t * 0.55f + pIdx / 6f + s * 0.37f) % 1f)
                    val y = cy - 3.6f - u * 8.5f
                    val x = baseX + sin(u * 7f + s * 2f + t * 1.3f) * 0.9f
                    val rr = 0.55f * (1f - u * 0.5f)
                    val al = a * sin(u * PI.toFloat()) * 0.9f
                    stampFace(r, x - 1f, y - 1f, x + 1f, y + 1f, al, r.light) { fx, fy -> Sdf.circle(fx, fy, x, y, rr) }
                }
            }
            val q = coffee * (0.5f + 0.5f * sin(t * 1.4f)).let { if (it > 0.5f) 1f else it * 2f }
            question(r, cx + 4.2f, cy - 9.8f, 0.8f, q)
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
                val ph = (t * 2.2f - i * 0.5f)
                val pulse = 0.55f + 0.45f * max(0f, sin(ph))
                val x = L.sep + 1.5f + i * 3.0f
                val y = headTop - 0.5f - i * 2.6f
                val rr = 0.55f + i * 0.22f
                stampFace(r, x - 2f, y - 2f, x + 2f, y + 2f, th * pulse, r.light) { fx, fy -> Sdf.circle(fx, fy, x, y, rr) }
            }
        }

        // hearts floating up from below
        val hs = v[P.HEARTS]
        if (hs > 0.01f) {
            for (i in 0 until 3) {
                val u = ((t * 0.3f + i * 0.33f) % 1f)
                val side = if (i == 1) 1f else -1f
                val x = side * (L.sep + L.w + 3f + i * 0.8f) + sin(u * 9f + i) * 0.9f
                val y = eyeY + 2f - u * 14f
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

    private fun composeAmbient(r: Raster, timeText: String) {
        // Resting eyes: two closed lids, gently curved, above the time.
        val L = FaceLayout.SOFT
        val eyeY = -9.2f
        for (side in intArrayOf(-1, 1)) {
            val ex = side * L.sep * 0.62f
            r.stamp(ex - 4f, eyeY - 2f, ex + 4f, eyeY + 3f, 0.55f, r.light) { x, y ->
                Sdf.arc(x, y, ex, eyeY - 1.5f, 2.6f, 0.45f, (PI - 0.45).toFloat()) - 0.42f
            }
        }
        Glyphs.stamp(r, r.night, timeText, 0f, 6.4f, 12.5f, 0.5f, 0.85f, 0.85f)
    }
}
