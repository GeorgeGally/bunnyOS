package com.bunnyos.calc

import android.graphics.Paint
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import com.bunnyos.Accent

/**
 * The calculator's colours: the body is the system colour itself, lit and shaded from it; the sign keys wear the
 * Friend's candy; digits and blush are in the colour's hue. The number keys and the screen stay cream whatever the colour.
 */
internal class CalcPalette(accent: Int) {
    private val hsl = Accent.toHsl(accent)
    private val hue = hsl.first
    private val rich = hsl.second.coerceIn(.45f, 1f)
    private fun tint(light: Float, sat: Float = rich) = Color(Accent.fromHsl(hue, sat, light))
    private val own = Accent.tints(accent)
    private val candy = Accent.tints(com.bunnyos.Candy.behind(accent))

    val body = Color(accent)
    val bodyLit = Color(own.lit)
    val bodyShade = Color(own.shade)
    val bodyDeep = Color(own.pressed)
    val sign = Color(candy.base)
    val signLit = Color(candy.lit)
    val signUnder = Color(candy.shade)
    val blush = tint(.8f)
    /** The digits on the cream keys: the hue, only as dark as it needs to be to read there. */
    val ink = (0..12).map { tint(.66f - it * .03f) }.first { contrast(it, cream) >= 2f }
    val inkUnder = Color.White
    /** The symbols on the sign keys: cream, or the ink where the candy is too pale for cream to show. */
    val onSign = if (contrast(cream, sign) >= 1.7f) cream else Color(com.bunnyos.Candy.ink(candy.base))
    val onSignUnder = if (onSign == cream) signUnder else signLit

    companion object {
        /** The pink the calculator is when there is no system colour to take. */
        const val PINK = 0xFFF7859C.toInt()
        val cream = Color(0xFFFFF7EE)
        val creamUnder = Color(0xFFEFD6CC)
        val screen = Color(0xFFFFF3E9)
        val eye = Color(0xFF4A2A22)

        fun of(accent: Int?) = CalcPalette(accent ?: PINK)

        private fun luminance(c: Color): Float {
            fun lin(v: Float) = if (v <= .03928f) v / 12.92f else Math.pow((v + .055) / 1.055, 2.4).toFloat()
            return .2126f * lin(c.red) + .7152f * lin(c.green) + .0722f * lin(c.blue)
        }

        fun contrast(a: Color, b: Color): Float {
            val la = luminance(a); val lb = luminance(b)
            return (maxOf(la, lb) + .05f) / (minOf(la, lb) + .05f)
        }
    }
}

/** How the face feels about the last key. */
internal enum class Mood { CALM, HAPPY, OOPS }

/**
 * A pillowy key: a soft shadow on the body, a deeper underside, and a top that is lit above and shaded below.
 * [press] is how far it is squished, 0 up to 1 down: it spreads a little and sinks onto its underside.
 */
internal fun DrawScope.puffyKey(at: Offset, halfWidth: Float, halfHeight: Float, round: Float, deep: Boolean, p: CalcPalette, press: Float = 0f) {
    val hw = halfWidth * (1f + .05f * press)
    val hh = halfHeight * (1f - .12f * press)
    val lit = if (deep) p.signLit else Color.White
    val face = if (deep) p.sign else CalcPalette.cream
    val under = if (deep) p.signUnder else CalcPalette.creamUnder
    val corner = CornerRadius(round)
    val box = Size(hw * 2f, hh * 2f)
    val drop = halfHeight * .22f * (1f - press)
    val top = at + Offset(0f, halfHeight * .2f * press)
    // the shadow spreads and fades in three soft steps
    for (i in 1..3) {
        val grow = halfHeight * .07f * i
        drawRoundRect(p.bodyDeep.copy(alpha = .14f), top - Offset(hw + grow, hh - drop * 1.5f + grow * .3f), Size(box.width + grow * 2f, box.height + grow * 1.3f), CornerRadius(round + grow))
    }
    drawRoundRect(under, top - Offset(hw, hh - drop), box, corner)
    drawRoundRect(Brush.verticalGradient(0f to lit, .55f to face, 1f to face.mixed(under, .45f), startY = top.y - hh, endY = top.y + hh), top - Offset(hw, hh), box, corner)
    // a soft shine across the top
    val shine = Size(hw * 1.5f, hh * .62f)
    drawRoundRect(
        Brush.verticalGradient(listOf(Color.White.copy(alpha = if (deep) .42f else .95f), Color.White.copy(alpha = 0f)), top.y - hh * .86f, top.y - hh * .86f + shine.height),
        Offset(top.x - shine.width / 2f, top.y - hh * .86f), shine, CornerRadius(round * .7f),
    )
}

internal fun Color.mixed(other: Color, amount: Float) = Color(
    red + (other.red - red) * amount, green + (other.green - green) * amount, blue + (other.blue - blue) * amount, 1f,
)

/** Where a pressed key's face has sunk to, so what is drawn on it rides along. */
internal fun pressDrop(halfHeight: Float, press: Float) = halfHeight * .2f * press

/** A thick round-ended maths sign reaching [r] each way from [at], raised from its key by a lip of [under]. */
internal fun DrawScope.embossedSign(key: CalcKey, r: Float, at: Offset, ink: Color, under: Color) {
    val w = r * .52f
    fun strokes(c: Color, o: Offset) {
        fun line(ax: Float, ay: Float, bx: Float, by: Float) = drawLine(c, o + Offset(ax, ay), o + Offset(bx, by), w, StrokeCap.Round)
        when ((key as? CalcKey.Sign)?.op) {
            Op.ADD -> { line(-r, 0f, r, 0f); line(0f, -r, 0f, r) }
            Op.SUBTRACT -> line(-r, 0f, r, 0f)
            Op.MULTIPLY -> { val d = r * .76f; line(-d, -d, d, d); line(-d, d, d, -d) }
            Op.DIVIDE -> {
                line(-r, 0f, r, 0f)
                drawCircle(c, r * .3f, o + Offset(0f, -r * .88f))
                drawCircle(c, r * .3f, o + Offset(0f, r * .88f))
            }
            null -> { line(-r, -r * .5f, r, -r * .5f); line(-r, r * .5f, r, r * .5f) }
        }
    }
    strokes(under, at + Offset(0f, r * .2f))
    strokes(ink, at)
}

/** A fat letter or digit raised from its key: a lip of [under] below it. */
internal fun DrawScope.embossedText(label: String, size: Float, at: Offset, ink: Color, under: Color, paint: Paint) {
    paint.textSize = size
    val base = at.y - (paint.ascent() + paint.descent()) / 2f
    drawIntoCanvas {
        paint.color = under.toArgb()
        it.nativeCanvas.drawText(label, at.x, base + size * .06f, paint)
        paint.color = ink.toArgb()
        it.nativeCanvas.drawText(label, at.x, base, paint)
    }
}

/**
 * The screen: a pale cream window sunk into the body, with a raised lip round it. Given in pixels.
 */
internal fun DrawScope.calcScreen(at: Offset, box: Size, round: Float, p: CalcPalette) {
    val lip = box.height * .085f
    // the lip is lit from above and shaded below
    drawRoundRect(Brush.verticalGradient(listOf(p.bodyLit, p.bodyShade), at.y - lip, at.y + box.height + lip),
        at - Offset(lip, lip), Size(box.width + lip * 2f, box.height + lip * 2f), CornerRadius(round + lip))
    // the wall of the hollow, darkest under the top lip, then the cream floor
    drawRoundRect(p.bodyDeep, at, box, CornerRadius(round))
    val rim = box.height * .035f
    drawRoundRect(CalcPalette.screen, at + Offset(rim, rim * 2.2f), Size(box.width - rim * 2f, box.height - rim * 3f), CornerRadius(round - rim))
}

/**
 * The face: two glossy dark eyes with a white glint, blushing cheeks and one small smile between them.
 * [u] is the face's size: the eyes are .21 [u] apart. [blink] shuts the eyes, 0 open to 1 shut; [glee] is the
 * height of a happy moment, when the eyes close into two arches.
 */
internal fun DrawScope.calcFace(at: Offset, u: Float, p: CalcPalette, mood: Mood, blink: Float = 0f, glee: Float = 0f, tilt: Float = 0f) {
    rotate(tilt, at) {
        val rx = u * .025f
        val ry = u * .03f
        for (side in listOf(-1f, 1f)) {
            val eye = at + Offset(side * u * .105f, -u * .012f)
            drawOval(p.blush, at + Offset(side * u * .178f - u * .031f, u * .022f - u * .019f), Size(u * .062f, u * .038f))
            when {
                mood == Mood.OOPS -> {
                    // wide with surprise: bigger, rounder, with a small glint
                    drawCircle(CalcPalette.eye, ry * 1.12f, eye)
                    drawCircle(Color.White, ry * .26f, eye - Offset(ry * .34f, ry * .4f))
                }
                glee > .15f -> drawArc(CalcPalette.eye, 195f, 150f, false, eye - Offset(rx * 1.15f, ry * .55f), Size(rx * 2.3f, ry * 1.9f),
                    style = Stroke(u * .013f, cap = StrokeCap.Round))
                else -> scale(1f, 1f - .88f * blink, pivot = eye) {
                    drawOval(CalcPalette.eye, eye - Offset(rx, ry), Size(rx * 2f, ry * 2f))
                    drawCircle(Color.White, rx * .42f, eye - Offset(rx * .28f, ry * .36f))
                    drawCircle(Color.White.copy(alpha = .55f), rx * .17f, eye + Offset(rx * .34f, ry * .38f))
                }
            }
        }
        val mouth = at + Offset(0f, u * .02f)
        when (mood) {
            Mood.OOPS -> drawOval(CalcPalette.eye, mouth + Offset(-u * .014f, -u * .002f), Size(u * .028f, u * .034f))
            Mood.HAPPY, Mood.CALM -> {
                // the same small smile, a little wider when it is happy
                val w = u * if (mood == Mood.HAPPY) .034f else .027f
                drawArc(CalcPalette.eye, 25f, 130f, false, mouth + Offset(-w, -w * 1.25f), Size(w * 2f, w * 2f), style = Stroke(u * .012f, cap = StrokeCap.Round))
            }
        }
    }
}
