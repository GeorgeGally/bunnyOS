package com.bunnyos.location

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.bunnyos.Accent
import com.bunnyos.face.ClockDial
import com.bunnyos.face.ClockPalette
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
 * The opening of the location page: a toy globe, drawn in code from a tiny land mask, that spins
 * until the watch has a fix, then turns to it, zooms in and says "You are here". The sphere is
 * shaded per pixel into a small bitmap (soft light, shallow shore, a pale rim of the accent) and
 * scaled up; it is only re-shaded when something moved.
 */
class GlobeSplash(context: Context) {
    private val dial = ClockDial()
    private val bmp = Bitmap.createBitmap(N, N, Bitmap.Config.ARGB_8888)
    private val px = IntArray(N * N)
    private var key = FloatArray(8) { Float.NaN }
    private var scratch = FloatArray(8)
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val dst = RectF()
    private val sparkle = android.graphics.Path()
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
        val zk = GlobeTimeline.smooth((s - 0.1f) / 0.9f)
        val pk = GlobeTimeline.smooth(s)

        // where the camera looks: idle spin, then a sweep onto the fix
        val spinTime = min(t, zoomStart)
        val lon0Idle = START_LON - GlobeTimeline.SPIN * spinTime
        var lon0 = lon0Idle
        var pitch = IDLE_PITCH
        if (hasFix) {
            val total = GlobeTimeline.sweep(lon0Idle, lon.toFloat())
            lon0 = lon0Idle - GlobeTimeline.turned(s, total)
            pitch = IDLE_PITCH + (lat.toFloat() - IDLE_PITCH) * pk
        }
        lon0 = GlobeTimeline.wrap(lon0)

        val rs = r * exp(ln(IDLE_R) + (ln(ZOOM_R) - ln(IDLE_R)) * zk)
        val cx = c
        val cy = c + r * (IDLE_Y + (ZOOM_Y - IDLE_Y) * zk)

        dial.drawDial(canvas, size, analog = 0f, night = 0f)
        val ballShadow = 1f - GlobeTimeline.smooth(zk * 1.6f)
        if (ballShadow > 0.01f) drawShadow(canvas, cx, cy, rs, ballShadow)
        shade(size, cx, cy, rs, lon0, pitch)
        dst.set(0f, 0f, size, size)
        canvas.drawBitmap(bmp, null, dst, bitmapPaint)
        if (rs < r * 1.5f) drawRim(canvas, cx, cy, rs)
        if (zk < 0.6f) drawSparkles(canvas, cx, cy, rs, t, 1f - zk / 0.6f)

        if (hasFix) drawMarker(canvas, r, cx, cy, rs, lon0, pitch, lat, lon, s, GlobeTimeline.landed(t, fixAt), t)

        val landed = GlobeTimeline.landed(t, fixAt)
        if (hasFix && landed > 0f) drawArrival(canvas, size, landed, lat, lon)
        else if (!hasFix && t > 0.5f) {
            val a = GlobeTimeline.smooth((t - 0.5f) / 0.5f) * (0.7f + 0.3f * sin(t * 3f))
            drawText(canvas, "Finding you", c, c + r * 0.86f, size * 0.07f, NAVY, a)
        }
        if (opacity < 1f) canvas.restore()
    }

    /** A few tiny four-point sparkles twinkling around the ball. */
    private fun drawSparkles(canvas: Canvas, cx: Float, cy: Float, rs: Float, t: Float, alpha: Float) {
        for (i in 0 until SPARKS) {
            val ang = Math.toRadians((SPARK_ANGLE[i]).toDouble())
            val d = rs * SPARK_DIST[i]
            val x = cx + (cos(ang) * d).toFloat()
            val y = cy - (sin(ang) * d).toFloat()
            val tw = 0.5f + 0.5f * sin(t * 2.6f + i * 2.1f)
            val sz = rs * SPARK_SIZE[i] * (0.45f + 0.55f * tw)
            fill.color = withAlpha(Color.WHITE, alpha * (0.55f + 0.45f * tw))
            fill.style = Paint.Style.FILL
            sparkle.rewind()
            sparkle.moveTo(x, y - sz); sparkle.quadTo(x, y, x + sz, y)
            sparkle.quadTo(x, y, x, y + sz); sparkle.quadTo(x, y, x - sz, y)
            sparkle.quadTo(x, y, x, y - sz)
            // a soft shadow keeps white sparkles visible on the cream plate
            fill.setShadowLayer(sz * 0.5f, 0f, 0f, withAlpha(0xFF6FA8E8.toInt(), alpha * 0.8f))
            canvas.drawPath(sparkle, fill)
            fill.clearShadowLayer()
        }
    }

    private fun drawShadow(canvas: Canvas, cx: Float, cy: Float, rs: Float, alpha: Float) {
        canvas.save()
        canvas.translate(cx, cy + rs * 1.02f)
        canvas.scale(1f, 0.2f)
        fill.shader = RadialGradient(0f, 0f, rs * 0.85f, intArrayOf(withAlpha(ClockPalette.INK, 0.3f * alpha), withAlpha(ClockPalette.INK, 0f)), floatArrayOf(0.2f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(0f, 0f, rs * 0.85f, fill)
        canvas.restore()
        fill.shader = null
    }

    /** A thin glow of the accent just outside the ball. */
    private fun drawRim(canvas: Canvas, cx: Float, cy: Float, rs: Float) {
        val outer = rs * 1.1f
        val soft = RIM
        fill.shader = RadialGradient(
            cx, cy, outer,
            intArrayOf(0, 0, withAlpha(soft, 0.55f), 0),
            floatArrayOf(0f, 0.955f / 1.1f, 1.012f / 1.1f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(cx, cy, outer, fill)
        fill.shader = null
    }

    /** The pulsing dot, where the fix is on the sphere (only while that side faces us). */
    private fun drawMarker(canvas: Canvas, r: Float, cx: Float, cy: Float, rs: Float, lon0: Float, pitch: Float, lat: Double, lon: Double, s: Float, landed: Float, t: Float) {
        val phi = Math.toRadians(lat)
        val dl = Math.toRadians(lon - lon0)
        val p = Math.toRadians(pitch.toDouble())
        val x = cos(phi) * sin(dl)
        val y = cos(p) * sin(phi) - sin(p) * cos(phi) * cos(dl)
        val z = sin(p) * sin(phi) + cos(p) * cos(phi) * cos(dl)
        if (z <= 0.02) return
        val appear = GlobeTimeline.smooth((s - 0.35f) / 0.4f)
        if (appear <= 0f) return
        val mx = cx + (x * rs).toFloat()
        val my = cy - (y * rs).toFloat()
        val base = r * (0.045f + 0.03f * GlobeTimeline.smooth(s)) * appear * (0.6f + 0.4f * z.toFloat())
        // two ripples that grow and fade, once the globe has settled
        if (landed > 0f) for (k in 0..1) {
            val ph = ((t * 0.75f + k * 0.5f) % 1f)
            fill.style = Paint.Style.STROKE
            fill.strokeWidth = base * 0.25f
            fill.color = withAlpha(Color.WHITE, (1f - ph) * 0.8f)
            canvas.drawCircle(mx, my, base * (1.2f + 2.6f * ph), fill)
        }
        fill.style = Paint.Style.FILL
        fill.color = withAlpha(ClockPalette.INK, 0.28f * appear)
        canvas.drawCircle(mx + base * 0.1f, my + base * 0.28f, base * 1.12f, fill)
        fill.color = Color.WHITE
        canvas.drawCircle(mx, my, base * 1.12f, fill)
        val pulse = 1f + 0.08f * sin(t * 5f)
        fill.color = Accent.base
        canvas.drawCircle(mx, my, base * 0.78f * pulse, fill)
    }

    private fun drawArrival(canvas: Canvas, size: Float, landed: Float, lat: Double, lon: Double) {
        val r = size / 2f
        val a1 = GlobeTimeline.smooth((landed - 0.1f) / 0.4f)
        val a2 = GlobeTimeline.smooth((landed - 0.35f) / 0.4f)
        // a soft ink shade rising from the bottom so the cream text reads on sea or land
        fill.shader = LinearGradient(0f, r + r * 0.05f, 0f, size, withAlpha(NAVY, 0f), withAlpha(NAVY, 0.85f * a1), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, size, size, fill)
        fill.shader = null
        val rise = (1f - a1) * r * 0.06f
        drawText(canvas, "You are here", r, r + r * 0.54f + rise, size * 0.115f, ClockPalette.DIAL_LIT, a1)
        val coords = String.format(Locale.US, "%.4f %s  %.4f %s", abs(lat), if (lat >= 0) "N" else "S", abs(lon), if (lon >= 0) "E" else "W")
        drawText(canvas, coords, r, r + r * 0.81f + rise, size * 0.058f, ClockPalette.DIAL_LIT, a2 * 0.92f)
    }

    private fun drawText(canvas: Canvas, s: String, x: Float, y: Float, px: Float, color: Int, alpha: Float) {
        if (alpha <= 0.01f) return
        text.typeface = type
        text.textSize = px
        text.color = withAlpha(NAVY, 0.4f * alpha)
        canvas.drawText(s, x, y + px * 0.05f, text)
        text.color = withAlpha(color, alpha)
        canvas.drawText(s, x, y, text)
    }

    /** Shades the sphere into the small bitmap, unless nothing moved since the last frame. */
    private fun shade(size: Float, cx: Float, cy: Float, rs: Float, lon0: Float, pitch: Float) {
        val accent = RIM
        val now = scratch
        now[0] = size; now[1] = cx; now[2] = cy; now[3] = rs; now[4] = lon0; now[5] = pitch; now[6] = accent.toFloat(); now[7] = Accent.base.toFloat()
        if (now.contentEquals(key)) return
        scratch = key
        key = now
        val k = size / N
        val rsB = rs / k
        val cxB = cx / k
        val cyB = cy / k
        val inv = 1f / rsB
        val pr = Math.toRadians(pitch.toDouble())
        val sinP = sin(pr).toFloat()
        val cosP = cos(pr).toFloat()
        val rimR = Color.red(RIM); val rimG = Color.green(RIM); val rimB = Color.blue(RIM)
        val sea0R = SEA_R; val sea0G = SEA_G; val sea0B = SEA_B
        val sea1R = SHORE_R; val sea1G = SHORE_G; val sea1B = SHORE_B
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
                val cover = smoothstep(0.34f, 0.66f, m)
                val shallow = smoothstep(0.04f, 0.4f, m) * (1f - cover)

                val diff = max(0f, LX * u + LY * v + LZ * w)
                val hx = LX; val hy = LY; val hz = LZ + 1f
                val hl = 1f / sqrt(hx * hx + hy * hy + hz * hz)
                val sp = max(0f, (u * hx + v * hy + w * hz) * hl)
                val sp2 = sp * sp; val sp4 = sp2 * sp2; val sp8 = sp4 * sp4; val sp16 = sp8 * sp8
                val spec = sp16 * sp16 * 0.34f * (1f - cover)

                // sea: deep to shallow ink; land: cream, shaded toward the dial's shade
                val sr = lerp(sea0R, sea1R, shallow); val sg = lerp(sea0G, sea1G, shallow); val sb = lerp(sea0B, sea1B, shallow)
                val lit = 0.62f + 0.55f * diff
                val seaR = sr * lit; val seaG = sg * lit; val seaB = sb * lit
                val ld = min(1f, diff * 1.15f)
                var landR = lerp(SHADE_R, LAND_R, ld); var landG = lerp(SHADE_G, LAND_G, ld); var landB = lerp(SHADE_B, LAND_B, ld)
                // snow on the poles, and a paler fringe where the land is thin (hills toward the middle stay greener)
                val snow = smoothstep(66f, 76f, abs(lat))
                landR = lerp(landR, 250f, snow); landG = lerp(landG, 252f, snow); landB = lerp(landB, 255f, snow)
                val gloss = sp16 * sp16 * 0.34f
                var rr = lerp(seaR, landR, cover) + (spec + gloss * cover * 0.7f) * 255f
                var gg = lerp(seaG, landG, cover) + (spec + gloss * cover * 0.7f) * 255f
                var bb = lerp(seaB, landB, cover) + (spec + gloss * cover * 0.7f) * 255f
                // thin atmosphere on the limb
                val limb = 1f - w
                val rim = limb * limb * 0.6f
                rr += (rimR - rr) * rim; gg += (rimG - gg) * rim; bb += (rimB - bb) * rim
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
        /** The shaded bitmap is this many pixels square, scaled up to the screen. */
        private const val N = 216
        private const val SPARKS = 4
        private val SPARK_ANGLE = floatArrayOf(40f, 150f, 215f, 320f)
        private val SPARK_DIST = floatArrayOf(1.12f, 1.1f, 1.14f, 1.12f)
        private val SPARK_SIZE = floatArrayOf(0.13f, 0.09f, 0.11f, 0.08f)
        private const val RAD = 57.29578f
        private const val START_LON = 20f
        private const val IDLE_PITCH = 18f
        private const val IDLE_R = 0.74f
        private const val ZOOM_R = 2.35f
        private const val IDLE_Y = -0.08f
        private const val ZOOM_Y = -0.22f
        // light from the upper left, a little in front
        private const val LX = -0.42f
        private const val LY = 0.5f
        private const val LZ = 0.76f
        // friendly blue sea, minty land
        private val SEA_R = 0x2E.toFloat(); private val SEA_G = 0x9B.toFloat(); private val SEA_B = 0xF2.toFloat()
        private val SHORE_R = 0x7C.toFloat(); private val SHORE_G = 0xD4.toFloat(); private val SHORE_B = 0xFF.toFloat()
        private val LAND_R = 0xB2.toFloat(); private val LAND_G = 0xE8.toFloat(); private val LAND_B = 0x7A.toFloat()
        private val SHADE_R = 0x4A.toFloat(); private val SHADE_G = 0xB4.toFloat(); private val SHADE_B = 0x6A.toFloat()
        private const val RIM = 0xFFCFEFFF.toInt()
        private const val NAVY = 0xFF17407A.toInt()
    }
}
