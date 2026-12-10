package com.bunnyos.face

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Draws the creature in the compass and clock's toy language: the same cream dial in its dark
 * rubber bezel, with the eyes (and brows, mouth, props) as fat moulded charcoal shapes. Each shape
 * is a signed-distance field; its inside distance becomes a rounded bevel that is lit from the top
 * left like the compass needle, so the pieces look inflated, with a soft shadow cast on the dial.
 * Hearts and cheeks are the orange accent.
 */
class FaceRenderer {
    val scene = FaceScene()
    private val dial = ClockDial()

    private val fine = Raster(300).also { it.aa = it.cell * 1.1f }
    private val n = fine.n
    private val bitmap = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
    private val pixels = IntArray(n * n)
    private val height = FloatArray(n * n)

    private val shadowN = 75
    private val shadowBitmap = Bitmap.createBitmap(shadowN, shadowN, Bitmap.Config.ARGB_8888)
    private val shadowPixels = IntArray(shadowN * shadowN)

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val src = Rect(0, 0, n, n)
    private val shadowSrc = Rect(0, 0, shadowN, shadowN)
    private val dst = RectF()
    private var led = 0f

    /** Render one frame of the face page onto a square canvas of edge `size` pixels. */
    fun draw(canvas: Canvas, size: Float, brain: FaceBrain) {
        val happy = brain.expression in CHEERFUL
        led += ((if (happy) 1f else 0f) - led) * 0.12f
        dial.drawDial(canvas, size, analog = 0f, night = if (ClockScene.isNight(brain.hour)) 1f else 0f, led = led)

        scene.compose(fine, brain)
        shade()

        val u = size / 60f
        // soft cast shadow on the dial, offset like the compass needle's
        dst.set(0.6f * u, 1.0f * u, size + 0.6f * u, size + 1.0f * u)
        paint.alpha = 255
        canvas.drawBitmap(shadowBitmap, shadowSrc, dst, paint)
        dst.set(0f, 0f, size, size)
        canvas.drawBitmap(bitmap, src, dst, paint)
    }

    private fun shade() {
        val light = fine.light
        val blush = fine.blush
        val night = fine.night
        val depth = fine.depth
        val cell = fine.cell
        // bevel profile: a quarter circle over BEVEL units from the edge
        for (i in 0 until n * n) {
            val t = min(depth[i] / BEVEL, 1f)
            height[i] = sqrt(max(0f, 1f - (1f - t) * (1f - t)))
        }
        val slope = BEVEL * 0.85f / (2f * cell)
        for (y in 0 until n) {
            val row = y * n
            for (x in 0 until n) {
                val i = row + x
                val l = light[i]; val b = blush[i]; val ni = night[i]
                val cov = max(l, max(b, ni))
                if (cov <= 0.004f) { pixels[i] = 0; continue }
                val hx = height[if (x < n - 1) i + 1 else i] - height[if (x > 0) i - 1 else i]
                val hy = height[if (y < n - 1) i + n else i] - height[if (y > 0) i - n else i]
                var nx = -hx * slope
                var ny = -hy * slope
                var nz = 1f
                val inv = 1f / sqrt(nx * nx + ny * ny + nz * nz)
                nx *= inv; ny *= inv; nz *= inv
                val diffuse = nx * LX + ny * LY + nz * LZ
                val spec = max(0f, nx * HX + ny * HY + nz * HZ).pow(28f)
                val lift = (diffuse - LZ) * 1.35f
                val br: Float; val bg: Float; val bb: Float
                when {
                    cov == l -> { br = 34f; bg = 31f; bb = 28f }
                    cov == b -> { br = 255f; bg = 96f; bb = 38f }
                    else -> { br = 92f; bg = 86f; bb = 80f }
                }
                val gain = if (cov == b) 120f else 80f
                val r = (br + lift * gain + spec * 150f).coerceIn(0f, 255f)
                val g = (bg + lift * gain + spec * 146f).coerceIn(0f, 255f)
                val bl = (bb + lift * gain * 0.95f + spec * 140f).coerceIn(0f, 255f)
                pixels[i] = Color.argb((cov * 255f).roundToInt(), r.roundToInt(), g.roundToInt(), bl.roundToInt())
            }
        }
        bitmap.setPixels(pixels, 0, n, 0, 0, n, n)

        // shadow: coverage box-filtered down 4×, drawn stretched for softness
        val f = n / shadowN
        for (sy in 0 until shadowN) for (sx in 0 until shadowN) {
            var acc = 0f
            for (yy in 0 until f) {
                val row = (sy * f + yy) * n + sx * f
                for (xx in 0 until f) {
                    val k = row + xx
                    acc += max(light[k], max(blush[k], night[k]))
                }
            }
            val a = (acc / (f * f) * 0.3f * 255f).roundToInt().coerceIn(0, 255)
            shadowPixels[sy * shadowN + sx] = Color.argb(a, 0, 0, 0)
        }
        shadowBitmap.setPixels(shadowPixels, 0, shadowN, 0, 0, shadowN, shadowN)
    }

    companion object {
        /** Bevel width in layout units: how far in from the edge the shapes round over. */
        private const val BEVEL = 2.2f

        // light from the top left, as on the compass and clock
        private val L = floatArrayOf(-0.45f, -0.62f, 0.64f).let { v ->
            val m = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]); floatArrayOf(v[0] / m, v[1] / m, v[2] / m)
        }
        private val LX = L[0]; private val LY = L[1]; private val LZ = L[2]
        private val H = floatArrayOf(L[0], L[1], L[2] + 1f).let { v ->
            val m = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]); floatArrayOf(v[0] / m, v[1] / m, v[2] / m)
        }
        private val HX = H[0]; private val HY = H[1]; private val HZ = H[2]

        private val CHEERFUL = setOf(Expression.HAPPY, Expression.LAUGH, Expression.LOVE, Expression.EXCITED, Expression.WINK)
    }
}
