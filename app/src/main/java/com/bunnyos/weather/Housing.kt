package com.bunnyos.weather

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** The compass family palette: warm black rubber, cream moulded plate, charcoal ink, one orange. */
internal object Toy {
    val housing = Color(0xFF0E0D0C)
    val seat = Color(0xFF0B0A09)
    val bezel = Color(0xFF1F1C1A)
    val rib = Color(0xFF2A2724)
    val ribLit = Color(0xFF3F3A35)
    val plate = Color(0xFFF2ECE1)
    val plateLit = Color(0xFFFBF8F2)
    val plateShade = Color(0xFFDCD3C4)
    val ink = Color(0xFF1E1B19)
    val ledOff = Color(0xFF3A3632)
}

/** Fraction of the screen radius covered by the cream plate. */
internal const val PLATE = 0.86f

private fun polar(c: Offset, radius: Float, degrees: Float): Offset {
    val a = Math.toRadians(degrees.toDouble())
    return Offset(c.x + radius * sin(a).toFloat(), c.y - radius * cos(a).toFloat())
}

/**
 * The bezel as a temperature gauge. Fractions run along the ribs from the lower left (cold),
 * over the top, to the lower right (warm), on a scale shared by the whole week.
 */
internal data class Ring(val low: Float, val high: Float, val now: Float?, val lowLabel: Int, val highLabel: Int)

/** Half the sweep of the gauge, in degrees either side of 12 o'clock. */
private const val GAUGE = 140f

private fun gaugeAngle(fraction: Float) = -GAUGE + 2f * GAUGE * fraction.coerceIn(0f, 1f)

private val cool = Color(0xFF4F9BE8)
private val mild = Color(0xFFFFD04A)
private val warm = Color(0xFFFF6A26)

/** Blue for cold, sunshine yellow in the middle, orange for warm. */
private fun heat(f: Float): Color = if (f < 0.5f) lerp(cool, mild, f * 2f) else lerp(mild, warm, (f - 0.5f) * 2f)

/**
 * The compass housing: rubber bezel and moulded cream plate. Its grip ribs double as a gauge:
 * ribs between the day's low and high light up from blue to orange, and a cream marker sits
 * at the current temperature. Page LEDs sit at six o'clock.
 */
internal fun DrawScope.drawHousing(pages: Int, page: Float, ring: Ring?) {
    val r = size.minDimension / 2f
    val c = center
    drawRect(Toy.housing)
    drawCircle(Brush.radialGradient(0.8f to Toy.bezel, 1f to Toy.housing, center = c, radius = r), r, c)

    for (i in 0 until 60) {
        val angle = (i * 6f).let { if (it > 180f) it - 360f else it }
        val light = ((cos(Math.toRadians((angle + 40f).toDouble())) + 1.0) / 2.0).toFloat()
        val rubber = lerp(Toy.rib, Toy.ribLit, light)
        if (abs(angle) > GAUGE) {
            if (abs(angle) < 172f || pages <= 1) {
                if (abs(angle) < 160f) drawLine(rubber, polar(c, r * 0.905f, angle), polar(c, r * 0.955f, angle), r * 0.02f, StrokeCap.Round)
            }
            continue
        }
        val f = (angle + GAUGE) / (2f * GAUGE)
        val lit = ring != null && f >= ring.low - 0.001f && f <= ring.high + 0.001f
        if (lit) {
            val hue = heat(f)
            drawLine(hue, polar(c, r * 0.9f, angle), polar(c, r * 0.96f, angle), r * 0.028f, StrokeCap.Round)
        } else {
            drawLine(rubber, polar(c, r * 0.905f, angle), polar(c, r * 0.955f, angle), r * 0.02f, StrokeCap.Round)
        }
    }

    drawCircle(Toy.seat, r * PLATE + r * 0.022f, c)
    drawCircle(
        Brush.radialGradient(
            0f to Toy.plateLit,
            0.5f to Toy.plate,
            1f to Toy.plateShade,
            center = Offset(c.x - r * 0.32f, c.y - r * 0.42f),
            radius = r * 1.45f,
        ),
        r * PLATE,
        c,
    )

    if (pages > 1) {
        val step = 5f
        val span = (pages - 1) * step
        for (i in 0 until pages) {
            val angle = 180f + span / 2f - i * step
            val on = (1f - abs(page - i)).coerceIn(0f, 1f)
            val at = polar(c, r * 0.93f, angle)
            drawCircle(lerp(Toy.ledOff, Toy.plateLit, on), r * (0.014f + 0.006f * on), at)
        }
    }
}

/** The current-temperature marker and the low/high chips, drawn over the plate edge. */
internal fun DrawScope.drawGaugeMarks(ring: Ring?) {
    if (ring == null) return
    val r = size.minDimension / 2f
    val c = center
    ring.now?.let { f ->
        val angle = gaugeAngle(f)
        val hue = heat(f)
        val at = polar(c, r * 0.93f, angle)
        drawCircle(Brush.radialGradient(listOf(hue.copy(alpha = 0.6f), hue.copy(alpha = 0f)), at, r * 0.1f), r * 0.1f, at)
        rotate(angle, pivot = at) {
            val s = Size(r * 0.055f, r * 0.12f)
            piece("marker:${r.toInt()}", at, markerClay, lift = 0.06f, shadowAlpha = 0.4f) {
                Path().apply { addRoundRect(RoundRect(Rect(-s.width / 2, -s.height / 2, s.width / 2, s.height / 2), CornerRadius(s.width / 2))) }
            }
        }
    }
    chip(polar(c, r * 0.80f, -GAUGE - 10f), r, ring.lowLabel, up = false)
    chip(polar(c, r * 0.80f, GAUGE + 10f), r, ring.highLabel, up = true)
}

private val markerClay = ClayColor(Color(0xFFFFFFFF), Color(0xFFF6F1E8), Color(0xFFCFC6B6))
private val lowClay = ClayColor(Color(0xFF9CCBFA), Color(0xFF4F9BE8), Color(0xFF2E6DB5))
private val highClay = ClayColor(Color(0xFFFFB08A), Color(0xFFFF6A26), Color(0xFFCB430D))

/** A little inflated pill holding the day's low (blue) or high (orange) with an arrow. */
private fun DrawScope.chip(at: Offset, r: Float, value: Int, up: Boolean) {
    val h = r * 0.145f
    val w = r * 0.28f
    piece(if (up) "chipHigh:${r.toInt()}" else "chipLow:${r.toInt()}", at, if (up) highClay else lowClay, lift = 0.08f, shadowAlpha = 0.35f) {
        Path().apply { addRoundRect(RoundRect(Rect(-w / 2, -h / 2, w / 2, h / 2), CornerRadius(h / 2))) }
    }
    val text = h * 0.55f
    val digits = value.toString()
    val dw = Numerals.width(digits, text)
    val arrow = h * 0.17f
    val total = arrow * 2f + h * 0.12f + dw
    val ax = at.x - total / 2f + arrow
    val d = if (up) -1f else 1f
    val tri = Path().apply {
        moveTo(ax - arrow, at.y - d * arrow * 0.5f)
        lineTo(ax, at.y + d * arrow * 0.6f)
        lineTo(ax + arrow, at.y - d * arrow * 0.5f)
        close()
    }
    drawPath(tri, Color.White, style = Stroke(arrow * 0.5f, join = StrokeJoin.Round))
    drawPath(tri, Color.White)
    temperature(value, Offset(at.x + total / 2f - dw / 2f, at.y), text, Color.White, null)
}

/** Rim shadow and gleam drawn over the plate contents, so pages slide under the moulded edge. */
internal fun DrawScope.drawPlateRim() {
    val r = size.minDimension / 2f
    val c = center
    val plate = r * PLATE
    drawCircle(Brush.radialGradient(0.84f to Color.Transparent, 1f to Toy.ink.copy(alpha = 0.24f), center = c, radius = plate), plate, c)
    drawArc(
        Color.White.copy(alpha = 0.7f),
        startAngle = 198f,
        sweepAngle = 56f,
        useCenter = false,
        topLeft = Offset(c.x - plate + r * 0.02f, c.y - plate + r * 0.02f),
        size = Size((plate - r * 0.02f) * 2, (plate - r * 0.02f) * 2),
        style = Stroke(width = r * 0.012f, cap = StrokeCap.Round),
    )
}
