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
import androidx.compose.ui.graphics.drawscope.translate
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
 * The bezel as a temperature gauge, on a scale shared by the whole week. A smooth inflated
 * line starts at six o'clock and sweeps clockwise round the dial: further round is warmer.
 */
internal data class Ring(val high: Float, val now: Float?, val lowLabel: Int, val highLabel: Int)

/** The gauge leaves a gap at six o'clock for the page LEDs. */
private const val GAP = 40f
private const val SWEEP = 360f - GAP
private const val START = 180f + GAP / 2f
private const val RING = 0.94f

/** Compass-style angle (0 at twelve, clockwise) for a gauge fraction. */
private fun gaugeAngle(fraction: Float) = START + SWEEP * fraction.coerceIn(0f, 1f)

private val cool = Color(0xFF4F9BE8)
private val mild = Color(0xFFF58BC4)
private val warm = Color(0xFFFF6A26)

/** Blue for cold, soft pink in the middle, orange for warm. */
private fun heat(f: Float): Color = if (f < 0.5f) lerp(cool, mild, f * 2f) else lerp(mild, warm, (f - 0.5f) * 2f)

/** Draws [fraction] of the gauge as an arc, coloured along its length from cool to warm. */
private fun DrawScope.gaugeArc(fraction: Float, radius: Float, width: Float, alpha: Float = 1f, from: Float = 0f) {
    if (fraction <= from) return
    val c = center
    val s = SWEEP / 360f
    val brush = Brush.sweepGradient(
        0f to cool.copy(alpha = alpha),
        s * 0.5f to mild.copy(alpha = alpha),
        s to warm.copy(alpha = alpha),
        1f to cool.copy(alpha = alpha),
        center = c,
    )
    // Sweep gradients start at three o'clock; turn the canvas so the gauge start sits at zero.
    rotate(START - 90f, pivot = c) {
        drawArc(
            brush,
            startAngle = SWEEP * from,
            sweepAngle = SWEEP * (fraction - from),
            useCenter = false,
            topLeft = Offset(c.x - radius, c.y - radius),
            size = Size(radius * 2, radius * 2),
            style = Stroke(width, cap = StrokeCap.Round),
        )
    }
}

private fun DrawScope.trackArc(radius: Float, width: Float, color: Color) {
    val c = center
    drawArc(
        color,
        startAngle = START - 90f,
        sweepAngle = SWEEP,
        useCenter = false,
        topLeft = Offset(c.x - radius, c.y - radius),
        size = Size(radius * 2, radius * 2),
        style = Stroke(width, cap = StrokeCap.Round),
    )
}

/**
 * The compass housing: rubber bezel and moulded cream plate. The bezel carries a sunken track
 * with a soft inflated line in it: from six o'clock up to the current temperature (or the
 * day's high on later days), blue turning yellow then orange. Page LEDs sit in the gap at six.
 */
internal fun DrawScope.drawHousing(pages: Int, page: Float, ring: Ring?) {
    val r = size.minDimension / 2f
    val c = center
    drawRect(Toy.housing)
    drawCircle(Brush.radialGradient(0.8f to Toy.bezel, 1f to Toy.housing, center = c, radius = r), r, c)

    val radius = r * RING
    val width = r * 0.055f
    trackArc(radius, width * 1.35f, Toy.seat)
    trackArc(radius, width, Toy.rib)
    if (ring != null) {
        val fill = ring.now ?: ring.high
        // Soft shadow under the line, then the line, then the rest of today's range, then a gloss.
        translate(r * 0.006f, r * 0.012f) { gaugeArc(fill, radius, width, alpha = 0.45f) }
        if (ring.now != null && ring.high > ring.now) gaugeArc(ring.high, radius, width * 0.55f, alpha = 0.35f, from = ring.now)
        gaugeArc(fill, radius, width)
        translate(-r * 0.004f, -r * 0.006f) {
            rotate(START - 90f, pivot = c) {
                drawArc(
                    Color.White.copy(alpha = 0.38f),
                    startAngle = 0f,
                    sweepAngle = SWEEP * fill,
                    useCenter = false,
                    topLeft = Offset(c.x - radius, c.y - radius),
                    size = Size(radius * 2, radius * 2),
                    style = Stroke(width * 0.26f, cap = StrokeCap.Round),
                )
            }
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
        val step = minOf(5f, (GAP - 12f) / (pages - 1))
        val span = (pages - 1) * step
        for (i in 0 until pages) {
            val angle = 180f + span / 2f - i * step
            val on = (1f - abs(page - i)).coerceIn(0f, 1f)
            drawCircle(lerp(Toy.ledOff, Toy.plateLit, on), r * (0.012f + 0.006f * on), polar(c, radius, angle))
        }
    }
}

/** The round marker for now, and the low/high chips. */
internal fun DrawScope.drawGaugeMarks(ring: Ring?) {
    if (ring == null) return
    val r = size.minDimension / 2f
    val c = center
    ring.now?.let { f ->
        val at = polar(c, r * RING, gaugeAngle(f))
        val hue = heat(f)
        drawCircle(Brush.radialGradient(listOf(hue.copy(alpha = 0.55f), hue.copy(alpha = 0f)), at, r * 0.1f), r * 0.1f, at)
        piece("marker:${r.toInt()}", at, markerClay, lift = 0.08f, shadowAlpha = 0.45f) { circlePath(Offset.Zero, r * 0.048f) }
        drawCircle(hue, r * 0.02f, at)
    }
    chip(polar(c, r * 0.80f, -150f), r, ring.lowLabel, up = false)
    chip(polar(c, r * 0.80f, 150f), r, ring.highLabel, up = true)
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
