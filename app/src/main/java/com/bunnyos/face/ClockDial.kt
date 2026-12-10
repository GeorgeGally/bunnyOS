package com.bunnyos.face

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The analog clock, in the same toy language as the bunnyOS compass: a warm cream moulded
 * dial in a dark rubber housing, chunky rounded ticks, monoline numerals, fat lozenge hands with
 * a lit and a shaded facet, one orange second hand, a cream rivet. The creature's eyes live on
 * the dial (drawn by [FaceRenderer] in ink) and watch the hands.
 *
 * All sizes are in layout units: 60 across the screen.
 */
object ClockPalette {
    const val HOUSING = 0xFF0E0D0C.toInt()
    const val RIB = 0xFF2A2724.toInt()
    const val RIB_LIT = 0xFF423D38.toInt()
    const val DIAL = 0xFFF2ECE1.toInt()
    const val DIAL_LIT = 0xFFFBF8F2.toInt()
    const val DIAL_SHADE = 0xFFDCD3C4.toInt()
    const val INK = 0xFF1E1B19.toInt()
    const val INK_LIT = 0xFF4A443E.toInt()
    const val ORANGE = 0xFFFF5A1F.toInt()
    const val ORANGE_LIT = 0xFFFF8A52.toInt()
    const val LIME = 0xFFC5F23C.toInt()
    const val LED_OFF = 0xFF3A3632.toInt()
    const val AMBIENT = 0xFF8E877E.toInt()
}

/** Hand angles (degrees, clockwise from 12) driven by springs so each tick lands with a bounce. */
class ClockHands {
    private val angle = FloatArray(3)    // hour, minute, second
    private val vel = FloatArray(3)
    private val target = FloatArray(3)
    private var init = false
    val hour get() = angle[0]
    val minute get() = angle[1]
    val second get() = angle[2]
    /** 0..1, flashes when a new minute lands. */
    var minuteFlash = 0f; private set
    private var lastMinute = -1

    /**
     * @param h hours 0..23, m minutes, s seconds (integer: hands tick), sweep 0..1 within the second
     */
    fun update(dt: Float, h: Int, m: Int, s: Int, smoothMinutes: Boolean = false) {
        val tH = ((h % 12) + m / 60f + s / 3600f) * 30f
        val tM = if (smoothMinutes) (m + s / 60f) * 6f else m * 6f
        val tS = s * 6f
        val raw = floatArrayOf(tH, tM, tS)
        for (i in 0 until 3) {
            if (!init) { angle[i] = raw[i]; target[i] = raw[i]; continue }
            // keep targets continuous so 59 -> 0 goes forward, never backwards
            val cur = target[i]
            var t = raw[i]
            val base = cur - ((cur % 360f) + 360f) % 360f
            t += base
            if (t < cur - 180f) t += 360f
            if (t > cur + 180f) t -= 360f
            target[i] = t
        }
        if (init && lastMinute != m) minuteFlash = 1f
        lastMinute = m
        init = true
        val k = floatArrayOf(60f, 520f, 900f)
        val z = floatArrayOf(0.9f, 0.42f, 0.38f)
        var rem = dt
        while (rem > 0f) {
            val step = minOf(rem, 1f / 240f)
            for (i in 0 until 3) {
                val c = 2f * z[i] * sqrt(k[i])
                vel[i] += (k[i] * (target[i] - angle[i]) - c * vel[i]) * step
                angle[i] += vel[i] * step
            }
            rem -= step
        }
        minuteFlash = (minuteFlash - dt * 1.4f).coerceAtLeast(0f)
    }

    /** Jump straight to a time (for stills and the first frame). */
    fun snap(h: Int, m: Int, s: Int) {
        init = false
        update(0f, h, m, s)
    }
}

class ClockDial {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val oval = RectF()
    private var shaderSize = -1f
    private var dialShader: Shader? = null
    private var rimShader: Shader? = null
    private var blur: BlurMaskFilter? = null

    private fun ensureShaders(size: Float) {
        if (shaderSize == size) return
        shaderSize = size
        val u = size / 60f
        val c = size / 2f
        dialShader = RadialGradient(
            c - 9f * u, c - 11f * u, 38f * u,
            intArrayOf(ClockPalette.DIAL_LIT, ClockPalette.DIAL, ClockPalette.DIAL_SHADE),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
        )
        rimShader = RadialGradient(
            c, c, 26.6f * u,
            intArrayOf(0x00000000, 0x00000000, 0x2A1E1B19, 0x661E1B19),
            floatArrayOf(0f, 0.86f, 0.96f, 1f), Shader.TileMode.CLAMP
        )
        blur = BlurMaskFilter(1.1f * u, BlurMaskFilter.Blur.NORMAL)
    }

    /** Housing, dial plate, ticks and numerals. `alpha` 0..1 fades it in; `night` 0..1 dims it. */
    fun drawDial(canvas: Canvas, size: Float, alpha: Float, night: Float, ledOn: Float) {
        if (alpha <= 0.003f) return
        ensureShaders(size)
        val u = size / 60f
        val c = size / 2f
        val a = (alpha * 255).toInt().coerceIn(0, 255)

        // housing with knurled rubber ribs
        fill.shader = null
        fill.color = ClockPalette.HOUSING; fill.alpha = a
        canvas.drawCircle(c, c, 30f * u, fill)
        stroke.shader = null
        stroke.strokeWidth = 0.75f * u
        for (i in 0 until 90) {
            val ang = i * (2 * PI / 90).toFloat()
            val lit = (0.5f + 0.5f * cos(ang + 2.3f)).let { it * it }
            stroke.color = lerpColor(ClockPalette.RIB, ClockPalette.RIB_LIT, lit); stroke.alpha = a
            val sx = sin(ang); val sy = -cos(ang)
            canvas.drawLine(c + sx * 27.7f * u, c + sy * 27.7f * u, c + sx * 29.0f * u, c + sy * 29.0f * u, stroke)
        }
        // the single LED at twelve o'clock
        fill.color = lerpColor(ClockPalette.LED_OFF, ClockPalette.LIME, ledOn); fill.alpha = a
        oval.set(c - 0.55f * u, c - 29.35f * u, c + 0.55f * u, c - 27.45f * u)
        canvas.drawRoundRect(oval, 0.55f * u, 0.55f * u, fill)

        // dial plate: light from the top left, a soft shadow at the rim
        fill.shader = dialShader; fill.alpha = a
        canvas.drawCircle(c, c, 26.6f * u, fill)
        fill.shader = rimShader; fill.alpha = a
        canvas.drawCircle(c, c, 26.6f * u, fill)
        fill.shader = null

        // minute dots
        fill.color = ClockPalette.INK
        for (i in 0 until 60) {
            if (i % 5 == 0) continue
            val ang = i * (2 * PI / 60).toFloat()
            fill.alpha = (a * 0.42f).toInt()
            canvas.drawCircle(c + sin(ang) * 24.4f * u, c - cos(ang) * 24.4f * u, 0.3f * u, fill)
        }
        // hour bars
        stroke.color = ClockPalette.INK; stroke.alpha = a
        stroke.strokeWidth = 1.2f * u
        for (hr in 1..11) {
            if (hr % 3 == 0) continue
            val ang = hr * (PI / 6).toFloat()
            val sx = sin(ang); val sy = -cos(ang)
            canvas.drawLine(c + sx * 20.6f * u, c + sy * 20.6f * u, c + sx * 23.2f * u, c + sy * 23.2f * u, stroke)
        }
        // numerals 12 3 6 9 in the compass's monoline family; twelve is orange like the compass N
        numeral(canvas, "12", c, c - 19.6f * u, u, ClockPalette.ORANGE, a)
        numeral(canvas, "3", c + 20.0f * u, c, u, ClockPalette.INK, a)
        numeral(canvas, "6", c, c + 19.8f * u, u, ClockPalette.INK, a)
        numeral(canvas, "9", c - 20.0f * u, c, u, ClockPalette.INK, a)
        // twelve's marker dot
        fill.color = ClockPalette.ORANGE; fill.alpha = a
        canvas.drawCircle(c, c - 24.4f * u, 0.62f * u, fill)

        if (night > 0.01f) {
            fill.color = Color.BLACK; fill.alpha = (a * 0.30f * night).toInt()
            canvas.drawCircle(c, c, 26.6f * u, fill)
        }
    }

    private fun numeral(canvas: Canvas, text: String, cx: Float, cy: Float, u: Float, color: Int, a: Int) {
        val h = 5.0f * u
        Glyphs.path(path, text, cx, cy, h, 1.45f)
        stroke.color = color; stroke.alpha = a
        stroke.strokeWidth = 1.05f * u
        canvas.drawPath(path, stroke)
    }

    /** Hands, shadows, second hand and rivet. */
    fun drawHands(canvas: Canvas, size: Float, hands: ClockHands, alpha: Float, showSeconds: Boolean) {
        if (alpha <= 0.003f) return
        ensureShaders(size)
        val u = size / 60f
        val c = size / 2f
        val a = (alpha * 255).toInt().coerceIn(0, 255)

        // shadows first, offset down and right as if lit from the top left
        shadow.maskFilter = blur
        shadow.color = Color.BLACK
        shadow.alpha = (a * 0.28f).toInt()
        canvas.save(); canvas.translate(0.45f * u, 0.9f * u)
        lozenge(hands.hour, 12.0f, 2.4f, 2.7f, c, u); canvas.drawPath(path, shadow)
        lozenge(hands.minute, 18.6f, 2.0f, 2.9f, c, u); canvas.drawPath(path, shadow)
        canvas.restore()

        drawLozenge(canvas, hands.hour, 12.0f, 2.4f, 2.7f, c, u, a)
        drawLozenge(canvas, hands.minute, 18.6f, 2.0f, 2.9f, c, u, a)

        // rivet
        fill.shader = null
        fill.color = Color.BLACK; fill.alpha = (a * 0.25f).toInt()
        canvas.drawCircle(c + 0.25f * u, c + 0.45f * u, 2.1f * u, fill)
        fill.color = ClockPalette.DIAL_LIT; fill.alpha = a
        canvas.drawCircle(c, c, 2.0f * u, fill)
        fill.color = ClockPalette.DIAL_SHADE; fill.alpha = a
        stroke.color = ClockPalette.DIAL_SHADE; stroke.alpha = a; stroke.strokeWidth = 0.3f * u
        canvas.drawCircle(c, c, 1.85f * u, stroke)

        if (showSeconds) {
            val ang = Math.toRadians(hands.second.toDouble()).toFloat()
            val sx = sin(ang); val sy = -cos(ang)
            shadow.alpha = (a * 0.22f).toInt()
            stroke.maskFilter = null
            canvas.save(); canvas.translate(0.35f * u, 0.7f * u)
            stroke.color = Color.BLACK; stroke.alpha = (a * 0.18f).toInt(); stroke.strokeWidth = 0.55f * u
            canvas.drawLine(c - sx * 4.5f * u, c - sy * 4.5f * u, c + sx * 21.5f * u, c + sy * 21.5f * u, stroke)
            canvas.restore()
            stroke.color = ClockPalette.ORANGE; stroke.alpha = a; stroke.strokeWidth = 0.55f * u
            canvas.drawLine(c - sx * 4.5f * u, c - sy * 4.5f * u, c + sx * 21.5f * u, c + sy * 21.5f * u, stroke)
            fill.color = ClockPalette.ORANGE; fill.alpha = a
            canvas.drawCircle(c - sx * 4.2f * u, c - sy * 4.2f * u, 1.0f * u, fill)
            canvas.drawCircle(c, c, 1.05f * u, fill)
            fill.color = ClockPalette.ORANGE_LIT; fill.alpha = a
            canvas.drawCircle(c - 0.25f * u, c - 0.25f * u, 0.45f * u, fill)
        } else {
            fill.color = ClockPalette.INK; fill.alpha = a
            canvas.drawCircle(c, c, 0.5f * u, fill)
        }
    }

    /** Lozenge hand along `deg`, `len` long, `w` wide at `peak` units from the pivot, short tail. */
    private fun lozenge(deg: Float, len: Float, w: Float, peak: Float, c: Float, u: Float, half: Int = 0) {
        val ang = Math.toRadians(deg.toDouble()).toFloat()
        val dx = sin(ang); val dy = -cos(ang)
        val px = -dy; val py = dx
        val tail = 2.4f
        path.reset()
        val tipX = c + dx * len * u; val tipY = c + dy * len * u
        val tailX = c - dx * tail * u; val tailY = c - dy * tail * u
        val lx = c + dx * peak * u + px * w * u; val ly = c + dy * peak * u + py * w * u
        val rx = c + dx * peak * u - px * w * u; val ry = c + dy * peak * u - py * w * u
        when (half) {
            0 -> { path.moveTo(tailX, tailY); path.lineTo(lx, ly); path.lineTo(tipX, tipY); path.lineTo(rx, ry); path.close() }
            1 -> { path.moveTo(tailX, tailY); path.lineTo(lx, ly); path.lineTo(tipX, tipY); path.close() }
            else -> { path.moveTo(tailX, tailY); path.lineTo(rx, ry); path.lineTo(tipX, tipY); path.close() }
        }
    }

    private fun drawLozenge(canvas: Canvas, deg: Float, len: Float, w: Float, peak: Float, c: Float, u: Float, a: Int) {
        // light falls from the top left: the facet facing it is lit
        val ang = Math.toRadians(deg.toDouble())
        val litLeft = cos(ang + PI / 4) > 0
        fill.shader = null
        stroke.strokeWidth = 0.5f * u
        lozenge(deg, len, w, peak, c, u, 1)
        fill.color = if (litLeft) ClockPalette.INK_LIT else ClockPalette.INK; fill.alpha = a
        canvas.drawPath(path, fill)
        stroke.color = fill.color; stroke.alpha = a; canvas.drawPath(path, stroke)
        lozenge(deg, len, w, peak, c, u, 2)
        fill.color = if (litLeft) ClockPalette.INK else ClockPalette.INK_LIT; fill.alpha = a
        canvas.drawPath(path, fill)
        stroke.color = fill.color; stroke.alpha = a; canvas.drawPath(path, stroke)
    }

    /**
     * Ambient: no dial plate, no fills. Twelve faint marks, outlined hands, resting eyes.
     * Few lit pixels; the caller shifts the canvas a little every minute against burn-in.
     */
    fun drawAmbient(canvas: Canvas, size: Float, hours: Int, minutes: Int) {
        val u = size / 60f
        val c = size / 2f
        canvas.drawColor(Color.BLACK)
        fill.shader = null; stroke.shader = null; stroke.maskFilter = null
        fill.color = ClockPalette.AMBIENT
        for (hr in 0 until 12) {
            val ang = hr * (PI / 6).toFloat()
            val r = if (hr % 3 == 0) 0.62f else 0.38f
            fill.alpha = if (hr == 0) 255 else 200
            canvas.drawCircle(c + sin(ang) * 23.4f * u, c - cos(ang) * 23.4f * u, r * u, fill)
        }
        // resting eyes, closed, above the pivot
        stroke.color = ClockPalette.AMBIENT; stroke.alpha = 220; stroke.strokeWidth = 0.6f * u
        for (side in intArrayOf(-1, 1)) {
            val ex = c + side * 4.1f * u
            val ey = c - 9.6f * u
            oval.set(ex - 2.6f * u, ey - 3.6f * u, ex + 2.6f * u, ey + 1.0f * u)
            canvas.drawArc(oval, 25f, 130f, false, stroke)
        }
        val hDeg = ((hours % 12) + minutes / 60f) * 30f
        val mDeg = minutes * 6f
        stroke.alpha = 255; stroke.strokeWidth = 0.42f * u
        lozenge(hDeg, 12.0f, 2.4f, 2.7f, c, u); canvas.drawPath(path, stroke)
        lozenge(mDeg, 18.6f, 2.0f, 2.9f, c, u); canvas.drawPath(path, stroke)
        canvas.drawCircle(c, c, 1.4f * u, stroke)
    }

    companion object {
        fun lerpColor(a: Int, b: Int, t: Float): Int {
            val tt = t.coerceIn(0f, 1f)
            return Color.argb(
                (Color.alpha(a) + (Color.alpha(b) - Color.alpha(a)) * tt).toInt(),
                (Color.red(a) + (Color.red(b) - Color.red(a)) * tt).toInt(),
                (Color.green(a) + (Color.green(b) - Color.green(a)) * tt).toInt(),
                (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * tt).toInt(),
            )
        }
    }
}

@Suppress("unused")
private fun unusedGradient() = LinearGradient(0f, 0f, 1f, 1f, 0, 0, Shader.TileMode.CLAMP)
