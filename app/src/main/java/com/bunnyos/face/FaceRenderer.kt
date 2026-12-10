package com.bunnyos.face

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Draws the creature onto any Android canvas (Compose, watch face, offline reel).
 * The scene is stamped into a fine coverage field (300 cells across, anti-aliased from the
 * signed distances) and drawn as flat light on black.
 */
class FaceRenderer {
    val scene = FaceScene()

    private val fine = Raster(300).also { it.aa = it.cell * 1.1f }
    private val bitmap = Bitmap.createBitmap(fine.n, fine.n, Bitmap.Config.ARGB_8888)
    private val pixels = IntArray(fine.n * fine.n)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val src = Rect(0, 0, fine.n, fine.n)
    private val dst = RectF()

    /** Fraction of the screen's pixels lit in the last frame (for the ambient budget). */
    var litFraction = 0f; private set

    /**
     * Render one frame. `size` is the square canvas edge in pixels.
     * `driftX/driftY` shift the whole composition (layout units, 60 across) for burn-in protection.
     */
    fun draw(
        canvas: Canvas, size: Float, brain: FaceBrain, timeText: String,
        ambient: Boolean = false, driftX: Float = 0f, driftY: Float = 0f, colonAlpha: Float = 1f
    ) {
        canvas.drawColor(Color.BLACK)
        scene.compose(fine, brain, timeText, ambient, colonAlpha)
        val n = fine.n
        val light = fine.light
        val blush = fine.blush
        val night = fine.night
        var lit = 0
        for (i in 0 until n * n) {
            val c = mixColor(light[i], blush[i], night[i])
            pixels[i] = c
            if (c != 0) lit++
        }
        litFraction = lit / (n * n * 0.785f)
        bitmap.setPixels(pixels, 0, n, 0, 0, n, n)
        val pitch = size / 60f
        dst.set(driftX * pitch, driftY * pitch, size + driftX * pitch, size + driftY * pitch)
        canvas.drawBitmap(bitmap, src, dst, paint)
    }

    companion object {
        private fun mixColor(l: Float, b: Float, n: Float): Int {
            val m = max(l, max(b, n))
            if (m <= 0.004f) return 0
            val sum = l + b + n
            val r = (l * 255f + b * 255f + n * 174f) / sum
            val g = (l * 246f + b * 141f + n * 184f) / sum
            val bl = (l * 234f + b * 181f + n * 255f) / sum
            val a = (m * 255f).roundToInt().coerceIn(0, 255)
            return Color.argb(a, r.roundToInt(), g.roundToInt(), bl.roundToInt())
        }
    }
}
