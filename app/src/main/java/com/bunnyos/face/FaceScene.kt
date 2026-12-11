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
        /** Two big round eyeballs (ovals and pills, never corners), centred on the black page. */
        val SOFT = FaceLayout(sep = 9.2f, eyeY = 1.0f, w = 7.4f, h = 8.4f, round = 1.0f, mouthGap = 3.0f, gazeX = 4.4f, gazeY = 3.0f, stroke = 0.95f)
    }
}

/** Pupil radius as a fraction of the eye's smaller half-size. */
private const val PUPIL_R = 0.56f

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
     * @param eyesAtX sideways shift of the whole face, in screen layout units
     * @param tiltAdd extra head tilt in radians, on top of the expression's own
     */
    fun compose(r: Raster, b: FaceBrain, scale: Float = 1f, eyesAt: Float = Float.NaN, eyesAtX: Float = 0f, tiltAdd: Float = 0f) {
        r.clear()
        val v = b.params
        val t = b.time
        val L = FaceLayout.SOFT
        layout = L

        // ---- transform
        k = scale
        sx = b.scaleX; sy = b.scaleY
        val tilt = v[P.TILT] + tiltAdd
        cosT = cos(tilt); sinT = sin(tilt)
        ax = 0f
        ay = L.eyeY + L.h * (1f + v[P.EYES_Y])
        ox = (b.offsetX + v[P.SHIFT_X] * L.w) * k + eyesAtX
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

            // pupils: a dark disc and two catchlights inside each round eye. They look a little
            // further than the eye moves, so the gaze reads; they fade out when the eye turns into
            // an arch, a heart or a spiral, and get small when the eyes open wide.
            // ...and when the eye narrows to a slit (bored, mid-blink) they slip away
            val pupilA = (1f - max(arch, max(heart, spiral))) * ((hl - 1.6f) / 1.6f).coerceIn(0f, 1f)
            if (pupilA > 0.02f) {
                val openWide = max(0f, hMul - 1f)
                val pr = min(w, h0) * PUPIL_R / (1f + 1.4f * openWide)
                val pcx = ex + gx * w * 0.3f - side * w * 0.05f
                val pcy = ey + lidDrop + gy * hl * 0.3f + hl * 0.12f
                fun eyeD(fx: Float, fy: Float): Float {
                    val lx = fx - ex
                    val ly = fy - ey
                    val py = ly - lidDrop
                    var d = Sdf.roundBox(tc * lx + ts * py, -ts * lx + tc * py, w, hl, rad)
                    if (bot > 0.002f) {
                        val ccy = h - 2f * h * bot + rc
                        d = Sdf.smax(d, rc - kotlin.math.sqrt(lx * lx + (ly - ccy) * (ly - ccy)), 2.6f)
                    }
                    return d
                }
                stampFace(r, pcx - pr - 1f, pcy - pr - 1f, pcx + pr + 1f, pcy + pr + 1f, pupilA, r.pupil) { fx, fy ->
                    max(Sdf.circle(fx, fy, pcx, pcy, pr), eyeD(fx, fy) + 0.35f)
                }
                val big = pr * 0.32f
                val small = pr * 0.13f
                stampFace(r, pcx - pr, pcy - pr, pcx + pr, pcy + pr, pupilA, r.spark) { fx, fy ->
                    val inEye = eyeD(fx, fy) + 0.35f
                    max(min(Sdf.circle(fx, fy, pcx - pr * 0.36f, pcy - pr * 0.38f, big), Sdf.circle(fx, fy, pcx + pr * 0.38f, pcy + pr * 0.36f, small)), inEye)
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

        // No props or symbols: the eyes, a tiny mouth and the cheeks carry every feeling.
    }
}
