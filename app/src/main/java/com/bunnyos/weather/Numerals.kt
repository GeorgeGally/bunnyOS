package com.bunnyos.weather

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate

/**
 * Monoline numerals with round ends, the same stroke family as the compass letters. Each glyph
 * is built in a box [h] tall, centred on the origin.
 */
internal object Numerals {
    private const val WIDTH = 0.58f

    private fun ovalRect(cx: Float, cy: Float, rx: Float, ry: Float) = Rect(cx - rx, cy - ry, cx + rx, cy + ry)

    fun glyph(ch: Char, h: Float): Path {
        val w = h * WIDTH
        val x = w / 2f
        val y = h / 2f
        return Path().apply {
            when (ch) {
                '0' -> addRoundRect(androidx.compose.ui.geometry.RoundRect(Rect(-x, -y, x, y), androidx.compose.ui.geometry.CornerRadius(x)))
                '1' -> {
                    moveTo(-x * 0.55f, -y * 0.62f)
                    lineTo(x * 0.15f, -y)
                    lineTo(x * 0.15f, y)
                }
                '2' -> {
                    arcTo(ovalRect(0f, -y + x, x, x), 196f, 172f, true)
                    lineTo(-x, y)
                    lineTo(x, y)
                }
                '3' -> {
                    arcTo(ovalRect(0f, -y * 0.5f, x * 0.9f, y * 0.5f), 200f, 250f, true)
                    arcTo(ovalRect(0f, y * 0.48f, x, y * 0.52f), 270f, 250f, false)
                }
                '4' -> {
                    moveTo(x * 0.42f, y)
                    lineTo(x * 0.42f, -y)
                    lineTo(-x, y * 0.36f)
                    lineTo(x, y * 0.36f)
                }
                '5' -> {
                    moveTo(x * 0.92f, -y)
                    lineTo(-x * 0.72f, -y)
                    lineTo(-x * 0.86f, -y * 0.06f)
                    arcTo(ovalRect(0f, y * 0.38f, x, y * 0.62f), 222f, 262f, false)
                }
                '6' -> {
                    addOval(ovalRect(0f, y * 0.38f, x, y * 0.62f))
                    moveTo(x * 0.62f, -y)
                    quadraticTo(-x * 1.05f, -y * 0.55f, -x, y * 0.38f)
                }
                '7' -> {
                    moveTo(-x, -y)
                    lineTo(x, -y)
                    lineTo(-x * 0.2f, y)
                }
                '8' -> {
                    addOval(ovalRect(0f, -y * 0.52f, x * 0.84f, y * 0.48f))
                    addOval(ovalRect(0f, y * 0.44f, x, y * 0.56f))
                }
                '9' -> {
                    addOval(ovalRect(0f, -y * 0.38f, x, y * 0.62f))
                    moveTo(x, -y * 0.38f)
                    quadraticTo(x * 1.05f, y * 0.55f, -x * 0.62f, y)
                }
                '-' -> {
                    moveTo(-x * 0.7f, 0f)
                    lineTo(x * 0.7f, 0f)
                }
                'z' -> {
                    moveTo(-x, -y)
                    lineTo(x, -y)
                    lineTo(-x, y)
                    lineTo(x, y)
                }
            }
        }
    }

    fun advance(ch: Char, h: Float) = when (ch) {
        '1' -> h * 0.40f
        '-' -> h * 0.50f
        else -> h * WIDTH
    }

    fun gap(h: Float) = h * 0.30f

    /** Width of [digits] (no degree sign) at height [h]. */
    fun width(digits: String, h: Float): Float =
        digits.sumOf { advance(it, h).toDouble() }.toFloat() + gap(h) * (digits.length - 1).coerceAtLeast(0)

    /** Extra width taken by the degree ring after the digits. */
    fun degreeWidth(h: Float) = h * 0.36f

    fun stroke(h: Float) = h * 0.15f
}

/**
 * Draws a temperature such as "31°" with its digits centred on [center]; the degree ring hangs
 * to the right in [degree] colour so the number itself stays optically centred.
 */
internal fun DrawScope.temperature(value: Int, center: Offset, h: Float, ink: Color, degree: Color?, centerDigitsOnly: Boolean = true) {
    val digits = value.toString()
    val stroke = Stroke(Numerals.stroke(h), cap = StrokeCap.Round, join = StrokeJoin.Round)
    val total = Numerals.width(digits, h) + if (centerDigitsOnly) 0f else Numerals.degreeWidth(h)
    var x = center.x - total / 2f
    for (ch in digits) {
        val adv = when (ch) {
            '1' -> h * 0.40f
            '-' -> h * 0.50f
            else -> h * 0.58f
        }
        val shift = if (ch == '1') -h * 0.04f else 0f
        translate(x + adv / 2f + shift, center.y) { drawPath(Numerals.glyph(ch, h), ink, style = stroke) }
        x += adv + h * 0.30f
    }
    if (degree == null) return
    val ring = h * 0.11f
    drawCircle(degree, ring, Offset(x - h * 0.30f + h * 0.10f + ring, center.y - h / 2f + ring), style = Stroke(Numerals.stroke(h) * 0.78f))
}

/** A small monoline "z", for the sleeping cloud. */
internal fun DrawScope.zee(center: Offset, h: Float, color: Color) {
    translate(center.x, center.y) {
        drawPath(Numerals.glyph('z', h), color, style = Stroke(h * 0.2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** The numbers in the ink of the system colour: charcoal clay on a light one, chalk-white clay on a dark one. */
private val inkClay get() = if (com.bunnyos.Ground.dark) ClayColor(Color(0xFFFFFFFF), Color(0xFFF1EDE8), Color(0xFFC9C2BA))
    else ClayColor(Color(0xFF5E5650), Color(0xFF2C2826), Color(0xFF0F0D0C))
/** What stood in the accent stands on it now, so it wears the Friend's candy. */
private val orangeClay get() = com.bunnyos.Accent.tints(com.bunnyos.Ground.candy).let { ClayColor(Color(it.lit), Color(it.base), Color(it.shade)) }

/** Turns a monoline glyph run into a solid outline so it can be shaded as clay. */
private fun fatOutline(digits: String, h: Float): Path {
    val paint = android.graphics.Paint().apply {
        style = android.graphics.Paint.Style.STROKE
        strokeWidth = h * 0.24f
        strokeCap = android.graphics.Paint.Cap.ROUND
        strokeJoin = android.graphics.Paint.Join.ROUND
    }
    val total = Numerals.width(digits, h)
    var x = -total / 2f
    var out = Path()
    for (ch in digits) {
        val adv = Numerals.advance(ch, h)
        val shift = if (ch == '1') -h * 0.04f else 0f
        val glyph = Numerals.glyph(ch, h).apply { translate(Offset(x + adv / 2f + shift, 0f)) }
        val fill = android.graphics.Path()
        @Suppress("DEPRECATION")
        paint.getFillPath(glyph.asAndroidPath(), fill)
        out = Path().apply { op(out, fill.asComposePath(), PathOperation.Union) }
        x += adv + Numerals.gap(h)
    }
    return out
}

/**
 * The hero temperature: fat, inflated numerals in the ink of the system colour, in the compass letter style, with a
 * little degree ring in the Friend's candy. The digits are centred on [center].
 */
internal fun DrawScope.fatTemperature(value: Int, center: Offset, h: Float) {
    val digits = value.toString()
    val key = "num$digits:${h.toInt()}:${com.bunnyos.Ground.dark}"
    piece(key, center, inkClay, lift = 0.05f, shadowAlpha = 0.25f) { fatOutline(digits, h) }
    val ring = h * 0.14f
    val at = Offset(center.x + Numerals.width(digits, h) / 2f + h * 0.12f + ring, center.y - h / 2f + ring * 0.6f)
    piece("deg:${h.toInt()}:${com.bunnyos.Ground.candy}", at, orangeClay, lift = 0.06f, shadowAlpha = 0.2f) {
        Path().apply {
            op(circlePath(Offset.Zero, ring), circlePath(Offset.Zero, ring * 0.42f), PathOperation.Difference)
        }
    }
}
