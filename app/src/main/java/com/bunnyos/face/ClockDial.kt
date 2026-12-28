package com.bunnyos.face

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.CornerPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import com.bunnyos.Candy
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The clock, built from the same moulded-toy parts as the bunnyOS compass (see
 * docs/design/compass-art-direction.md): a warm cream convex dial running full-bleed to the
 * edge of the round screen, chunky rounded ticks, monoline numerals, lozenge hands with a lit
 * and a shaded facet and a cream rivet. All proportions are fractions of the radius.
 */
object ClockPalette {
    const val DIAL = 0xFFF2ECE1.toInt()
    const val DIAL_LIT = 0xFFFBF8F2.toInt()
    const val DIAL_SHADE = 0xFFDCD3C4.toInt()
    const val INK = 0xFF1E1B19.toInt()
    const val INK_LIT = 0xFF4A443E.toInt()
    /** The user's accent colour (orange by default); see [com.bunnyos.Accent]. */
    val ORANGE: Int get() = com.bunnyos.Accent.base
    val ORANGE_LIT: Int get() = com.bunnyos.Accent.lit
    val ORANGE_SHADE: Int get() = com.bunnyos.Accent.shade
    const val AMBIENT = 0xFF8E877E.toInt()

    private var onDial = 0 to 0
    /** The accent for a thin mark on the cream dial, darkened where it would not be seen; the same as on the watch. */
    val ON_DIAL: Int get() {
        val base = com.bunnyos.Accent.base
        if (onDial.first != base) onDial = base to com.bunnyos.faces.FaceContrast.onDial(base)
        return onDial.second
    }
}

/** Hand angles (degrees clockwise from 12) on springs, so every tick lands with a little bounce. */
class ClockHands {
    private val angle = FloatArray(3)    // hour, minute, second
    private val vel = FloatArray(3)
    private val target = FloatArray(3)
    private var init = false
    val hour get() = angle[0]
    val minute get() = angle[1]
    val second get() = angle[2]
    /** 1 when a new minute lands, fading to 0. */
    private val raw = FloatArray(3)
    private val k = floatArrayOf(60f, 420f, 900f)
    private val z = floatArrayOf(0.9f, 0.4f, 0.36f)

    /** `smooth` makes minutes and hours glide (used when time is fast-forwarded). */
    fun update(dt: Float, h: Int, m: Int, s: Int, smooth: Float = 0f) {
        raw[0] = ((h % 12) + m / 60f + s / 3600f) * 30f
        raw[1] = (m + smooth) * 6f
        raw[2] = s * 6f
        for (i in 0 until 3) {
            if (!init) { angle[i] = raw[i]; target[i] = raw[i]; vel[i] = 0f; continue }
            val cur = target[i]
            var t = raw[i] + (cur - ((cur % 360f) + 360f) % 360f)
            if (t < cur - 180f) t += 360f
            if (t > cur + 180f) t -= 360f
            target[i] = t
        }
        init = true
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
    }

    fun snap(h: Int, m: Int, s: Int) { init = false; update(0f, h, m, s) }
}

class ClockDial {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadowStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val handPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val half = Path()
    private val oval = RectF()
    /** Colon centres from [Glyphs.path]: up to two colons, so "12:25:35" works. */
    private val colon = FloatArray(6) { Float.NaN }

    private var cachedSize = -1f
    private var plateShader: Shader? = null
    private var rimShader: Shader? = null
    private var rivetShader: Shader? = null
    private var blur: BlurMaskFilter? = null
    private var softBlur: BlurMaskFilter? = null
    private var corner: CornerPathEffect? = null

    private fun ensure(size: Float) {
        if (cachedSize == size) return
        cachedSize = size
        val r = size / 2f
        val c = size / 2f
        val plate = r
        plateShader = RadialGradient(c - r * 0.32f, c - r * 0.42f, r * 1.45f,
            intArrayOf(ClockPalette.DIAL_LIT, ClockPalette.DIAL, ClockPalette.DIAL_SHADE), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        rimShader = RadialGradient(c, c, plate, intArrayOf(0x00000000, 0x00000000, 0x331E1B19), floatArrayOf(0f, 0.88f, 1f), Shader.TileMode.CLAMP)
        val hub = r * 0.1f
        rivetShader = RadialGradient(c - hub * 0.4f, c - hub * 0.5f, hub * 1.6f, ClockPalette.DIAL_LIT, ClockPalette.DIAL_SHADE, Shader.TileMode.CLAMP)
        blur = BlurMaskFilter(r * 0.035f, BlurMaskFilter.Blur.NORMAL)
        softBlur = BlurMaskFilter(r * 0.018f, BlurMaskFilter.Blur.NORMAL)
        corner = CornerPathEffect(r * 0.05f)
    }

    private fun polarX(c: Float, radius: Float, deg: Float) = c + radius * sin(Math.toRadians(deg.toDouble())).toFloat()
    private fun polarY(c: Float, radius: Float, deg: Float) = c - radius * cos(Math.toRadians(deg.toDouble())).toFloat()

    /**
     * The cream plate, full-bleed to the edge of the round screen, then the analog card (ticks,
     * numerals) faded by `analog`. No bezel band: rings and gauges sit on the cream just inside
     * the edge.
     */
    /**
     * The dial: the moulded cream plate, or with [solid] a flat fill of that colour (transparent leaves the canvas as it
     * is), and the marks in [marks].
     */
    fun drawDial(canvas: Canvas, size: Float, analog: Float, night: Float, solid: Int? = ground, marks: Int = if (ground != null) write else ClockPalette.INK) {
        ensure(size)
        val r = size / 2f
        val c = size / 2f
        val plate = r
        fill.maskFilter = null; stroke.maskFilter = null

        if (solid != null) {
            if (Color.alpha(solid) > 0) canvas.drawColor(solid)
        } else {
            canvas.drawColor(Color.BLACK)
            fill.shader = plateShader
            canvas.drawCircle(c, c, plate, fill)
            fill.shader = rimShader
            canvas.drawCircle(c, c, plate, fill)
            fill.shader = null
            // a soft gloss on the top-left shoulder of the dome
            stroke.color = Color.WHITE; stroke.alpha = 150; stroke.strokeWidth = r * 0.012f
            val gi = plate - r * 0.035f
            oval.set(c - gi, c - gi, c + gi, c + gi)
            canvas.drawArc(oval, 198f, 56f, false, stroke)
            stroke.alpha = 255
        }
        markInk = marks

        val a = (analog.coerceIn(0f, 1f) * 255).toInt()
        if (a > 2) {
            stroke.color = markInk; stroke.alpha = a; stroke.strokeWidth = r * 0.038f
            for (i in 0 until 12) {
                if (i % 3 == 0) continue
                val deg = i * 30f
                canvas.drawLine(polarX(c, r * 0.64f, deg), polarY(c, r * 0.64f, deg), polarX(c, r * 0.745f, deg), polarY(c, r * 0.745f, deg), stroke)
            }
            stroke.strokeWidth = r * 0.044f
            val h = r * 0.155f
            numeral(canvas, "12", c, polarY(c, r * 0.69f, 0f), h, a)
            numeral(canvas, "3", polarX(c, r * 0.69f, 90f), c, h, a)
            numeral(canvas, "6", c, polarY(c, r * 0.69f, 180f), h, a)
            numeral(canvas, "9", polarX(c, r * 0.69f, 270f), c, h, a)
            stroke.alpha = 255
        }

        if (night > 0.01f) {
            // bedtime: the plate cools and dims a little, like a lamp turned down
            fill.color = 0xFF2A2440.toInt(); fill.alpha = (255 * 0.16f * night).toInt()
            canvas.drawCircle(c, c, plate, fill)
            fill.alpha = 255
        }
    }

    private var markInk = ClockPalette.INK
    private val HAND_CHALK_SHADE = 0xFFDCD6CE.toInt()

    /** The second hand and its dot; by default the system colour as it shows on the cream plate. */
    var secondColour: Int? = null

    /**
     * Set to a screen's system colour to draw on that colour itself: the dial is a flat fill of it, the trail, beads,
     * main buttons and coloured numerals wear the Friend's candy, and writing is in the colour's ink. Null: the cream dial.
     */
    var ground: Int? = null
    private var candyFor = 0
    private var candyTints: com.bunnyos.AccentTints? = null
    private fun candy(): com.bunnyos.AccentTints? {
        val g = ground ?: return null
        if (candyFor != g || candyTints == null) { candyFor = g; candyTints = com.bunnyos.Accent.tints(Candy.behind(g)) }
        return candyTints
    }
    private val figure get() = candy()?.base ?: ClockPalette.ORANGE
    private val figureLit get() = candy()?.lit ?: ClockPalette.ORANGE_LIT
    private val figureShade get() = candy()?.shade ?: ClockPalette.ORANGE_SHADE
    private val onFigure get() = candy()?.let { Candy.ink(it.base) } ?: com.bunnyos.Accent.onBase
    /** Whether the Friend's candy stands out enough on the ground to carry numerals. */
    private val candyReads get() = ground.let { g -> g == null || com.bunnyos.faces.FaceContrast.contrast(candy()!!.base, g) >= 2.0 }
    private val onDark get() = ground?.let { com.bunnyos.faces.FaceContrast.isDark(it) } == true
    /** Writing in ink, or on a dark system colour in white. */
    private val write get() = if (onDark) 0xFFF6F3EE.toInt() else ClockPalette.INK
    private val writeLit get() = if (onDark) Color.WHITE else ClockPalette.INK_LIT
    private val secondInk get() = secondColour ?: ClockPalette.ON_DIAL

    private fun numeral(canvas: Canvas, text: String, cx: Float, cy: Float, h: Float, a: Int) {
        Glyphs.path(path, text, cx, cy, h, 3.6f)
        stroke.color = markInk; stroke.alpha = a
        canvas.drawPath(path, stroke)
    }

    /** Hour and minute lozenges with cast shadows, the orange second hand and the rivet. */
    fun drawHands(canvas: Canvas, size: Float, hands: ClockHands, alpha: Float, seconds: Boolean) {
        drawHandParts(canvas, size, hands.hour, hands.minute, hands.second, alpha,
            if (seconds) PART_ALL else PART_ALL and (PART_SECOND or PART_SECOND_SHADOW).inv())
    }

    /**
     * Draw any subset of the hand assembly. `shadowOffset` = false draws shadows under the hand
     * itself, for exporting them as separate watch-face layers that the face offsets.
     */
    fun drawHandParts(
        canvas: Canvas, size: Float, hourDeg: Float, minuteDeg: Float, secondDeg: Float,
        alpha: Float, parts: Int, shadowOffset: Boolean = true,
    ) {
        val a = (alpha.coerceIn(0f, 1f) * 255).toInt()
        if (a < 3) return
        ensure(size)
        val r = size / 2f
        val c = size / 2f

        handPath(path, hourDeg, r * 0.38f, r * 0.1f, r * 0.078f, c)
        val hourPath = Path(path)
        handPath(path, minuteDeg, r * 0.6f, r * 0.12f, r * 0.064f, c)
        val minutePath = Path(path)

        if ((parts and (PART_HOUR_SHADOW or PART_MINUTE_SHADOW)) != 0) {
            shadow.maskFilter = blur; shadow.color = Color.BLACK; shadow.alpha = (a * 0.26f).toInt()
            shadow.pathEffect = corner
            canvas.save(); if (shadowOffset) canvas.translate(r * 0.02f, r * 0.034f)
            if ((parts and PART_HOUR_SHADOW) != 0) { canvas.drawPath(hourPath, shadow); canvas.drawCircle(c, c, r * 0.1f, shadow) }
            if ((parts and PART_MINUTE_SHADOW) != 0) canvas.drawPath(minutePath, shadow)
            canvas.restore()
            shadow.pathEffect = null
        }
        if ((parts and PART_HOUR) != 0) facets(canvas, hourPath, hourDeg, c, r, a)
        if ((parts and PART_MINUTE) != 0) facets(canvas, minutePath, minuteDeg, c, r, a)

        val deg = secondDeg
        if ((parts and PART_SECOND_SHADOW) != 0) {
            shadowStroke.maskFilter = softBlur; shadowStroke.color = Color.BLACK; shadowStroke.alpha = (a * 0.22f).toInt()
            shadowStroke.strokeWidth = r * 0.02f
            canvas.save(); if (shadowOffset) canvas.translate(r * 0.014f, r * 0.026f)
            canvas.drawLine(polarX(c, -r * 0.16f, deg), polarY(c, -r * 0.16f, deg), polarX(c, r * 0.74f, deg), polarY(c, r * 0.74f, deg), shadowStroke)
            canvas.restore()
        }
        if ((parts and PART_SECOND) != 0) {
            stroke.color = secondInk; stroke.alpha = a; stroke.strokeWidth = r * 0.02f
            canvas.drawLine(polarX(c, -r * 0.16f, deg), polarY(c, -r * 0.16f, deg), polarX(c, r * 0.74f, deg), polarY(c, r * 0.74f, deg), stroke)
            fill.color = secondInk; fill.alpha = a
            canvas.drawCircle(polarX(c, -r * 0.15f, deg), polarY(c, -r * 0.15f, deg), r * 0.034f, fill)
        }
        if ((parts and PART_RIVET) != 0) {
            fill.color = Color.BLACK; fill.alpha = (a * 0.25f).toInt(); fill.maskFilter = softBlur
            canvas.drawCircle(c + r * 0.012f, c + r * 0.024f, r * 0.1f, fill)
            fill.maskFilter = null
            fill.shader = rivetShader; fill.alpha = a
            canvas.drawCircle(c, c, r * 0.1f, fill)
            fill.shader = null
            stroke.color = ClockPalette.INK; stroke.alpha = (a * 0.18f).toInt(); stroke.strokeWidth = r * 0.008f
            canvas.drawCircle(c, c, r * 0.1f, stroke)
            fill.color = if ((parts and PART_SECOND) != 0 || parts == PART_RIVET) secondInk else ClockPalette.INK; fill.alpha = a
            canvas.drawCircle(c, c, r * 0.024f, fill)
        }
        stroke.alpha = 255; fill.alpha = 255
    }

    /** Elongated diamond: tip at `len`, tail at `tail`, widest (`w`) just past the pivot. */
    private fun handPath(out: Path, deg: Float, len: Float, tail: Float, w: Float, c: Float) {
        val rad = Math.toRadians(deg.toDouble())
        val dx = sin(rad).toFloat(); val dy = -cos(rad).toFloat()
        val px = -dy; val py = dx
        val peak = w * 0.9f
        out.reset()
        out.moveTo(c + dx * len, c + dy * len)
        out.lineTo(c + dx * peak + px * w, c + dy * peak + py * w)
        out.lineTo(c - dx * tail, c - dy * tail)
        out.lineTo(c + dx * peak - px * w, c + dy * peak - py * w)
        out.close()
    }

    private fun facets(canvas: Canvas, p: Path, deg: Float, c: Float, r: Float, a: Int) {
        val theta = Math.toRadians(deg.toDouble())
        val leftLight = ((0.6 * cos(theta) + 0.8 * sin(theta) + 1.0) / 2.0).toFloat()
        handPaint.pathEffect = corner
        handPaint.shader = null
        val rad = Math.toRadians(deg.toDouble())
        val dx = sin(rad).toFloat(); val dy = -cos(rad).toFloat()
        for (side in 0..1) {
            canvas.save()
            half.reset()
            val s = if (side == 0) 1f else -1f
            // half-plane on one side of the hand's axis
            val px = -dy * s; val py = dx * s
            half.moveTo(c - dx * r, c - dy * r)
            half.lineTo(c + dx * r, c + dy * r)
            half.lineTo(c + dx * r + px * r, c + dy * r + py * r)
            half.lineTo(c - dx * r + px * r, c - dy * r + py * r)
            half.close()
            canvas.clipPath(half)
            val light = if (side == 0) 1f - leftLight else leftLight
            // on a dark system colour the hands are chalk-white, like the writing
            handPaint.color = if (onDark) lerpColor(HAND_CHALK_SHADE, Color.WHITE, light) else lerpColor(ClockPalette.INK, ClockPalette.INK_LIT, light)
            handPaint.alpha = a
            canvas.drawPath(p, handPaint)
            canvas.restore()
        }
    }

    /** Fat numerals in ink, or orange. */
    private fun puffy(canvas: Canvas, c: Float, cy: Float, r: Float, a: Int, colonGlow: Float, s: Float = 1f, orange: Boolean = false, vertical: Boolean = false) {
        val h = r * DIGIT_H * s
        val sw = r * 0.1f * s
        // cast shadow
        shadowStroke.maskFilter = blur; shadowStroke.color = Color.BLACK; shadowStroke.alpha = (a * 0.28f).toInt()
        shadowStroke.strokeWidth = sw
        canvas.save(); canvas.translate(r * 0.018f * s, r * 0.036f * s); canvas.drawPath(path, shadowStroke); canvas.restore()

        // body: lit from the top left; coloured numerals that would be faint on a light system colour are written in ink
        val coloured = orange && candyReads
        val lit = if (coloured) figureLit else writeLit
        val dark = if (coloured) figureShade else write
        stroke.shader = if (vertical) LinearGradient(c, cy - h * 0.6f, c, cy + h * 0.6f, lit, dark, Shader.TileMode.CLAMP)
            else LinearGradient(c - r * 0.3f * s, cy - h * 0.6f, c + r * 0.2f * s, cy + h * 0.6f, lit, dark, Shader.TileMode.CLAMP)
        stroke.alpha = a; stroke.strokeWidth = sw
        canvas.drawPath(path, stroke)
        stroke.shader = null

        // gloss: a soft lighter line riding the upper-left shoulder of every stroke
        shadowStroke.maskFilter = softBlur
        shadowStroke.color = 0xFF9C948A.toInt(); shadowStroke.alpha = (a * 0.55f).toInt()
        shadowStroke.strokeWidth = sw * 0.3f
        if (coloured) { shadowStroke.color = com.bunnyos.Accent.glint; shadowStroke.alpha = (a * 0.6f).toInt() }
        canvas.save(); canvas.translate(-sw * 0.16f, -sw * 0.19f); canvas.drawPath(path, shadowStroke); canvas.restore()

        // colon dots
        val cr = sw * 0.56f
        for (ci in colon.indices step 3) {
            val cx = colon[ci]
            if (cx.isNaN()) continue
            for (yy in floatArrayOf(colon[ci + 1], colon[ci + 2])) {
                fill.color = Color.BLACK; fill.alpha = (a * 0.22f).toInt(); fill.maskFilter = softBlur
                canvas.drawCircle(cx + r * 0.012f, yy + r * 0.024f, cr, fill)
                fill.maskFilter = null
                fill.color = lerpColor(figureShade, figure, 0.6f + 0.4f * colonGlow); fill.alpha = a
                canvas.drawCircle(cx, yy, cr, fill)
                fill.color = figureLit; fill.alpha = (a * (0.5f + 0.5f * colonGlow)).toInt()
                canvas.drawCircle(cx - cr * 0.3f, yy - cr * 0.32f, cr * 0.38f, fill)
            }
        }
        fill.alpha = 255; stroke.alpha = 255
    }

    /** Fat inflated numerals at any size (`s` scales [DIGIT_H]). */
    fun drawPuffyText(canvas: Canvas, size: Float, text: String, cx: Float, cy: Float, s: Float, alpha: Float, colonGlow: Float = 1f, orange: Boolean = false, tabular: Boolean = true, vertical: Boolean = false, colonGap: Float = Glyphs.COLON_GAP) {
        val a = (alpha.coerceIn(0f, 1f) * 255).toInt()
        if (a < 3 || text.isEmpty()) return
        ensure(size)
        val r = size / 2f
        Glyphs.path(path, text, cx, cy, r * DIGIT_H * s, DIGIT_GAP, colon, tabular, colonGap)
        if (!text.contains(':')) colon[0] = Float.NaN
        puffy(canvas, cx, cy, r, a, colonGlow, s, orange, vertical)
    }

    /** A moulded round button: orange (primary) or cream (secondary), with an icon. */
    fun drawButton(canvas: Canvas, size: Float, cx: Float, cy: Float, radius: Float, primary: Boolean, icon: Int, alpha: Float, press: Float = 0f) {
        val a = (alpha.coerceIn(0f, 1f) * 255).toInt()
        if (a < 3) return
        ensure(size)
        val r = size / 2f
        val sink = press * radius * 0.06f
        fill.maskFilter = blur; fill.shader = null; fill.color = Color.BLACK; fill.alpha = (a * (0.3f - 0.12f * press)).toInt()
        canvas.drawCircle(cx + r * 0.014f, cy + r * 0.03f * (1f - press * 0.6f), radius, fill)
        fill.maskFilter = null
        val lit = if (primary) figureLit else ClockPalette.DIAL_LIT
        val dark = if (primary) figureShade else ClockPalette.DIAL_SHADE
        fill.shader = RadialGradient(cx - radius * 0.4f, cy - radius * 0.5f + sink, radius * 1.7f, lit, dark, Shader.TileMode.CLAMP)
        fill.alpha = a
        canvas.drawCircle(cx, cy + sink, radius, fill)
        fill.shader = null
        stroke.shader = null; stroke.color = Color.WHITE; stroke.alpha = (a * 0.55f).toInt(); stroke.strokeWidth = r * 0.01f
        oval.set(cx - radius * 0.86f, cy - radius * 0.86f + sink, cx + radius * 0.86f, cy + radius * 0.86f + sink)
        canvas.drawArc(oval, 200f, 60f, false, stroke)
        stroke.color = ClockPalette.INK; stroke.alpha = (a * 0.16f).toInt(); stroke.strokeWidth = r * 0.008f
        canvas.drawCircle(cx, cy + sink, radius, stroke)
        val ic = if (primary) onFigure else ClockPalette.INK
        icon(canvas, icon, cx, cy + sink, radius * 0.42f, ic, a)
        stroke.alpha = 255; fill.alpha = 255
    }

    private fun icon(canvas: Canvas, which: Int, cx: Float, cy: Float, s: Float, color: Int, a: Int) {
        fill.color = color; fill.alpha = a; fill.pathEffect = corner
        stroke.color = color; stroke.alpha = a; stroke.strokeWidth = s * 0.34f
        when (which) {
            ICON_PLAY -> {
                half.reset(); half.moveTo(cx - s * 0.55f, cy - s * 0.9f); half.lineTo(cx + s * 0.95f, cy); half.lineTo(cx - s * 0.55f, cy + s * 0.9f); half.close()
                canvas.drawPath(half, fill)
            }
            ICON_PAUSE -> {
                oval.set(cx - s * 0.75f, cy - s * 0.85f, cx - s * 0.2f, cy + s * 0.85f); canvas.drawRoundRect(oval, s * 0.28f, s * 0.28f, fill)
                oval.set(cx + s * 0.2f, cy - s * 0.85f, cx + s * 0.75f, cy + s * 0.85f); canvas.drawRoundRect(oval, s * 0.28f, s * 0.28f, fill)
            }
            ICON_RESET -> {
                oval.set(cx - s * 0.8f, cy - s * 0.8f, cx + s * 0.8f, cy + s * 0.8f)
                canvas.drawArc(oval, -60f, 290f, false, stroke)
                half.reset()
                val ex = cx + s * 0.8f * cos(Math.toRadians(-60.0)).toFloat()
                val ey = cy + s * 0.8f * sin(Math.toRadians(-60.0)).toFloat()
                half.moveTo(ex + s * 0.45f, ey - s * 0.05f); half.lineTo(ex - s * 0.1f, ey - s * 0.5f); half.lineTo(ex - s * 0.15f, ey + s * 0.35f); half.close()
                canvas.drawPath(half, fill)
            }
            ICON_LAP -> {
                canvas.drawLine(cx - s * 0.6f, cy - s * 0.9f, cx - s * 0.6f, cy + s * 0.95f, stroke)
                half.reset(); half.moveTo(cx - s * 0.6f, cy - s * 0.9f); half.lineTo(cx + s * 0.85f, cy - s * 0.45f); half.lineTo(cx - s * 0.6f, cy + s * 0.05f); half.close()
                canvas.drawPath(half, fill)
            }
        }
        fill.pathEffect = null
    }

    /** A small moulded preset chip with a number on it; orange when chosen. */
    fun drawChip(canvas: Canvas, size: Float, cx: Float, cy: Float, radius: Float, label: String, selected: Boolean, alpha: Float) {
        drawButton(canvas, size, cx, cy, radius, selected, -1, alpha)
        val a = (alpha.coerceIn(0f, 1f) * 255).toInt()
        if (a < 3) return
        Glyphs.path(path, label, cx, cy, radius * 0.95f, DIGIT_GAP)
        stroke.shader = null; stroke.maskFilter = null
        stroke.color = if (selected) onFigure else ClockPalette.INK; stroke.alpha = a; stroke.strokeWidth = radius * 0.24f
        canvas.drawPath(path, stroke)
        stroke.alpha = 255
    }

    /** A chunky moulded orange bead with a soft shadow: "you are here". */
    fun drawBead(canvas: Canvas, size: Float, cx: Float, cy: Float, radius: Float) {
        ensure(size)
        val r = size / 2f
        fill.shader = null; fill.maskFilter = blur; fill.color = Color.BLACK; fill.alpha = 70
        canvas.drawCircle(cx + r * 0.01f, cy + r * 0.02f, radius, fill)
        fill.maskFilter = null
        fill.shader = RadialGradient(cx - radius * 0.4f, cy - radius * 0.5f, radius * 1.7f, figureLit, figureShade, Shader.TileMode.CLAMP)
        fill.alpha = 255
        canvas.drawCircle(cx, cy, radius, fill)
        fill.shader = null; fill.color = Color.WHITE; fill.alpha = 200
        canvas.drawCircle(cx - radius * 0.35f, cy - radius * 0.38f, radius * 0.22f, fill)
        fill.alpha = 255
    }

    /**
     * A thick, slightly inflated orange line along `path` (screen pixels): a soft shadow under
     * it, the line, then a thin gloss along its top-left edge.
     */
    fun drawTrail(canvas: Canvas, size: Float, path: Path, width: Float) {
        ensure(size)
        val r = size / 2f
        trail.strokeWidth = width
        trail.shader = null; trail.maskFilter = softBlur; trail.color = Color.BLACK; trail.alpha = 60
        canvas.save(); canvas.translate(r * 0.008f, r * 0.018f); canvas.drawPath(path, trail); canvas.restore()
        trail.maskFilter = null; trail.color = figureShade; trail.alpha = 255
        canvas.drawPath(path, trail)
        trail.color = figure; trail.strokeWidth = width * 0.78f
        canvas.save(); canvas.translate(-width * 0.06f, -width * 0.08f); canvas.drawPath(path, trail); canvas.restore()
        trail.color = figureLit; trail.alpha = 200; trail.strokeWidth = width * 0.22f
        canvas.save(); canvas.translate(-width * 0.18f, -width * 0.22f); canvas.drawPath(path, trail); canvas.restore()
        trail.alpha = 255
    }

    private val trail = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }

    /** A soft pill pressed into the plate: where numerals will land while they are not known yet. */
    fun drawSlot(canvas: Canvas, size: Float, cx: Float, cy: Float, halfW: Float, halfH: Float, alpha: Float) {
        val a = (alpha.coerceIn(0f, 1f) * 255).toInt()
        if (a < 3) return
        ensure(size)
        oval.set(cx - halfW, cy - halfH, cx + halfW, cy + halfH)
        fill.shader = null; fill.maskFilter = null
        if (ground == null) { fill.color = ClockPalette.DIAL_SHADE; fill.alpha = a } else { fill.color = write; fill.alpha = (a * .16f).toInt() }
        canvas.drawRoundRect(oval, halfH, halfH, fill)
        fill.color = ClockPalette.INK; fill.alpha = (a * 0.12f).toInt()
        oval.set(cx - halfW, cy - halfH, cx + halfW, cy - halfH + halfH * 0.5f)
        canvas.drawRoundRect(oval, halfH * 0.25f, halfH * 0.25f, fill)
        fill.alpha = 255
    }

    /** An orange ring round a dot; the ring's radius says how sure the position is. */
    fun drawTarget(canvas: Canvas, size: Float, cx: Float, cy: Float, radius: Float, alpha: Float) {
        val a = (alpha.coerceIn(0f, 1f) * 255).toInt()
        if (a < 3) return
        ensure(size)
        val r = size / 2f
        stroke.shader = null; stroke.maskFilter = null
        stroke.color = figure; stroke.alpha = a; stroke.strokeWidth = r * 0.022f
        canvas.drawCircle(cx, cy, radius, stroke)
        fill.shader = null; fill.maskFilter = null
        fill.color = figure; fill.alpha = a
        canvas.drawCircle(cx, cy, r * 0.018f, fill)
        stroke.alpha = 255; fill.alpha = 255
    }

    /** The timer's draining ring: an orange moulded band round the dial, `left` 0..1 remaining. */
    fun drawRing(canvas: Canvas, size: Float, left: Float, alpha: Float, pulse: Float) {
        val a = (alpha.coerceIn(0f, 1f) * 255).toInt()
        if (a < 3) return
        ensure(size)
        val r = size / 2f
        val c = size / 2f
        // the ring runs just inside the edge, leaving the dial clear for numerals and buttons
        val rr = r * RING_R
        val w = r * 0.052f * (1f + 0.25f * pulse)
        oval.set(c - rr, c - rr, c + rr, c + rr)
        stroke.shader = null; stroke.maskFilter = null
        stroke.color = ClockPalette.INK; stroke.alpha = (a * 0.06f).toInt(); stroke.strokeWidth = w
        canvas.drawArc(oval, 0f, 360f, false, stroke)
        val start = -90f
        val sweep = 360f * left.coerceIn(0f, 1f)
        if (sweep > 0.5f) {
            shadowStroke.maskFilter = softBlur; shadowStroke.color = Color.BLACK; shadowStroke.alpha = (a * 0.45f).toInt(); shadowStroke.strokeWidth = w
            canvas.save(); canvas.translate(r * 0.008f, r * 0.016f); canvas.drawArc(oval, start, sweep, false, shadowStroke); canvas.restore()
            stroke.color = lerpColor(figure, figureLit, pulse); stroke.alpha = a; stroke.strokeWidth = w
            canvas.drawArc(oval, start, sweep, false, stroke)
            stroke.color = figureLit; stroke.alpha = (a * 0.8f).toInt(); stroke.strokeWidth = w * 0.3f
            val ri = rr - w * 0.18f
            oval.set(c - ri, c - ri, c + ri, c + ri)
            canvas.drawArc(oval, start, sweep, false, stroke)
        }
        stroke.alpha = 255
    }

    /**
     * Ambient: no plate, no fills. Twelve faint marks, outlined hands, a ring at the pivot.
     * Few lit pixels; the caller shifts the canvas each minute against burn-in.
     */
    fun drawAmbient(canvas: Canvas, size: Float, hours: Int, minutes: Int, driftX: Float, driftY: Float) {
        canvas.drawColor(Color.BLACK)
        canvas.save()
        canvas.translate(driftX * size / 60f, driftY * size / 60f)
        drawAmbientParts(canvas, size, ((hours % 12) + minutes / 60f) * 30f, minutes * 6f, AMB_ALL)
        canvas.restore()
    }

    /** Ambient pieces on a transparent canvas: marks, outlined hour/minute hands, pivot ring. */
    fun drawAmbientParts(canvas: Canvas, size: Float, hourDeg: Float, minuteDeg: Float, parts: Int) {
        ensure(size)
        val r = size / 2f
        val c = size / 2f
        fill.shader = null; fill.maskFilter = null; stroke.shader = null; stroke.maskFilter = null
        if ((parts and AMB_MARKS) != 0) {
            fill.color = ClockPalette.AMBIENT
            for (i in 0 until 12) {
                val rr = if (i % 3 == 0) r * 0.024f else r * 0.014f
                fill.alpha = if (i == 0) 255 else 190
                canvas.drawCircle(polarX(c, r * 0.79f, i * 30f), polarY(c, r * 0.79f, i * 30f), rr, fill)
            }
            fill.alpha = 255
        }
        stroke.color = ClockPalette.AMBIENT; stroke.alpha = 255; stroke.strokeWidth = r * 0.014f
        stroke.pathEffect = corner
        if ((parts and AMB_HOUR) != 0) {
            handPath(path, hourDeg, r * 0.38f, r * 0.1f, r * 0.078f, c)
            canvas.drawPath(path, stroke)
        }
        if ((parts and AMB_MINUTE) != 0) {
            handPath(path, minuteDeg, r * 0.6f, r * 0.12f, r * 0.064f, c)
            canvas.drawPath(path, stroke)
        }
        stroke.pathEffect = null
        if ((parts and AMB_PIVOT) != 0) {
            fill.color = Color.BLACK
            canvas.drawCircle(c, c, r * 0.07f, fill)
            canvas.drawCircle(c, c, r * 0.07f, stroke)
        }
    }

    companion object {
        const val PART_HOUR_SHADOW = 1
        const val PART_MINUTE_SHADOW = 2
        const val PART_HOUR = 4
        const val PART_MINUTE = 8
        const val PART_SECOND_SHADOW = 16
        const val PART_SECOND = 32
        const val PART_RIVET = 64
        const val PART_ALL = 127
        const val AMB_MARKS = 1
        const val AMB_HOUR = 2
        const val AMB_MINUTE = 4
        const val AMB_PIVOT = 8
        const val AMB_ALL = 15
        const val ICON_PLAY = 0
        const val ICON_PAUSE = 1
        const val ICON_RESET = 2
        const val ICON_LAP = 3
        /** Numeral height and letter gap, as a fraction of the radius and in glyph units. */
        const val DIGIT_H = 0.33f
        const val DIGIT_GAP = 3.6f
        /** Radius of the edge rings (seconds, stopwatch, timer): on the cream, just inside the edge. */
        const val RING_R = 0.915f

        fun lerpColor(a: Int, b: Int, t: Float): Int {
            val tt = t.coerceIn(0f, 1f)
            return Color.argb(
                (Color.alpha(a) + (Color.alpha(b) - Color.alpha(a)) * tt).toInt(),
                (Color.red(a) + (Color.red(b) - Color.red(a)) * tt).toInt(),
                (Color.green(a) + (Color.green(b) - Color.green(a)) * tt).toInt(),
                (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * tt).toInt(),
            )
        }

        @Suppress("unused") private val TWO_PI = (2 * PI).toFloat()
    }
}
