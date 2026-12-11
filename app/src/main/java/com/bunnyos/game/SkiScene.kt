package com.bunnyos.game

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import com.bunnyos.weather.Numerals
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

private val Snow = Color(0xFFFAFAF6)
private val TrailBlue = Color(0xFFB8E0F7)
private val ScoreBlue = Color(0xFFB8E0F7)
private val Pine = Color(0xFF4E9A55)
private val Trunk = Color(0xFF8F6244)
private val CastShadow = Color(0xFFD8D7D2)
private val Jacket = Color(0xFFFF5A1F)
private val Fur = Color(0xFFF6E8D2)
private val Pink = Color(0xFFFFB9C4)
private val Scarf = Color(0xFFFFD25C)
private val SkiInk = Color(0xFF2C2826)

private class Puff(var x: Float, var y: Float, var vy: Float, var life: Float, val r: Float)

/** A little four-point sparkle from the cartoon crash. */
private class Spark(var x: Float, var y: Float, var vx: Float, var vy: Float, var life: Float, val r: Float)

/**
 * The downhill, drawn flat and spare like the picture it came from: white snow, small pines with a
 * hard grey shadow to the right, and one thin blue line from the top of the screen down to the
 * skier. Positions are fractions of the screen edge.
 */
internal class SkiScene(private val game: SkiGame) {
    var reduceMotion = false
    var best = 0
    var onStart: () -> Unit = {}
    var haptic: (Boolean) -> Unit = {}

    private var time = 0f
    private var spray = 0f
    private val puffs = ArrayList<Puff>()
    private val sparks = ArrayList<Spark>()
    private val rng = Random(11)

    // ------------------------------------------------------------------ input

    fun down(x: Float) { game.steerTo(x) }

    fun drag(x: Float) { game.steerTo(x) }

    fun tap() {
        when (game.phase) {
            SkiPhase.HOME -> onStart()
            SkiPhase.CRASHED -> if (game.crashT > SkiTuning.CRASH_SECONDS) onStart()
            else -> {}
        }
    }

    fun scroll(dir: Int) { game.nudge(dir) }

    /** A small burst of powder where he went down. */
    fun burst(atX: Float) {
        repeat(6) {
            val angle = -2.6f + rng.nextFloat() * 1.8f
            sparks.add(
                Spark(
                    atX + (rng.nextFloat() - 0.5f) * 0.05f, SkiTuning.PLAYER_Y - 0.06f + (rng.nextFloat() - 0.5f) * 0.04f,
                    kotlin.math.cos(angle) * (0.10f + rng.nextFloat() * 0.12f), kotlin.math.sin(angle) * (0.10f + rng.nextFloat() * 0.12f),
                    1.1f + rng.nextFloat() * 0.5f, 0.012f + rng.nextFloat() * 0.008f,
                )
            )
        }
        repeat(6) {
            puffs.add(
                Puff(
                    atX + (rng.nextFloat() - 0.5f) * 0.09f, SkiTuning.PLAYER_Y + 0.02f + rng.nextFloat() * 0.03f,
                    -0.1f + rng.nextFloat() * 0.45f, 0.7f + rng.nextFloat() * 0.4f,
                    0.006f + rng.nextFloat() * 0.006f,
                )
            )
        }
    }

    // ------------------------------------------------------------------ simulation

    fun update(dt: Float) {
        time += dt
        if (!reduceMotion && game.phase == SkiPhase.PLAYING && abs(game.lean) > 0.45f) {
            spray -= dt
            if (spray <= 0f) {
                spray = 0.06f
                val side = if (game.lean > 0f) -1f else 1f
                puffs.add(
                    Puff(
                        game.x + side * 0.03f, SkiTuning.PLAYER_Y + 0.045f,
                        game.speed * (0.3f + rng.nextFloat() * 0.2f), 0.4f + rng.nextFloat() * 0.2f,
                        0.004f + rng.nextFloat() * 0.003f,
                    )
                )
            }
        }
        val it = puffs.iterator()
        while (it.hasNext()) {
            val p = it.next()
            p.life -= dt
            p.y += p.vy * dt
            if (p.life <= 0f) it.remove()
        }
        val sparksIt = sparks.iterator()
        while (sparksIt.hasNext()) {
            val sp = sparksIt.next()
            sp.life -= dt
            sp.x += sp.vx * dt
            sp.y += sp.vy * dt
            sp.vy += 0.35f * dt
            if (sp.life <= 0f) sparksIt.remove()
        }
    }

    // ------------------------------------------------------------------ drawing

    fun draw(scope: DrawScope) = with(scope) {
        val s = size.minDimension
        drawRect(Snow)
        when (game.phase) {
            SkiPhase.HOME -> home(s)
            else -> {
                trail(s)
                trees(s)
                for (p in puffs) drawCircle(Color.White.copy(alpha = min(1f, p.life * 1.6f)), p.r * s, Offset(p.x * s, p.y * s))
                skier(s)
                sparks(s)
                if (game.phase == SkiPhase.CRASHED) crashed(s) else score(s, game.score, 0.068f, 0.135f, ScoreBlue)
            }
        }
    }

    /** The line is drawn as one tapering brush stroke: a hair at the top, fat at the ski tips. */
    private fun DrawScope.trail(s: Float) {
        val pts = game.trail
        if (pts.size < 3) return
        val n = pts.size
        val soft = Path()
        soft.moveTo(pts[0].x * s, pts[0].y * s)
        for (i in 0 until n - 1) {
            val a = pts[i]
            val b = pts[i + 1]
            soft.lineTo((a.x + b.x) / 2f * s, (a.y + b.y) / 2f * s)
        }
        soft.lineTo(pts[n - 1].x * s, pts[n - 1].y * s)
        drawPath(soft, TrailBlue.copy(alpha = 0.22f), style = Stroke(s * 0.03f, cap = StrokeCap.Round, join = StrokeJoin.Round))

        for (i in 0 until n - 1) {
            val a = pts[i]
            val b = pts[i + 1]
            val t = i / (n - 1f)
            val width = (0.003f + 0.014f * t * t) * s
            drawLine(
                TrailBlue.copy(alpha = 0.2f + 0.8f * t), Offset(a.x * s, a.y * s), Offset(b.x * s, b.y * s),
                width, StrokeCap.Round,
            )
        }
        val last = pts.last()
        drawCircle(TrailBlue, s * 0.017f, Offset(last.x * s, last.y * s))
    }

    private fun DrawScope.trees(s: Float) {
        for (t in game.trees.sortedByDescending { it.d }) {
            val cy = SkiTuning.PLAYER_Y - (t.d - game.distance)
            if (cy < -0.2f || cy > 1.12f) continue
            pineTree(s, t.x, cy, t.size)
        }
    }

    /** A small pine at screen fractions ([xf], [yf]) with its hard grey shadow lying to the right. */
    private fun DrawScope.pineTree(s: Float, xf: Float, yf: Float, k: Float) {
        val u = s * 0.001f * k
        val x = xf * s
        val y = yf * s
        val shadow = Path().apply {
            moveTo(x + 4 * u, y - 2 * u)
            lineTo(x + 56 * u, y - 24 * u)
            quadraticTo(x + 76 * u, y - 30 * u, x + 78 * u, y - 18 * u)
            quadraticTo(x + 68 * u, y - 4 * u, x + 48 * u, y + 2 * u)
            lineTo(x + 6 * u, y + 5 * u)
            close()
        }
        drawPath(shadow, CastShadow)
        drawRoundRect(Trunk, Offset(x - 4 * u, y - 16 * u), Size(8 * u, 17 * u), CornerRadius(2 * u))
        pine(x, y - 15 * u, 54 * u, 70 * u)
        pine(x, y - 46 * u, 47 * u, 58 * u)
        pine(x, y - 72 * u, 40 * u, 43 * u)
    }

    /** One tier of the pine: a triangle whose base sits at [baseY], [h] tall, [w] wide. */
    private fun DrawScope.pine(x: Float, baseY: Float, h: Float, w: Float) {
        val p = Path().apply {
            moveTo(x, baseY - h)
            lineTo(x - w / 2f, baseY)
            lineTo(x + w / 2f, baseY)
            close()
        }
        drawPath(p, Pine)
    }

    private fun DrawScope.score(s: Float, value: Int, hFrac: Float, yFrac: Float, colour: Color) {
        val h = s * hFrac
        val stroke = Stroke(h * 0.17f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        var x = s * 0.5f - widthOf(value.toString(), h) / 2f
        for (ch in value.toString()) {
            val adv = Numerals.advance(ch, h)
            translate(x + adv / 2f, s * yFrac) { drawPath(Numerals.glyph(ch, h), colour, style = stroke) }
            x += adv + Numerals.gap(h)
        }
    }

    private fun widthOf(text: String, h: Float): Float =
        text.sumOf { Numerals.advance(it, h).toDouble() }.toFloat() + Numerals.gap(h) * (text.length - 1).coerceAtLeast(0)

    // ------------------------------------------------------------------ the skier

    private fun DrawScope.skier(s: Float) {
        val u = s * 0.001f
        val leanDeg = if (reduceMotion) 0f else game.lean * 13f
        val spin = if (game.phase == SkiPhase.CRASHED) (game.crashT / 0.55f).coerceIn(0f, 1f) else 0f
        val eased = 1f - (1f - spin) * (1f - spin)
        val rot = if (game.phase == SkiPhase.CRASHED) 360f * eased else leanDeg
        val settle = if (game.phase == SkiPhase.CRASHED) (1f - spin) * sin(game.crashT * 22f) * 0.06f else 0f
        val px = (if (game.phase == SkiPhase.HOME) 0.5f else game.x) * s
        val drop = if (game.phase == SkiPhase.CRASHED) min(game.crashT * 0.1f, 0.03f) else 0f
        val py = (SkiTuning.PLAYER_Y + drop) * s
        val bob = if (game.phase == SkiPhase.PLAYING && !reduceMotion) sin(time * 7.5f) * 1.4f * u else 0f

        withTransform({
            rotate(rot, Offset(px, py))
            scale(0.8f + settle, 0.8f - settle, Offset(px, py + 40 * u))
        }) {
            for (side in listOf(-1f, 1f)) {
                drawLine(SkiInk, Offset(px + side * 27 * u, py + 66 * u), Offset(px + side * 21 * u, py + 28 * u), 9 * u, StrokeCap.Round)
                drawRoundRect(SkiInk, Offset(px + side * 24 * u - 6 * u, py + 42 * u), Size(12 * u, 10 * u), CornerRadius(3 * u))
            }
            val body = Path().apply {
                moveTo(px - 25 * u, py + 44 * u + bob)
                quadraticTo(px - 27 * u, py + 4 * u + bob, px - 18 * u, py - 9 * u + bob)
                lineTo(px + 18 * u, py - 9 * u + bob)
                quadraticTo(px + 27 * u, py + 4 * u + bob, px + 25 * u, py + 44 * u + bob)
                close()
            }
            drawPath(body, Jacket)
            drawLine(Jacket, Offset(px - 21 * u, py + 4 * u + bob), Offset(px - 30 * u, py + 24 * u + bob), 10 * u, StrokeCap.Round)
            drawLine(Jacket, Offset(px + 21 * u, py + 4 * u + bob), Offset(px + 30 * u, py + 24 * u + bob), 10 * u, StrokeCap.Round)
            // the scarf, streaming away from the turn
            val away = if (leanDeg > 0f) -1f else 1f
            val flap = if (reduceMotion) 0f else sin(time * 9f) * 4 * u
            val scarf = Path().apply {
                moveTo(px, py - 6 * u + bob)
                quadraticTo(px + away * 22 * u, py + 4 * u + bob + flap, px + away * 42 * u, py + 14 * u + bob - flap * 0.6f)
            }
            drawPath(scarf, Scarf, style = Stroke(6 * u, cap = StrokeCap.Round))
            // ears behind, then the head over them
            val flick = if (reduceMotion) 0f else sin(time * 6f + 0.6f) * 2f * u
            val droop = if (game.phase == SkiPhase.CRASHED) eased else 0f
            val earTipY = (-88 + 26 * droop) * u
            val earFlop = 12 * droop * u
            drawLine(Fur, Offset(px - 10 * u, py - 32 * u + bob), Offset(px - 19 * u - leanDeg * 0.3f + flick - earFlop, py + earTipY + bob), 14 * u, StrokeCap.Round)
            drawLine(Fur, Offset(px + 10 * u, py - 32 * u + bob), Offset(px + 18 * u - leanDeg * 0.3f - flick + earFlop, py + earTipY + 4 * u + bob), 14 * u, StrokeCap.Round)
            drawLine(Pink, Offset(px - 10 * u, py - 36 * u + bob), Offset(px - 17 * u + flick - earFlop, py + earTipY + 12 * u + bob), 5 * u, StrokeCap.Round)
            drawLine(Pink, Offset(px + 10 * u, py - 36 * u + bob), Offset(px + 16 * u - flick + earFlop, py + earTipY + 15 * u + bob), 5 * u, StrokeCap.Round)
            drawCircle(Fur, 22 * u, Offset(px, py - 26 * u + bob))
        }
    }

    private fun DrawScope.sparks(s: Float) {
        for (sp in sparks) {
            val k = sp.life.coerceIn(0f, 1f)
            val r = sp.r * s * (0.6f + 0.6f * k)
            val c = Offset(sp.x * s, sp.y * s)
            val p = Path().apply {
                moveTo(c.x, c.y - r)
                quadraticTo(c.x + r * 0.18f, c.y - r * 0.18f, c.x + r, c.y)
                quadraticTo(c.x + r * 0.18f, c.y + r * 0.18f, c.x, c.y + r)
                quadraticTo(c.x - r * 0.18f, c.y + r * 0.18f, c.x - r, c.y)
                quadraticTo(c.x - r * 0.18f, c.y - r * 0.18f, c.x, c.y - r)
                close()
            }
            drawPath(p, Scarf.copy(alpha = k))
        }
    }

    // ------------------------------------------------------------------ screens

    private fun DrawScope.home(s: Float) {
        pineTree(s, 0.18f, 0.24f, 1f)
        pineTree(s, 0.82f, 0.18f, 0.9f)
        pineTree(s, 0.70f, 0.40f, 0.78f)
        skier(s)
        play(s, 0.84f, 1f)
        if (best > 0) score(s, best, 0.055f, 0.105f, ScoreBlue.copy(alpha = 0.65f))
    }

    private fun DrawScope.crashed(s: Float) {
        val appear = ((game.crashT - SkiTuning.CRASH_SECONDS) / 0.35f).coerceIn(0f, 1f)
        if (appear <= 0f) return
        score(s, game.score, 0.075f * appear, 0.24f, ScoreBlue)
        play(s, 0.84f, appear)
    }

    /** A small monoline play triangle: tap and ski again. */
    private fun DrawScope.play(s: Float, yFrac: Float, alpha: Float) {
        val r = s * 0.032f
        val y = s * yFrac
        val p = Path().apply {
            moveTo(s * 0.5f - r * 0.5f, y - r)
            lineTo(s * 0.5f + r, y)
            lineTo(s * 0.5f - r * 0.5f, y + r)
            close()
        }
        drawPath(p, TrailBlue.copy(alpha = alpha), style = Stroke(s * 0.013f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
