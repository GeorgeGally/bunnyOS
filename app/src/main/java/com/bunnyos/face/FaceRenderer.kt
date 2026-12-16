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
 * Draws the creature on a pure black page: big, soft eyes (and a tiny mouth and cheeks) as fat
 * moulded cream shapes. Each shape is a signed-distance field; its inside distance becomes a
 * rounded bevel lit from the top left like the compass needle, so the pieces look inflated.
 * Hearts and cheeks are the orange accent.
 */
class FaceRenderer(cells: Int = 300) {
    val scene = FaceScene()

    private val fine = Raster(cells).also { it.aa = it.cell * 1.1f }
    private val n = fine.n
    private val bitmap = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
    private val pixels = IntArray(n * n)
    private val height = FloatArray(n * n)

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val src = Rect(0, 0, n, n)
    private val dst = RectF()
    private var dim = 1f

    /** Render one frame of the face page onto a square canvas of edge `size` pixels. */
    fun draw(
        canvas: Canvas, size: Float, brain: FaceBrain,
        scale: Float = 1f, eyesAt: Float = Float.NaN, eyesAtX: Float = 0f, tiltAdd: Float = 0f, clear: Boolean = true,
    ) {
        // the face page is pure black (no dial): the eyes are the whole screen, and black is free on OLED
        if (clear) canvas.drawColor(Color.BLACK)
        dim += ((if (ClockScene.isNight(brain.hour)) NIGHT_DIM else 1f) - dim) * 0.05f

        scene.compose(fine, brain, scale, eyesAt, eyesAtX, tiltAdd)
        shade()

        paint.alpha = 255
        dst.set(0f, 0f, size, size)
        canvas.drawBitmap(bitmap, src, dst, paint)
    }

    private fun shade() {
        val light = fine.light
        val blush = fine.blush
        val night = fine.night
        val pupil = fine.pupil
        val spark = fine.spark
        val depth = fine.depth
        val cell = fine.cell
        // only the cells this frame or the last one stamped can be lit or need blanking
        val x0 = min(fine.minI, fine.prevMinI)
        val x1 = max(fine.maxI, fine.prevMaxI)
        val y0 = min(fine.minJ, fine.prevMinJ)
        val y1 = max(fine.maxJ, fine.prevMaxJ)
        if (x1 < x0 || y1 < y0) return
        val acc = com.bunnyos.Accent.base
        val accR = (acc shr 16 and 255).toFloat(); val accG = (acc shr 8 and 255).toFloat(); val accB = (acc and 255).toFloat()
        // bevel profile: a quarter circle over BEVEL units from the edge (one cell wider all round, for the slope)
        val hx0 = max(0, x0 - 1); val hx1 = min(n - 1, x1 + 1)
        val hy0 = max(0, y0 - 1); val hy1 = min(n - 1, y1 + 1)
        for (y in hy0..hy1) {
            val row = y * n
            for (i in row + hx0..row + hx1) {
                val t = min(depth[i] / BEVEL, 1f)
                height[i] = sqrt(max(0f, 1f - (1f - t) * (1f - t)))
            }
        }
        val slope = BEVEL * 0.85f / (2f * cell)
        for (y in y0..y1) {
            val row = y * n
            for (x in x0..x1) {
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
                // warm cream moulded eyeballs; orange for cheeks and hearts; a glossy charcoal pupil
                // printed on the dome, with white catchlights
                when {
                    cov == b -> { br = accR; bg = accG; bb = accB }
                    else -> { br = 238f; bg = 230f; bb = 216f }
                }
                val p = pupil[i]; val sp = spark[i]
                val gain = if (cov == b) 120f else 70f
                var r = br + lift * gain
                var g = bg + lift * gain
                var bl = bb + lift * gain * 0.95f
                if (p > 0f) {
                    r += (PUPIL_RGB[0] + lift * 40f - r) * p
                    g += (PUPIL_RGB[1] + lift * 40f - g) * p
                    bl += (PUPIL_RGB[2] + lift * 40f - bl) * p
                }
                r += (255f - r) * sp; g += (255f - g) * sp; bl += (255f - bl) * sp
                r = ((r + spec * 60f) * dim).coerceIn(0f, 255f)
                g = ((g + spec * 60f) * dim).coerceIn(0f, 255f)
                bl = ((bl + spec * 60f) * dim).coerceIn(0f, 255f)
                pixels[i] = Color.argb((cov * 255f).roundToInt(), r.roundToInt(), g.roundToInt(), bl.roundToInt())
            }
        }
        bitmap.setPixels(pixels, y0 * n + x0, n, x0, y0, x1 - x0 + 1, y1 - y0 + 1)
    }

    companion object {
        /** Bevel width in layout units: how far in from the edge the shapes round over. */
        private const val BEVEL = 2.8f

        // light from the top left, as on the compass and clock
        private val L = floatArrayOf(-0.45f, -0.62f, 0.64f).let { v ->
            val m = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]); floatArrayOf(v[0] / m, v[1] / m, v[2] / m)
        }
        private val LX = L[0]; private val LY = L[1]; private val LZ = L[2]
        private val H = floatArrayOf(L[0], L[1], L[2] + 1f).let { v ->
            val m = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]); floatArrayOf(v[0] / m, v[1] / m, v[2] / m)
        }
        private val HX = H[0]; private val HY = H[1]; private val HZ = H[2]

        private val PUPIL_RGB = floatArrayOf(34f, 30f, 28f)

        /** Eyes glow a little softer after bedtime. */
        private const val NIGHT_DIM = 0.72f
    }
}
