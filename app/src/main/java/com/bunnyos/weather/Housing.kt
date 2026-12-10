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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** The compass family palette: cream moulded dial, charcoal ink. */
internal object Toy {
    val plate = Color(0xFFF2ECE1)
    val plateLit = Color(0xFFFBF8F2)
    val plateShade = Color(0xFFDCD3C4)
    val groove = Color(0xFFE3D9C8)
    val ink = Color(0xFF1E1B19)
}

/** Fraction of the screen radius used by page content, inside the gauge ring. */
internal const val PLATE = 0.85f

private fun polar(c: Offset, radius: Float, degrees: Float): Offset {
    val a = Math.toRadians(degrees.toDouble())
    return Offset(c.x + radius * sin(a).toFloat(), c.y - radius * cos(a).toFloat())
}

/** Fixed Celsius colour scale, a normal temperature gradient: blue, cyan, green, yellow, orange, red. */
private val SCALE = listOf(
    -5f to Color(0xFF2F5FE0),
    7f to Color(0xFF22BFE3),
    15f to Color(0xFF55C95B),
    22f to Color(0xFFFFD23F),
    29f to Color(0xFFFF8A1E),
    38f to Color(0xFFE8322A),
)

/**
 * The colour of a temperature in Celsius: blue at -5 and below, cyan around 7, green around 15,
 * yellow around 22, orange around 29, red from 38.
 */
internal fun tempColor(celsius: Float): Color {
    if (celsius <= SCALE.first().first) return SCALE.first().second
    if (celsius >= SCALE.last().first) return SCALE.last().second
    val i = SCALE.indexOfFirst { it.first >= celsius }
    val (t0, c0) = SCALE[i - 1]
    val (t1, c1) = SCALE[i]
    return lerp(c0, c1, (celsius - t0) / (t1 - t0))
}

private fun clayOf(c: Color) = ClayColor(lerp(c, Color.White, 0.45f), c, lerp(c, Color.Black, 0.22f))

/**
 * The gauge for one page, in Celsius. The ring's scale runs from [min] at six o'clock,
 * clockwise round the dial, to [max]; [fill] is how far the solid line reaches.
 */
internal data class Ring(val min: Int, val max: Int, val fill: Int, val now: Int?, val low: Int, val high: Int) {
    fun fraction(t: Int) = ((t - min).toFloat() / (max - min).coerceAtLeast(1)).coerceIn(0f, 1f)
    fun temperatureAt(f: Float) = min + f * (max - min)
}

/** The gauge leaves a gap at six o'clock for the page dots. */
private const val GAP = 40f
private const val SWEEP = 360f - GAP
private const val START = 180f + GAP / 2f
internal const val RING = 0.93f

/** Compass-style angle (0 at twelve, clockwise) for a gauge fraction. */
private fun gaugeAngle(fraction: Float) = START + SWEEP * fraction.coerceIn(0f, 1f)

/** Arc from fraction [from] to [to], each point coloured by the temperature it stands for. */
private fun DrawScope.gaugeArc(ring: Ring, from: Float, to: Float, radius: Float, width: Float, alpha: Float = 1f) {
    if (to <= from) return
    val c = center
    val s = SWEEP / 360f
    val steps = 12
    val stops = (0..steps).map { k ->
        val f = k / steps.toFloat()
        (f * s) to tempColor(ring.temperatureAt(f)).copy(alpha = alpha)
    } + (1f to tempColor(ring.temperatureAt(0f)).copy(alpha = alpha))
    // Sweep gradients start at three o'clock; turn the canvas so the gauge start sits at zero.
    rotate(START - 90f, pivot = c) {
        drawArc(
            Brush.sweepGradient(*stops.toTypedArray(), center = c),
            startAngle = SWEEP * from,
            sweepAngle = SWEEP * (to - from),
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
 * The moulded cream dial, edge to edge, with a soft groove just inside the rim. A solid
 * rounded line fills the groove from six o'clock up to now (or the day's high), each point in
 * the colour of the temperature it stands for. Page dots sit in the gap at six.
 */
internal fun DrawScope.drawDial(pages: Int, page: Float, ring: Ring?) {
    val r = size.minDimension / 2f
    val c = center
    drawRect(Toy.plateShade)
    drawCircle(
        Brush.radialGradient(
            0f to Toy.plateLit,
            0.5f to Toy.plate,
            1f to Toy.plateShade,
            center = Offset(c.x - r * 0.37f, c.y - r * 0.49f),
            radius = r * 1.69f,
        ),
        r,
        c,
    )
    drawCircle(Brush.radialGradient(0.9f to Color.Transparent, 1f to Toy.ink.copy(alpha = 0.18f), center = c, radius = r), r, c)

    val radius = r * RING
    val width = r * 0.095f
    // The groove: a darker channel with a hint of shadow on its upper lip.
    translate(0f, -r * 0.004f) { trackArc(radius, width * 1.15f, Toy.ink.copy(alpha = 0.07f)) }
    trackArc(radius, width * 1.05f, Toy.groove)
    if (ring != null) {
        val fill = ring.fraction(ring.fill)
        translate(r * 0.004f, r * 0.009f) { gaugeArc(ring, 0f, fill, radius, width, alpha = 0.22f) }
        gaugeArc(ring, 0f, fill, radius, width)
        translate(-r * 0.003f, -r * 0.005f) {
            rotate(START - 90f, pivot = c) {
                drawArc(
                    Color.White.copy(alpha = 0.45f),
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

    if (pages > 1) {
        val step = minOf(5f, (GAP - 12f) / (pages - 1))
        val span = (pages - 1) * step
        for (i in 0 until pages) {
            val angle = 180f + span / 2f - i * step
            val on = (1f - abs(page - i)).coerceIn(0f, 1f)
            drawCircle(Toy.ink.copy(alpha = 0.18f + 0.55f * on), r * (0.011f + 0.005f * on), polar(c, radius, angle))
        }
    }
}

/** The round marker for now. */
internal fun DrawScope.drawGaugeMarks(ring: Ring?) {
    if (ring == null) return
    val r = size.minDimension / 2f
    val c = center
    ring.now?.let { now ->
        val at = polar(c, r * RING, gaugeAngle(ring.fraction(now)))
        val hue = tempColor(now.toFloat())
        piece("marker:${r.toInt()}", at, markerClay, lift = 0.08f, shadowAlpha = 0.35f) { circlePath(Offset.Zero, r * 0.06f) }
        drawCircle(hue, r * 0.03f, at)
    }
}

private val markerClay = ClayColor(Color(0xFFFFFFFF), Color(0xFFF6F1E8), Color(0xFFCFC6B6))

internal const val CHIP_W = 0.26f
internal const val CHIP_H = 0.135f

/** Where the inside edge of the ring sits, as a fraction of the screen radius. */
internal const val RING_INNER = RING - 0.095f / 2f

/** Width of a chip for [value]: wide enough for the arrow and digits, never narrower than [CHIP_W]. */
internal fun chipWidth(value: Int, r: Float): Float {
    val h = r * CHIP_H
    val content = h * 0.17f * 2f + h * 0.12f + Numerals.width(value.toString(), h * 0.55f)
    return maxOf(r * CHIP_W, content + h * 0.8f)
}

/** A little inflated pill holding the low or high, in that temperature's colour, with an arrow. */
internal fun DrawScope.chip(at: Offset, r: Float, value: Int, up: Boolean) {
    val h = r * CHIP_H
    val w = chipWidth(value, r)
    val hue = tempColor(value.toFloat())
    piece("chip:${r.toInt()}:${w.toInt()}:${hue.toArgb()}", at, clayOf(hue), lift = 0.08f, shadowAlpha = 0.3f) {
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
    // Dark ink on the light yellows, white on the deeper colours.
    val ink = if (hue.luminance() > 0.5f) Toy.ink else Color.White
    drawPath(tri, ink, style = Stroke(arrow * 0.5f, join = StrokeJoin.Round))
    drawPath(tri, ink)
    temperature(value, Offset(at.x + total / 2f - dw / 2f, at.y), text, ink, null)
}
