package com.bunnyos.location

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The opening of the location page, in the style of a children's picture book: a flat, cel-shaded
 * cartoon globe (solid blue sea, chubby two-green continents, one soft shade band, a thick deep-blue
 * outline, little clouds and sparkles) that spins until the watch has a fix, then bounces in
 * on it and says "You are here". The flat colours are painted per pixel into a small bitmap that
 * is scaled up; it is only repainted when something moved.
 */
class GlobeSplash(context: Context) {
    private val bmp = Bitmap.createBitmap(N, N, Bitmap.Config.ARGB_8888)
    private val px = IntArray(N * N)
    private var key = FloatArray(8) { Float.NaN }
    private var scratch = FloatArray(8)
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; strokeJoin = Paint.Join.ROUND }
    private val dst = RectF()
    private val shape = Path()
    init { Thread { WorldMask.warmUp() }.start() }

    private val type: Typeface = runCatching {
        Typeface.Builder(context.assets, "fonts/Fredoka.ttf").setFontVariationSettings("'wght' 700, 'wdth' 100").build()
    }.getOrDefault(Typeface.DEFAULT_BOLD) ?: Typeface.DEFAULT_BOLD

    /** Opacity of the whole splash at `t`, so the page can skip drawing underneath while it is 1. */
    fun opacity(t: Float, fixAt: Float) = GlobeTimeline.opacity(t, fixAt)

    fun draw(canvas: Canvas, size: Float, t: Float, fixAt: Float, lat: Double, lon: Double) {
        val opacity = GlobeTimeline.opacity(t, fixAt)
        if (opacity <= 0f) return
        if (opacity < 1f) canvas.saveLayerAlpha(0f, 0f, size, size, (opacity * 255).toInt())
        val r = size / 2f
        val c = r
        val hasFix = fixAt >= 0f
        val zoomStart = GlobeTimeline.zoomStart(fixAt)
        val s = GlobeTimeline.zoom(t, fixAt)
        // a cartoon bounce: a little squat first, then a springy overshoot before it settles
        val zk = bounce(s)
        val ts = GlobeTimeline.turn(t, fixAt)
        val pk = GlobeTimeline.smooth(ts)

        // where the camera looks: idle spin, then a turn onto the fix at full view, then the zoom
        val spinTime = min(t, GlobeTimeline.turnStart(fixAt))
        val lon0Idle = START_LON - GlobeTimeline.SPIN * spinTime
        var lon0 = lon0Idle
        var pitch = IDLE_PITCH
        if (hasFix) {
            val total = GlobeTimeline.sweep(lon0Idle, lon.toFloat())
            lon0 = lon0Idle - GlobeTimeline.turned(ts, total)
            pitch = IDLE_PITCH + (lat.toFloat() - IDLE_PITCH) * pk
        }
        lon0 = GlobeTimeline.wrap(lon0)

        val rs = r * exp(ln(IDLE_R) + (ln(ZOOM_R) - ln(IDLE_R)) * zk)
        val cx = c
        val cy = c + r * (IDLE_Y + (ZOOM_Y - IDLE_Y) * zk.coerceIn(0f, 1.3f))
        // idle bob keeps the waiting globe alive
        val bob = if (hasFix) 0f else sin(t * 2.4f) * r * 0.012f

        canvas.drawColor(PAPER)
        val ground = 1f - GlobeTimeline.smooth(zk * 1.6f)
        if (ground > 0.01f) drawShadow(canvas, cx, cy + bob, rs, ground)
        if (zk < 0.6f) drawSparkles(canvas, cx, cy + bob, rs, t, 1f - zk / 0.6f)
        shade(size, cx, cy + bob, rs, lon0, pitch, r)
        dst.set(0f, 0f, size, size)
        canvas.drawBitmap(bmp, null, dst, bitmapPaint)
        drawClouds(canvas, cx, cy + bob, rs, lon0, pitch, t, 1f - GlobeTimeline.smooth(zk * 1.4f))
        if (rs < r * 2.2f) {
            fill.style = Paint.Style.STROKE
            fill.strokeWidth = rs * 0.05f
            fill.color = OUTLINE
            canvas.drawCircle(cx, cy + bob, rs, fill)
            fill.style = Paint.Style.FILL
        }

        if (hasFix) drawMarker(canvas, r, cx, cy + bob, rs, lon0, pitch, lat, lon, ts, t)

        val landed = GlobeTimeline.landed(t, fixAt)
        if (hasFix && landed > 0f) drawArrival(canvas, size, landed, lat, lon)
        else if (!hasFix && t > 0.5f) {
            val a = GlobeTimeline.smooth((t - 0.5f) / 0.5f)
            val hop = abs(sin(t * 3f)) * size * 0.01f
            drawText(canvas, "Finding you", c, c + r * 0.87f - hop, size * 0.085f, Color.WHITE, a)
        }
        if (opacity < 1f) canvas.restore()
    }

    /** 0..1 with a small anticipation dip first and a gentle overshoot near the end. */
    private fun bounce(s: Float): Float {
        val x = s.coerceIn(0f, 1f)
        val k = 1.5f
        val back = 1f + (k + 1f) * (x - 1f) * (x - 1f) * (x - 1f) + k * (x - 1f) * (x - 1f)
        val dip = 0.05f * sin(Math.PI.toFloat() * (x / 0.18f).coerceIn(0f, 1f))
        return back - dip
    }

    /** A few tiny four-point sparkles twinkling around the ball. */
    private fun drawSparkles(canvas: Canvas, cx: Float, cy: Float, rs: Float, t: Float, alpha: Float) {
        for (i in 0 until SPARKS) {
            val ang = Math.toRadians((SPARK_ANGLE[i]).toDouble())
            val d = rs * SPARK_DIST[i]
            val x = cx + (cos(ang) * d).toFloat()
            val y = cy - (sin(ang) * d).toFloat()
            val tw = 0.5f + 0.5f * sin(t * 2.6f + i * 2.1f)
            val sz = rs * SPARK_SIZE[i] * (0.5f + 0.5f * tw)
            shape.rewind()
            shape.moveTo(x, y - sz); shape.quadTo(x, y, x + sz, y)
            shape.quadTo(x, y, x, y + sz); shape.quadTo(x, y, x - sz, y)
            shape.quadTo(x, y, x, y - sz)
            fill.style = Paint.Style.STROKE; fill.strokeWidth = sz * 0.28f; fill.strokeJoin = Paint.Join.ROUND
            fill.color = withAlpha(OUTLINE, alpha)
            canvas.drawPath(shape, fill)
            fill.style = Paint.Style.FILL
            fill.color = withAlpha(Color.WHITE, alpha)
            canvas.drawPath(shape, fill)
        }
    }

    /** White cartoon puffs riding on the sphere; they turn with it and fade as the camera dives in. */
    private fun drawClouds(canvas: Canvas, cx: Float, cy: Float, rs: Float, lon0: Float, pitch: Float, t: Float, alpha: Float) {
        if (alpha <= 0.01f) return
        val p = Math.toRadians(pitch.toDouble())
        for (i in CLOUD_LAT.indices) {
            val phi = Math.toRadians(CLOUD_LAT[i].toDouble())
            val dl = Math.toRadians((CLOUD_LON[i] + t * 2.5f * (1 + i % 2) - lon0).toDouble())
            val x = cos(phi) * sin(dl)
            val y = cos(p) * sin(phi) - sin(p) * cos(phi) * cos(dl)
            val z = sin(p) * sin(phi) + cos(p) * cos(phi) * cos(dl)
            if (z < 0.2) continue
            val a = alpha * ((z - 0.2) / 0.3).coerceIn(0.0, 1.0).toFloat()
            val mx = cx + (x * rs * 1.04).toFloat()
            val my = cy - (y * rs * 1.04).toFloat()
            val u = rs * 0.075f * (0.55f + 0.45f * z.toFloat())
            puff(canvas, mx, my, u, a)
        }
    }

    private fun puff(canvas: Canvas, x: Float, y: Float, u: Float, a: Float) {
        // three bumps on a flat base, drawn once as a soft outline then once white
        for (pass in 0..1) {
            fill.style = if (pass == 0) Paint.Style.FILL_AND_STROKE else Paint.Style.FILL
            fill.strokeWidth = u * 0.5f
            fill.color = withAlpha(if (pass == 0) CLOUD_EDGE else Color.WHITE, a)
            canvas.drawCircle(x - u * 1.0f, y + u * 0.2f, u * 0.8f, fill)
            canvas.drawCircle(x + u * 1.0f, y + u * 0.25f, u * 0.7f, fill)
            canvas.drawCircle(x, y - u * 0.2f, u * 1.1f, fill)
        }
        fill.style = Paint.Style.FILL
    }

    private fun drawShadow(canvas: Canvas, cx: Float, cy: Float, rs: Float, alpha: Float) {
        // a flat, hard-edged ground shadow
        fill.color = withAlpha(0xFF2B6FC0.toInt(), 0.2f * alpha)
        dst.set(cx - rs * 0.72f, cy + rs * 0.98f, cx + rs * 0.72f, cy + rs * 1.16f)
        canvas.drawOval(dst, fill)
    }

    /** The marker: where the fix is on the sphere (only while that side faces us). */
    private fun drawMarker(canvas: Canvas, r: Float, cx: Float, cy: Float, rs: Float, lon0: Float, pitch: Float, lat: Double, lon: Double, ts: Float, t: Float) {
        val phi = Math.toRadians(lat)
        val dl = Math.toRadians(lon - lon0)
        val p = Math.toRadians(pitch.toDouble())
        val x = cos(phi) * sin(dl)
        val y = cos(p) * sin(phi) - sin(p) * cos(phi) * cos(dl)
        val z = sin(p) * sin(phi) + cos(p) * cos(phi) * cos(dl)
        if (z <= 0.02) return
        val appear = bounce(((ts - 0.15f) / 0.45f).coerceIn(0f, 1f)).coerceAtLeast(0f)
        // pulse once it has popped in, through the turn, the zoom and the hold
        val pulse = ts > 0.5f
        if (appear <= 0f) return
        val mx = cx + (x * rs).toFloat()
        val my = cy - (y * rs).toFloat()
        val base = r * 0.065f * appear * (0.6f + 0.4f * z.toFloat())
        // two ripples that grow and fade, once the globe has settled
        if (pulse) for (k in 0..1) {
            val ph = ((t * 0.75f + k * 0.5f) % 1f)
            fill.style = Paint.Style.STROKE
            fill.strokeWidth = base * 0.3f
            fill.color = withAlpha(Color.WHITE, (1f - ph) * 0.9f)
            canvas.drawCircle(mx, my, base * (1.3f + 2.6f * ph), fill)
        }
        fill.style = Paint.Style.FILL
        val bounceUp = if (pulse) abs(sin(t * 4.5f)) * base * 0.12f else 0f
        fill.color = OUTLINE
        canvas.drawCircle(mx, my - bounceUp, base * 1.32f, fill)
        fill.color = Color.WHITE
        canvas.drawCircle(mx, my - bounceUp, base * 1.08f, fill)
        fill.color = PIN
        canvas.drawCircle(mx, my - bounceUp, base * 0.78f, fill)
    }

    private fun drawArrival(canvas: Canvas, size: Float, landed: Float, lat: Double, lon: Double) {
        val r = size / 2f
        val a1 = bounce(((landed - 0.05f) / 0.5f).coerceIn(0f, 1f)).coerceIn(0f, 1.2f)
        val a2 = GlobeTimeline.smooth((landed - 0.35f) / 0.35f)
        val drop = (1f - a1.coerceAtMost(1f)) * r * 0.1f
        drawText(canvas, "You are here", r, r + r * 0.56f - drop, size * 0.125f * (0.85f + 0.15f * a1.coerceAtMost(1.1f)), Color.WHITE, a1.coerceIn(0f, 1f))
        val coords = String.format(Locale.US, "%.4f %s  %.4f %s", abs(lat), if (lat >= 0) "N" else "S", abs(lon), if (lon >= 0) "E" else "W")
        drawText(canvas, coords, r, r + r * 0.82f, size * 0.056f, Color.WHITE, a2)
    }

    /** Chunky white lettering with a thick deep-blue outline, like a picture-book title. */
    private fun drawText(canvas: Canvas, s: String, x: Float, y: Float, px: Float, color: Int, alpha: Float) {
        if (alpha <= 0.01f) return
        text.typeface = type
        text.textSize = px
        text.style = Paint.Style.STROKE
        text.strokeWidth = px * 0.24f
        text.color = withAlpha(OUTLINE, alpha)
        canvas.drawText(s, x, y, text)
        text.style = Paint.Style.FILL
        text.color = withAlpha(color, alpha)
        canvas.drawText(s, x, y, text)
    }

    /** Paints the flat sphere into the small bitmap, unless nothing moved since the last frame. */
    private fun shade(size: Float, cx: Float, cy: Float, rs: Float, lon0: Float, pitch: Float, r: Float) {
        val now = scratch
        now[0] = size; now[1] = cx; now[2] = cy; now[3] = rs; now[4] = lon0; now[5] = pitch
        if (now.contentEquals(key)) return
        scratch = key
        key = now
        val k = size / N
        val rsB = rs / k
        val cxB = cx / k
        val cyB = cy / k
        val inv = 1f / rsB
        // the shade band is painted as if the ball kept its idle size, so it is still there zoomed in
        // half-width of the soft step at a coast, about one painted pixel, so the edges are smooth at any zoom
        val hw = min(0.1f, 6f / rsB) + 0.004f
        val shadeScale = rs / (IDLE_R * r)
        val pr = Math.toRadians(pitch.toDouble())
        val sinP = sin(pr).toFloat()
        val cosP = cos(pr).toFloat()
        var idx = 0
        for (j in 0 until N) {
            val v0 = (cyB - (j + 0.5f)) * inv
            for (i in 0 until N) {
                var u = ((i + 0.5f) - cxB) * inv
                var v = v0
                val d2 = u * u + v * v
                if (d2 > 1.2f) { px[idx++] = 0; continue }
                val d = sqrt(d2)
                val edge = ((1f - d) * rsB + 0.5f).coerceIn(0f, 1f)
                if (edge <= 0f) { px[idx++] = 0; continue }
                var w = 0f
                if (d2 < 1f) w = sqrt(1f - d2) else { u /= d; v /= d }
                val lat = asin(w * sinP + v * cosP) * RAD
                val lon = lon0 + atan2(u, w * cosP - v * sinP) * RAD
                val m = WorldMask.sample(lon, lat)

                // flat regions: sea, a coastal outline, then two greens (a pale shore ring and the inland)
                val land = smoothstep(T_LAND - hw, T_LAND + hw, m)
                val rim = smoothstep(T_RIM - hw, T_RIM + hw, m) * (1f - land)
                val inland = smoothstep(T_INLAND - hw, T_INLAND + hw, m)
                // shade band on the lower right, flat with a soft edge
                var us = u * shadeScale; var vs = v * shadeScale
                val ds2 = us * us + vs * vs
                if (ds2 > 1f) { val q = 1f / sqrt(ds2); us *= q; vs *= q }
                val ws = sqrt(max(0f, 1f - us * us - vs * vs))
                val lit = LX * us + LY * vs + LZ * ws
                val dark = 1f - smoothstep(0.2f, 0.34f, lit)

                var rr = lerp(SEA_R, SEA_DARK_R, dark); var gg = lerp(SEA_G, SEA_DARK_G, dark); var bb = lerp(SEA_B, SEA_DARK_B, dark)
                val shoreR = lerp(G1_R, G1_DARK_R, dark); val shoreG = lerp(G1_G, G1_DARK_G, dark); val shoreB = lerp(G1_B, G1_DARK_B, dark)
                val inR = lerp(G2_R, G2_DARK_R, dark); val inG = lerp(G2_G, G2_DARK_G, dark); val inB = lerp(G2_B, G2_DARK_B, dark)
                // outline ring first, then land over it
                rr = lerp(rr, OUT_R, rim); gg = lerp(gg, OUT_G, rim); bb = lerp(bb, OUT_B, rim)
                val lr = lerp(shoreR, inR, inland); val lg = lerp(shoreG, inG, inland); val lb = lerp(shoreB, inB, inland)
                rr = lerp(rr, lr, land); gg = lerp(gg, lg, land); bb = lerp(bb, lb, land)
                val a = (edge * 255f).toInt()
                px[idx++] = (a shl 24) or (clamp255(rr) shl 16) or (clamp255(gg) shl 8) or clamp255(bb)
            }
        }
        bmp.setPixels(px, 0, N, 0, 0, N, N)
    }

    private fun clamp255(x: Float): Int = if (x <= 0f) 0 else if (x >= 255f) 255 else x.toInt()
    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
    private fun smoothstep(a: Float, b: Float, x: Float): Float { val s = ((x - a) / (b - a)).coerceIn(0f, 1f); return s * s * (3f - 2f * s) }
    private fun withAlpha(color: Int, a: Float): Int = (color and 0xFFFFFF) or ((a.coerceIn(0f, 1f) * 255f).toInt() shl 24)

    /** Radians from an arcsine polynomial, good to about 5e-5. */
    private fun asin(x: Float): Float {
        val a = abs(x).coerceAtMost(1f)
        val r = 1.5707964f - sqrt(1f - a) * (1.5707288f + a * (-0.2121144f + a * (0.074261f + a * -0.0187293f)))
        return if (x < 0f) -r else r
    }

    private fun atan2(y: Float, x: Float): Float {
        val ax = abs(x); val ay = abs(y)
        val mx = max(ax, ay)
        if (mx == 0f) return 0f
        val a = min(ax, ay) / mx
        val s = a * a
        var r = ((-0.0464964749f * s + 0.15931422f) * s - 0.327622764f) * s * a + a
        if (ay > ax) r = 1.5707964f - r
        if (x < 0f) r = 3.1415927f - r
        return if (y < 0f) -r else r
    }

    companion object {
        /** The painted bitmap is this many pixels square, scaled up to the screen. */
        private const val N = 216
        private const val RAD = 57.29578f
        private const val T_LAND = 0.3f
        private const val T_RIM = 0.19f
        private const val T_INLAND = 0.62f
        private const val START_LON = 20f
        private const val IDLE_PITCH = 18f
        private const val IDLE_R = 0.74f
        private const val ZOOM_R = 2.35f
        private const val IDLE_Y = -0.08f
        private const val ZOOM_Y = -0.22f
        private const val SPARKS = 4
        private val SPARK_ANGLE = floatArrayOf(40f, 150f, 215f, 320f)
        private val SPARK_DIST = floatArrayOf(1.14f, 1.12f, 1.16f, 1.14f)
        private val SPARK_SIZE = floatArrayOf(0.14f, 0.1f, 0.12f, 0.09f)
        private val CLOUD_LAT = floatArrayOf(22f, -8f, 42f, -30f, 8f, 55f)
        private val CLOUD_LON = floatArrayOf(-40f, 70f, 110f, -110f, 175f, -75f)
        // light from the upper left, a little in front
        private const val LX = -0.42f
        private const val LY = 0.5f
        private const val LZ = 0.76f
        private const val PAPER = 0xFFFFF1D3.toInt()
        private const val OUTLINE = 0xFF1B56B0.toInt()
        private const val PIN = 0xFFFF4D5E.toInt()
        private const val CLOUD_EDGE = 0xFFBFE0FF.toInt()
        private val OUT_R = 0x1B.toFloat(); private val OUT_G = 0x56.toFloat(); private val OUT_B = 0xB0.toFloat()
        private val SEA_R = 0x3F.toFloat(); private val SEA_G = 0xAE.toFloat(); private val SEA_B = 0xFF.toFloat()
        private val SEA_DARK_R = 0x2C.toFloat(); private val SEA_DARK_G = 0x8B.toFloat(); private val SEA_DARK_B = 0xEE.toFloat()
        private val G1_R = 0xA8.toFloat(); private val G1_G = 0xE5.toFloat(); private val G1_B = 0x6B.toFloat()
        private val G1_DARK_R = 0x7F.toFloat(); private val G1_DARK_G = 0xC9.toFloat(); private val G1_DARK_B = 0x5A.toFloat()
        private val G2_R = 0x5F.toFloat(); private val G2_G = 0xCF.toFloat(); private val G2_B = 0x5B.toFloat()
        private val G2_DARK_R = 0x3F.toFloat(); private val G2_DARK_G = 0xAE.toFloat(); private val G2_DARK_B = 0x4F.toFloat()
    }
}
