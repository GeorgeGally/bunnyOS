package com.bunnyos.weather

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

private val ZInk = Color(0xFF1E1B19)
private val Origin = Offset.Zero

/** 0 when the eyes are open, rising to 1 for a quick blink every few seconds. */
private fun blink(t: Float, seed: Float = 0f): Float {
    val a = (t + seed) % 4.3f
    val b = (t + seed) % 13f
    fun pulse(x: Float, at: Float) = (1f - abs(x - at) / 0.08f).coerceIn(0f, 1f)
    return maxOf(pulse(a, 0.1f), pulse(b, 0.42f))
}

private fun wave(t: Float, period: Float, phase: Float = 0f) = sin((t / period + phase) * 2f * PI.toFloat())

/** Smooth 0..1..0 hump over a loop, for things that appear and fade. */
private fun fade(p: Float) = (minOf(p / 0.18f, (1f - p) / 0.22f)).coerceIn(0f, 1f)

private fun Offset.plus(dx: Float, dy: Float) = Offset(x + dx, y + dy)

/**
 * Draws the clay weather character for [sky] in a box [w] wide centred on [c], at time [t]
 * seconds. [face] adds the bead-eyed face to the hero piece.
 */
internal fun DrawScope.drawSky(sky: Sky, c: Offset, w: Float, t: Float, face: Boolean = true) {
    val px = w.roundToInt()
    when (sky) {
        Sky.SUN -> sun(c, w, px, t, face)
        Sky.MOON -> moon(c, w, px, t, face)
        Sky.PEEK_SUN -> peekSun(c, w, px, t, face)
        Sky.PEEK_MOON -> peekMoon(c, w, px, t, face)
        Sky.CLOUD -> plainCloud(c, w, px, t, face)
        Sky.FOG -> fog(c, w, px, t, face)
        Sky.DRIZZLE -> rain(c, w, px, t, face, heavy = false)
        Sky.RAIN -> rain(c, w, px, t, face, heavy = true)
        Sky.SNOW -> snow(c, w, px, t, face)
        Sky.STORM -> storm(c, w, px, t, face)
        Sky.ASLEEP -> asleep(c, w, px, t)
    }
}

private fun rays(inner: Float, outer: Float, half: Float): Path = (0 until 10).map { k ->
    rayPath(Origin, k * 2f * PI.toFloat() / 10f, inner, outer, half)
}.reduce { acc, p -> Path().apply { op(acc, p, PathOperation.Union) } }

/** A sun: rays that wobble and breathe, a plump disc, a soft warm glow. */
private fun DrawScope.sunBody(at: Offset, w: Float, key: String, disc: Float, inner: Float, outer: Float, half: Float, t: Float, glow: Boolean) {
    if (glow) {
        drawCircle(Brush.radialGradient(listOf(Color(0x33FFC53D), Color(0x00FFC53D)), at, w * 0.62f), w * 0.62f, at)
    }
    rotate(wave(t, 6f) * 7f, pivot = at) {
        scale(1f + 0.025f * wave(t, 3.2f, 0.5f), pivot = at) {
            piece("rays$key", at, Clay.ray, lift = 0.03f, shadowAlpha = 0.16f) { rays(w * inner, w * outer, w * half) }
        }
    }
    scale(1f + wave(t, 3.2f, 0.25f) * 0.012f, pivot = at) {
        piece("sun$key", at, Clay.sun, lift = 0.07f) { circlePath(Origin, w * disc) }
    }
}

private fun DrawScope.sun(c: Offset, w: Float, px: Int, t: Float, face: Boolean) {
    val at = c.plus(0f, wave(t, 3.2f) * w * 0.012f)
    sunBody(at, w, "$px", 0.29f, 0.27f, 0.47f, 0.07f, t, glow = true)
    if (face) beadFace(at.plus(0f, w * 0.035f), w * 0.5f, blink(t))
}

private val STARS = listOf(Triple(0.33f, -0.30f, 0.085f), Triple(0.40f, 0.06f, 0.055f), Triple(-0.36f, -0.34f, 0.045f))

private fun DrawScope.star(at: Offset, w: Float, px: Int, r: Float, t: Float, phase: Float) {
    scale(0.82f + 0.18f * wave(t, 2.6f, phase), pivot = at) {
        piece("star$px:$r", at, Clay.star, lift = 0.05f, shadowAlpha = 0.14f) { starPath(Origin, r * w) }
    }
}

private fun DrawScope.moon(c: Offset, w: Float, px: Int, t: Float, face: Boolean) {
    val at = c.plus(-w * 0.03f, w * 0.02f)
    STARS.forEachIndexed { i, (sx, sy, sr) -> star(c.plus(sx * w, sy * w), w, px, sr, t, i * 0.33f) }
    rotate(wave(t, 5f) * 5f, pivot = at) {
        piece("moon$px", at, Clay.moon, lift = 0.07f) { moonPath(Origin, w * 0.36f) }
        if (face) beadFace(at.plus(-w * 0.12f, w * 0.10f), w * 0.34f, 0f, sleepy = true)
    }
}

private inline fun DrawScope.drift(c: Offset, w: Float, t: Float, block: DrawScope.(Offset) -> Unit) {
    block(c.plus(wave(t, 7f) * w * 0.035f, wave(t, 3.5f) * w * 0.01f))
}

private fun DrawScope.cloud(key: String, at: Offset, cw: Float, color: ClayColor) {
    piece("cloud$key:${cw.roundToInt()}", at, color, lift = 0.08f) { cloudPath(Origin, cw) }
}

private fun DrawScope.peekSun(c: Offset, w: Float, px: Int, t: Float, face: Boolean) {
    val hide = ((wave(t, 6f) + 1f) / 2f).let { it * it } * w * 0.07f
    sunBody(c.plus(w * 0.17f, -w * 0.15f + hide), w, "peek$px", 0.20f, 0.18f, 0.33f, 0.055f, t, glow = false)
    drift(c, w, t) { at ->
        cloud("white", at.plus(-w * 0.06f, w * 0.14f), w * 0.80f, Clay.cloud)
        if (face) beadFace(at.plus(-w * 0.06f, w * 0.17f), w * 0.40f, blink(t))
    }
}

private fun DrawScope.peekMoon(c: Offset, w: Float, px: Int, t: Float, face: Boolean) {
    val moonAt = c.plus(w * 0.12f, -w * 0.12f)
    star(c.plus(w * 0.40f, -w * 0.34f), w, px, 0.07f, t, 0f)
    rotate(wave(t, 5f) * 4f, pivot = moonAt) {
        piece("smallmoon$px", moonAt, Clay.moon, lift = 0.05f) { moonPath(Origin, w * 0.26f) }
    }
    drift(c, w, t) { at ->
        cloud("night", at.plus(-w * 0.06f, w * 0.15f), w * 0.80f, Clay.rainCloud)
        if (face) beadFace(at.plus(-w * 0.06f, w * 0.18f), w * 0.40f, 0f, sleepy = true)
    }
}

private fun DrawScope.plainCloud(c: Offset, w: Float, px: Int, t: Float, face: Boolean) {
    drift(c, w, t) { at ->
        cloud("white", at.plus(0f, w * 0.02f), w * 0.94f, Clay.cloud)
        if (face) beadFace(at.plus(0f, w * 0.06f), w * 0.46f, blink(t))
    }
}

private fun DrawScope.fog(c: Offset, w: Float, px: Int, t: Float, face: Boolean) {
    val cloudAt = c.plus(0f, -w * 0.12f)
    cloud("white", cloudAt, w * 0.86f, Clay.cloud)
    if (face) beadFace(cloudAt.plus(0f, w * 0.05f), w * 0.42f, 0f, sleepy = true)
    for (i in 0 until 3) {
        val half = w * (if (i == 1) 0.30f else 0.38f)
        val at = c.plus(wave(t, 5f, i * 0.37f) * w * 0.05f, w * (0.1675f + i * 0.09f))
        piece("fog$px:$i", at, Clay.fog, lift = 0.05f, shadowAlpha = 0.16f) { barPath(-half, -w * 0.0275f, half, w * 0.055f) }
    }
}

/** Pieces that fall from the cloud and fade, each on its own staggered loop. */
private fun DrawScope.fallers(c: Offset, w: Float, t: Float, count: Int, speed: Float, from: Float, to: Float, piece: DrawScope.(Offset, Float, Int) -> Unit) {
    val xs = when (count) {
        2 -> listOf(-0.16f, 0.16f)
        3 -> listOf(-0.24f, 0.02f, 0.26f)
        else -> listOf(-0.30f, -0.10f, 0.10f, 0.30f)
    }
    xs.forEachIndexed { i, fx ->
        val p = (t * speed + i * 0.37f + (i % 2) * 0.21f) % 1f
        val y = c.y + w * (from + (to - from) * p * p.coerceAtLeast(0.35f))
        piece(Offset(c.x + fx * w, y), fade(p), i)
    }
}

private fun DrawScope.rain(c: Offset, w: Float, px: Int, t: Float, face: Boolean, heavy: Boolean) {
    val cloudAt = c.plus(0f, -w * 0.13f)
    val h = w * (if (heavy) 0.19f else 0.15f)
    fallers(c, w, t, if (heavy) 3 else 2, if (heavy) 0.5f else 0.36f, 0.12f, 0.42f) { at, a, _ ->
        if (a > 0.02f) {
            scale(0.6f + 0.4f * a, pivot = at) {
                piece("drop$px:$heavy", at, Clay.drop, lift = 0.05f, shadowAlpha = 0.16f, alpha = a.coerceAtMost(1f)) { dropPath(Origin, h) }
            }
        }
    }
    drift(cloudAt, w, t) { at ->
        cloud("rain", at, w * 0.86f, Clay.rainCloud)
        if (face) beadFace(at.plus(0f, w * 0.05f), w * 0.42f, blink(t), happy = !heavy)
    }
}

private fun DrawScope.snow(c: Offset, w: Float, px: Int, t: Float, face: Boolean) {
    val cloudAt = c.plus(0f, -w * 0.13f)
    fallers(c, w, t, 4, 0.24f, 0.08f, 0.44f) { at, a, i ->
        if (a > 0.02f) {
            val r = w * (if (i % 2 == 0) 0.065f else 0.052f)
            val ball = at.plus(wave(t, 2.4f, i * 0.25f) * w * 0.03f, 0f)
            scale(0.6f + 0.4f * a, pivot = ball) {
                piece("snow$px:${i % 2}", ball, Clay.snow, lift = 0.06f, shadowAlpha = 0.16f, alpha = a.coerceAtMost(1f)) { circlePath(Origin, r) }
            }
        }
    }
    drift(cloudAt, w, t) { at ->
        cloud("white", at, w * 0.86f, Clay.cloud)
        if (face) beadFace(at.plus(0f, w * 0.05f), w * 0.42f, 0f, happy = true)
    }
}

private fun DrawScope.storm(c: Offset, w: Float, px: Int, t: Float, face: Boolean) {
    val cycle = t % 5f
    val flash = (1f - abs(cycle - 0.25f) / 0.25f).coerceIn(0f, 1f)
    if (flash > 0f) {
        val glowAt = c.plus(0f, w * 0.1f)
        drawCircle(Brush.radialGradient(listOf(Color(0xFFFFE27A).copy(alpha = 0.3f * flash), Color(0x00FFE27A)), glowAt, w * 0.7f), w * 0.7f, glowAt)
    }
    val boltAt = c.plus(w * 0.02f, w * 0.22f)
    rotate(wave(t, 1.8f) * 3f, pivot = boltAt.plus(0f, -w * 0.18f)) {
        scale(1f + 0.08f * flash, pivot = boltAt) {
            piece("bolt$px", boltAt, Clay.bolt, lift = 0.05f) { boltPath(Origin, w * 0.42f) }
        }
    }
    val shiver = flash * w * 0.008f
    drift(c.plus(shiver, -w * 0.15f), w, t) { at ->
        cloud("storm", at, w * 0.9f, Clay.stormCloud)
        if (face) beadFace(at.plus(0f, w * 0.05f), w * 0.44f, if (flash > 0.3f) 1f else blink(t))
    }
}

private fun DrawScope.asleep(c: Offset, w: Float, px: Int, t: Float) {
    val breathe = 1f + wave(t, 4.5f) * 0.02f
    val at = c.plus(-w * 0.04f, w * 0.08f)
    scale(breathe, 1f / breathe, pivot = at.plus(0f, w * 0.2f)) {
        cloud("sleep", at, w * 0.86f, Clay.sleepCloud)
        beadFace(at.plus(0f, w * 0.05f), w * 0.42f, 0f, sleepy = true)
    }
    for (k in 0 until 2) {
        val p = (t / 4f + k * 0.5f) % 1f
        zee(c.plus(w * (0.30f + 0.12f * p), -w * (0.12f + 0.30f * p)), w * (0.07f + 0.04f * p), ZInk.copy(alpha = 0.55f * fade(p)))
    }
}
