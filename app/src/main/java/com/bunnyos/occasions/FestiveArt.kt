package com.bunnyos.occasions

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/** The colours of the decorations. They take the system colour, deepened until it reads on the Friend's pale backdrop. */
internal object FestiveInk {
    private const val BACKDROP = 0xfff4e4
    private const val PLUM = 0x4c2739
    const val GOLD = 0xffe59a1c.toInt()
    const val CHERRY = 0xffe0485f.toInt()
    const val TEAL = 0xff2fa59a.toInt()
    const val SNOW = 0xffffffff.toInt()

    private fun luminance(c: Int): Double {
        fun lin(v: Int): Double { val x = v / 255.0; return if (x <= 0.03928) x / 12.92 else Math.pow((x + 0.055) / 1.055, 2.4) }
        return 0.2126 * lin((c shr 16) and 0xFF) + 0.7152 * lin((c shr 8) and 0xFF) + 0.0722 * lin(c and 0xFF)
    }

    /** Contrast of [c] against the backdrop, as WCAG counts it. */
    fun contrast(c: Int): Double = (luminance(BACKDROP) + .05) / (luminance(c) + .05)

    private fun mix(a: Int, b: Int, w: Float): Int {
        fun ch(shift: Int): Int { val from = (a shr shift) and 255; return (from + (((b shr shift) and 255) - from) * w).toInt() shl shift }
        return ch(16) or ch(8) or ch(0)
    }

    /** [accent] itself where it already stands out from the backdrop by 2.6 to 1, else the nearest deeper shade of it that does. */
    fun ink(accent: Int): Int {
        var w = 0f
        var c = accent and 0xFFFFFF
        while (contrast(c) < MIN_CONTRAST && w < 1f) { w += .06f; c = mix(accent and 0xFFFFFF, PLUM, w) }
        return c or (0xFF shl 24)
    }

    const val MIN_CONTRAST = 2.6
}

/** Where the little things sit: degrees clockwise from twelve, distance from the middle in dial radii, and size. */
private class Spot(val deg: Float, val r: Float, val s: Float)

// the two crescents beside the Friend, and the arcs above her shoulders; all inside the round dial's safe edge
private val SPOTS = listOf(
    Spot(-40f, .78f, .046f), Spot(38f, .80f, .036f), Spot(-78f, .79f, .050f), Spot(58f, .79f, .050f),
    Spot(-118f, .73f, .044f), Spot(97f, .78f, .044f), Spot(-150f, .66f, .030f), Spot(134f, .71f, .046f),
    Spot(-59f, .84f, .032f), Spot(77f, .85f, .030f), Spot(-98f, .84f, .030f), Spot(117f, .83f, .034f),
    Spot(-136f, .80f, .036f), Spot(152f, .70f, .030f),
)

private fun DrawScope.polar(deg: Float, r: Float): Offset {
    val a = deg * PI.toFloat() / 180f
    val radius = size.minDimension / 2f
    return Offset(center.x + radius * r * sin(a), center.y - radius * r * cos(a))
}

/** How far thing [i] of [n] has come, when they set off one after another while [settle] runs 0..1. */
private fun staged(settle: Float, i: Int, n: Int): Float {
    val p = ((settle * 1.7f - .7f * i / n.coerceAtLeast(1))).coerceIn(0f, 1f)
    return 1f - (1f - p).pow(3)
}

/**
 * The day's decoration behind the Friend. [settle] runs from 0 to 1 once as the page arrives (snow falls, lights come on,
 * balloons rise) and then everything is still: nothing here loops. [ground] lays the snow under the Friend's feet.
 */
internal fun DrawScope.occasionBackdrop(moment: Moment?, eggs: EggHunt.State, settle: Float, accent: Int, ground: Boolean = true) {
    val ink = Color(FestiveInk.ink(accent))
    val radius = size.minDimension / 2f
    when (moment?.occasion) {
        Occasion.FESTIVE -> snow(7, settle, ink, radius)
        Occasion.CHRISTMAS -> {
            if (ground) snowGround(radius, ink)
            fairyLights(settle, ink, radius)
            snow(SPOTS.size, settle, ink, radius)
        }
        Occasion.BIRTHDAY -> { confetti(settle, ink, radius); balloons(settle, ink, radius) }
        Occasion.NEW_YEAR -> { sparkles(ink, radius); fireworks(settle, ink, radius) }
        Occasion.HALLOWEEN -> { moon(radius); bats(settle, ink, radius) }
        Occasion.VALENTINES -> hearts(settle, ink, radius)
        Occasion.EASTER, null -> Unit
    }
    if (eggs.on || moment?.occasion == Occasion.EASTER) nest(eggs, settle, ink, radius)
}

private fun DrawScope.snow(count: Int, settle: Float, ink: Color, radius: Float) {
    for (i in 0 until count) {
        val spot = SPOTS[i]
        val p = staged(settle, i, count)
        val rest = polar(spot.deg, spot.r)
        val at = Offset(rest.x + sin(p * 7f + i) * radius * .04f * (1f - p), rest.y - (1f - p) * (rest.y + radius * .1f))
        flake(at, spot.s * radius, ink, i % 3 != 2)
    }
}

/** A six-armed flake, or a soft round one. */
internal fun DrawScope.flake(at: Offset, s: Float, ink: Color, armed: Boolean, alpha: Float = 1f) {
    if (!armed) {
        drawCircle(Color.White.copy(alpha = alpha), s * .62f, at)
        drawCircle(ink.copy(alpha = .7f * alpha), s * .62f, at, style = Stroke(s * .2f))
        return
    }
    // white under the colour, so a flake also reads where it crosses the Friend
    for (pass in 0..1) for (k in 0..2) {
        val a = k * PI.toFloat() / 3f
        val d = Offset(cos(a) * s, sin(a) * s)
        drawLine(if (pass == 0) Color.White.copy(alpha = .9f * alpha) else ink.copy(alpha = alpha), at - d, at + d, s * (if (pass == 0) .5f else .24f), StrokeCap.Round)
    }
    drawCircle(Color.White.copy(alpha = alpha), s * .2f, at)
}

private fun DrawScope.snowGround(radius: Float, ink: Color) {
    val top = center.y + radius * .6f
    val oval = Size(radius * 2.5f, radius * 1.1f)
    drawOval(ink.copy(alpha = .16f), Offset(center.x - oval.width / 2f, top - radius * .012f), oval)
    drawOval(Color.White, Offset(center.x - oval.width / 2f, top), oval)
}

private fun DrawScope.fairyLights(settle: Float, ink: Color, radius: Float) {
    val bulbs = 9
    val from = -66f
    val span = 132f
    // the wire sags a little between its pegs
    val wire = Path()
    val steps = (bulbs - 1) * 8
    for (k in 0..steps) {
        val u = k / steps.toFloat()
        val sag = abs(sin(u * (bulbs - 1) * PI.toFloat()))
        val p = polar(from + span * u, .925f - .03f * sag)
        if (k == 0) wire.moveTo(p.x, p.y) else wire.lineTo(p.x, p.y)
    }
    drawPath(wire, Color(0xff4c2739).copy(alpha = .45f), style = Stroke(radius * .008f, cap = StrokeCap.Round))
    for (i in 0 until bulbs) {
        // every bulb hangs under a peg, and they come on one by one
        val u = (i + .5f) / bulbs
        val deg = from + span * u
        val on = staged(settle, i, bulbs)
        val color = when (i % 4) { 1 -> Color(FestiveInk.GOLD); 3 -> Color(FestiveInk.TEAL); else -> ink }
        val peg = polar(deg, .925f)
        val w = radius * .058f
        val h = radius * .078f
        // they hang straight down, as lights do
        val at = Offset(peg.x, peg.y + h * .86f)
        run {
            drawRoundRect(Color(0xff4c2739).copy(alpha = .7f), Offset(at.x - w * .28f, at.y - h * .78f), Size(w * .56f, h * .4f), CornerRadius(w * .1f))
            drawOval(lerp(Color(0xffd9cfc4), color, on), Offset(at.x - w / 2f, at.y - h / 2f), Size(w, h))
            drawCircle(Color.White.copy(alpha = .75f * on), w * .13f, Offset(at.x - w * .16f, at.y - h * .14f))
        }
    }
}

private fun lerp(a: Color, b: Color, t: Float) = Color(
    a.red + (b.red - a.red) * t, a.green + (b.green - a.green) * t, a.blue + (b.blue - a.blue) * t, 1f,
)

private fun DrawScope.confetti(settle: Float, ink: Color, radius: Float) {
    val colors = listOf(ink, Color(FestiveInk.GOLD), Color(FestiveInk.TEAL), Color(FestiveInk.CHERRY))
    for (i in SPOTS.indices) {
        val spot = SPOTS[i]
        val p = staged(settle, i, SPOTS.size)
        val rest = polar(spot.deg + 9f, spot.r - .05f)
        val at = Offset(rest.x, rest.y - (1f - p) * (rest.y + radius * .1f))
        val w = radius * .05f
        rotate(i * 47f + (1f - p) * 300f, at) {
            drawRoundRect(colors[i % colors.size], Offset(at.x - w / 2f, at.y - w * .2f), Size(w, w * .4f), CornerRadius(w * .12f))
        }
    }
}

private fun DrawScope.balloons(settle: Float, ink: Color, radius: Float) {
    val them = listOf(Triple(-64f, .76f, ink), Triple(-92f, .80f, Color(FestiveInk.GOLD)), Triple(66f, .78f, Color(FestiveInk.CHERRY)), Triple(94f, .80f, Color(FestiveInk.TEAL)))
    for ((i, b) in them.withIndex()) {
        val p = staged(settle, i, them.size)
        val rest = polar(b.first, b.second)
        val at = Offset(rest.x, rest.y + (1f - p) * radius * 1.6f)
        val w = radius * .1f
        val h = radius * .125f
        val side = if (b.first < 0f) 1f else -1f
        val string = Path().apply {
            moveTo(at.x, at.y + h)
            quadraticTo(at.x + side * radius * .07f, at.y + h + radius * .16f, at.x + side * radius * .02f, at.y + h + radius * .34f)
        }
        drawPath(string, Color(0xff4c2739).copy(alpha = .4f), style = Stroke(radius * .007f, cap = StrokeCap.Round))
        drawOval(b.third, Offset(at.x - w, at.y - h), Size(w * 2f, h * 2f))
        drawPath(Path().apply { moveTo(at.x, at.y + h * .94f); lineTo(at.x - w * .2f, at.y + h * 1.16f); lineTo(at.x + w * .2f, at.y + h * 1.16f); close() }, b.third)
        drawOval(Color.White.copy(alpha = .5f), Offset(at.x - w * .55f, at.y - h * .62f), Size(w * .38f, h * .5f))
    }
}

/** A four-pointed sparkle. */
internal fun DrawScope.sparkle(at: Offset, s: Float, color: Color, alpha: Float = 1f) {
    val path = Path()
    for (k in 0 until 8) {
        val a = k * PI.toFloat() / 4f
        val r = if (k % 2 == 0) s else s * .3f
        val p = Offset(at.x + r * sin(a), at.y - r * cos(a))
        if (k == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
    }
    path.close()
    drawPath(path, color.copy(alpha = alpha))
}

private fun DrawScope.sparkles(ink: Color, radius: Float) {
    for (i in SPOTS.indices) {
        val spot = SPOTS[i]
        sparkle(polar(spot.deg, spot.r), spot.s * radius * 1.25f, if (i % 2 == 0) Color(FestiveInk.GOLD) else ink)
    }
}

/** A firework: rays flying out from [at] as [t] runs 0..1, fading as they go. */
internal fun DrawScope.firework(at: Offset, reach: Float, t: Float, color: Color, rays: Int = 12) {
    if (t <= 0f || t >= 1f) return
    val out = 1f - (1f - t).pow(3)
    val alpha = (1f - t).pow(1.4f)
    for (k in 0 until rays) {
        val a = k * 2f * PI.toFloat() / rays
        val dir = Offset(sin(a), -cos(a) + .25f * t)
        drawLine(color.copy(alpha = alpha), at + dir * (reach * out * .55f), at + dir * (reach * out), reach * .07f, StrokeCap.Round)
        drawCircle(color.copy(alpha = alpha), reach * .05f, at + dir * (reach * out * 1.08f))
    }
}

private fun DrawScope.fireworks(settle: Float, ink: Color, radius: Float) {
    firework(polar(-52f, .68f), radius * .3f, (settle * 1.5f).coerceAtMost(1f), Color(FestiveInk.GOLD))
    firework(polar(54f, .7f), radius * .28f, ((settle - .25f) * 1.6f).coerceIn(0f, 1f), ink)
    firework(polar(-104f, .78f), radius * .2f, ((settle - .45f) * 1.9f).coerceIn(0f, 1f), Color(FestiveInk.CHERRY))
}

private fun DrawScope.moon(radius: Float) {
    val at = polar(-46f, .76f)
    val r = radius * .1f
    val crescent = Path().apply {
        addOval(androidx.compose.ui.geometry.Rect(at.x - r, at.y - r, at.x + r, at.y + r))
    }
    val bite = Path().apply {
        addOval(androidx.compose.ui.geometry.Rect(at.x - r * .5f, at.y - r * 1.15f, at.x + r * 1.5f, at.y + r * .85f))
    }
    drawPath(Path.combine(androidx.compose.ui.graphics.PathOperation.Difference, crescent, bite), Color(FestiveInk.GOLD))
}

/** A little bat, wings out. */
internal fun DrawScope.bat(at: Offset, s: Float, color: Color, alpha: Float = 1f) {
    val path = Path().apply {
        moveTo(at.x, at.y - s * .18f)
        for (side in listOf(1f, -1f)) {
            moveTo(at.x, at.y - s * .2f)
            quadraticTo(at.x + side * s * .55f, at.y - s * .75f, at.x + side * s, at.y - s * .1f)
            quadraticTo(at.x + side * s * .78f, at.y - s * .12f, at.x + side * s * .66f, at.y + s * .22f)
            quadraticTo(at.x + side * s * .45f, at.y - s * .05f, at.x + side * s * .3f, at.y + s * .3f)
            quadraticTo(at.x + side * s * .14f, at.y + s * .1f, at.x, at.y + s * .38f)
            close()
        }
    }
    drawPath(path, color.copy(alpha = alpha))
    drawCircle(color.copy(alpha = alpha), s * .2f, Offset(at.x, at.y - s * .1f))
    for (side in listOf(1f, -1f)) drawCircle(color.copy(alpha = alpha), s * .08f, Offset(at.x + side * s * .13f, at.y - s * .3f))
}

private fun DrawScope.bats(settle: Float, ink: Color, radius: Float) {
    val them = listOf(Triple(42f, .8f, .1f), Triple(74f, .82f, .075f), Triple(-84f, .8f, .085f), Triple(-118f, .78f, .06f))
    for ((i, b) in them.withIndex()) {
        val p = staged(settle, i, them.size)
        val rest = polar(b.first, b.second)
        val side = if (b.first < 0f) -1f else 1f
        bat(Offset(rest.x + side * (1f - p) * radius, rest.y - sin(p * PI.toFloat()) * radius * .12f), b.third * radius, ink)
    }
}

/** A heart with its point at the bottom, [s] wide from the middle. */
internal fun DrawScope.heart(at: Offset, s: Float, color: Color, alpha: Float = 1f) {
    val path = Path().apply {
        moveTo(at.x, at.y + s)
        cubicTo(at.x - s * 1.5f, at.y - s * .1f, at.x - s * .8f, at.y - s * 1.2f, at.x, at.y - s * .45f)
        cubicTo(at.x + s * .8f, at.y - s * 1.2f, at.x + s * 1.5f, at.y - s * .1f, at.x, at.y + s)
        close()
    }
    drawPath(path, color.copy(alpha = alpha))
}

private fun DrawScope.hearts(settle: Float, ink: Color, radius: Float) {
    val count = 9
    for (i in 0 until count) {
        val spot = SPOTS[i]
        val p = staged(settle, i, count)
        val rest = polar(spot.deg, spot.r)
        heart(Offset(rest.x, rest.y + (1f - p) * radius * .5f), spot.s * radius * 1.25f, if (i % 2 == 0) Color(FestiveInk.CHERRY) else ink, p)
    }
}

/** A painted egg, [s] its half-height; [kind] picks its colours. */
internal fun DrawScope.egg(at: Offset, s: Float, kind: Int, ink: Color, alpha: Float = 1f) {
    val shell = listOf(Color(0xff9adfd0), Color(0xffffc04e), Color(0xffff8fb0), Color(0xffc8b0ff), Color(0xfffff0a8))[kind.mod(5)]
    val w = s * .76f
    val path = Path().apply {
        moveTo(at.x, at.y - s)
        cubicTo(at.x + w * .9f, at.y - s, at.x + w * 1.25f, at.y + s, at.x, at.y + s)
        cubicTo(at.x - w * 1.25f, at.y + s, at.x - w * .9f, at.y - s, at.x, at.y - s)
        close()
    }
    drawPath(path, shell.copy(alpha = alpha))
    drawPath(path, ink.copy(alpha = .55f * alpha), style = Stroke(s * .09f))
    // one belt of the system colour and two dots
    drawLine(ink.copy(alpha = .8f * alpha), Offset(at.x - w * .82f, at.y + s * .18f), Offset(at.x + w * .82f, at.y + s * .18f), s * .16f, StrokeCap.Round)
    drawCircle(Color.White.copy(alpha = .9f * alpha), s * .1f, Offset(at.x - w * .3f, at.y - s * .32f))
    drawCircle(Color.White.copy(alpha = .9f * alpha), s * .1f, Offset(at.x + w * .25f, at.y - s * .45f))
}

/** Easter week: grass in the two low corners, holding the eggs found so far. */
private fun DrawScope.nest(eggs: EggHunt.State, settle: Float, ink: Color, radius: Float) {
    val places = listOf(-128f to .76f, 126f to .76f, -144f to .7f, 142f to .7f, -112f to .84f)
    val found = EggHunt.PAGES.filter { it in eggs.found }
    for ((i, _) in found.withIndex()) {
        val (deg, r) = places[i]
        val p = staged(settle, i, places.size)
        val at = polar(deg, r)
        egg(Offset(at.x, at.y - (1f - p) * radius * .18f), radius * .075f, EggHunt.PAGES.indexOf(found[i]), ink)
    }
    val green = Color(0xff3f9a5a)
    for (side in listOf(-1f, 1f)) for (k in 0..8) {
        val deg = side * (108f + k * 5.2f)
        val foot = polar(deg, .9f - .016f * abs(k - 4))
        val lean = side * (k - 4) * radius * .008f
        drawLine(green.copy(alpha = if (k % 2 == 0) 1f else .75f), foot, Offset(foot.x + lean, foot.y - radius * (.07f + .025f * (k % 3))), radius * .016f, StrokeCap.Round)
    }
}

/**
 * The surprise that flies out of the hat: [t] runs 0..1 once. Snow for Christmas, confetti for a birthday, fireworks for the
 * New Year, hearts, bats and little eggs.
 */
internal fun DrawScope.occasionBurst(occasion: Occasion, t: Float, accent: Int) {
    if (t <= 0f || t >= 1f) return
    val ink = Color(FestiveInk.ink(accent))
    val radius = size.minDimension / 2f
    if (occasion == Occasion.NEW_YEAR) {
        firework(polar(-30f, .5f), radius * .42f, (t * 1.5f).coerceAtMost(1f), Color(FestiveInk.GOLD), 14)
        firework(polar(40f, .55f), radius * .36f, ((t - .18f) * 1.6f).coerceIn(0f, 1f), ink, 12)
        firework(polar(-80f, .62f), radius * .3f, ((t - .36f) * 1.6f).coerceIn(0f, 1f), Color(FestiveInk.CHERRY), 10)
        firework(polar(88f, .6f), radius * .3f, ((t - .46f) * 1.8f).coerceIn(0f, 1f), Color(FestiveInk.TEAL), 10)
        return
    }
    val from = Offset(center.x, center.y - radius * .5f)
    val colors = listOf(ink, Color(FestiveInk.GOLD), Color(FestiveInk.TEAL), Color(FestiveInk.CHERRY))
    val n = 30
    val alpha = ((1f - t) * 3f).coerceAtMost(1f)
    for (i in 0 until n) {
        // a fountain: up and out, then down again
        val a = (i * 137.5f % 360f) * PI.toFloat() / 180f
        val speed = .55f + (i * 53 % 100) / 100f * .75f
        val vx = sin(a) * speed * .8f
        val vy = -abs(cos(a)) * speed - .25f
        val at = Offset(from.x + vx * t * radius, from.y + (vy * t + 1.5f * t * t) * radius)
        val s = radius * (.026f + (i % 4) * .007f)
        when (occasion) {
            Occasion.CHRISTMAS, Occasion.FESTIVE -> flake(at, s, ink, i % 3 != 2, alpha)
            Occasion.BIRTHDAY -> rotate(i * 40f + t * 500f, at) {
                drawRoundRect(colors[i % 4].copy(alpha = alpha), Offset(at.x - s, at.y - s * .4f), Size(s * 2f, s * .8f), CornerRadius(s * .2f))
            }
            Occasion.VALENTINES -> heart(at, s, if (i % 2 == 0) Color(FestiveInk.CHERRY) else ink, alpha)
            Occasion.HALLOWEEN -> bat(at, s * 1.7f, ink, alpha)
            Occasion.EASTER -> egg(at, s * 1.2f, i, ink, alpha)
            Occasion.NEW_YEAR -> Unit
        }
    }
}

/**
 * The clock's share of the day: six small marks round the top of the dial, between the hours, where no face draws anything.
 * Each sits on white, so it reads on a light face and a dark one. Still; nothing here moves.
 */
internal fun DrawScope.occasionRim(occasion: Occasion, accent: Int) {
    val ink = Color(FestiveInk.ink(accent))
    val radius = size.minDimension / 2f
    val s = radius * .036f
    for ((i, deg) in listOf(-75f, -45f, -15f, 15f, 45f, 75f).withIndex()) {
        val at = polar(deg, .915f)
        val other = if (i % 2 == 0) ink else Color(FestiveInk.GOLD)
        when (occasion) {
            Occasion.CHRISTMAS, Occasion.FESTIVE -> flake(at, s, ink, i % 2 == 0)
            Occasion.BIRTHDAY -> { drawCircle(Color.White, s * .95f, at); drawCircle(listOf(ink, Color(FestiveInk.GOLD), Color(FestiveInk.TEAL))[i % 3], s * .7f, at) }
            Occasion.NEW_YEAR -> { sparkle(at, s * 1.7f, Color.White); sparkle(at, s * 1.25f, other) }
            Occasion.VALENTINES -> { heart(at, s * 1.15f, Color.White); heart(at, s * .85f, if (i % 2 == 0) Color(FestiveInk.CHERRY) else ink) }
            Occasion.HALLOWEEN -> { drawCircle(Color.White.copy(alpha = .85f), s * 1.5f, at); bat(at, s * 1.35f, Color(0xff4c2739)) }
            Occasion.EASTER -> { drawOval(Color.White, Offset(at.x - s * 1.15f, at.y - s * 1.4f), Size(s * 2.3f, s * 2.8f)); egg(at, s * 1.15f, i, ink) }
        }
    }
}

/** The clock page's way in. */
internal object Rim {
    /** Off: every watch face stays plain on special days. */
    val shown = false

    fun DrawScope.draw(occasion: Occasion, accent: Int) = occasionRim(occasion, accent)
}
