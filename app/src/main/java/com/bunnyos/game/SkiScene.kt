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

private val SnowTop = Color(0xFFFDFCF7)
private val SnowBottom = Color(0xFFEFEDE3)
private val TrailBlue = Color(0xFFA9D8F2)
private val ScoreBlue = Color(0xFF9FD2EE)
private val Pine = Color(0xFF4E9A57)
private val PineDeep = Color(0xFF3B7F45)
private val Trunk = Color(0xFF9A6B45)
private val CastShadow = Color(0xFFD6D4CD)
private val Jacket = Color(0xFFFF5A1F)
private val JacketDeep = Color(0xFFDD470F)
private val Fur = Color(0xFFFFFBF3)
private val Pink = Color(0xFFFFB3C0)
private val Scarf = Color(0xFFFFD25C)
private val SkiInk = Color(0xFF2C2826)
private val PoleGrey = Color(0xFFB8B2A6)

private class Puff(var x: Float, var y: Float, var vy: Float, var life: Float, val r: Float)

/**
 * Everything the downhill draws and feels: the snow, the line the skier leaves, the pines coming
 * up the hill, the little skier and the score. Positions are fractions of the screen edge, so it
 * scales from a 384 px watch to the 454 px emulator.
 */
internal class SkiScene(private val game: SkiGame) {
    var reduceMotion = false
    var best = 0
    var onStart: () -> Unit = {}
    var haptic: (Boolean) -> Unit = {}

    private var time = 0f
    private var spray = 0f
    private val puffs = ArrayList<Puff>()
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

    // ------------------------------------------------------------------ simulation

    /** A burst of powder where he went down. */
    fun burst(atX: Float) {
        repeat(9) {
            puffs.add(
                Puff(
                    atX + (rng.nextFloat() - 0.5f) * 0.1f, SkiTuning.PLAYER_Y + 0.02f + rng.nextFloat() * 0.04f,
                    -0.15f + rng.nextFloat() * 0.55f, 0.5f + rng.nextFloat() * 0.35f,
                    0.008f + rng.nextFloat() * 0.008f,
                )
            )
        }
    }

    fun update(dt: Float) {
        time += dt
        if (!reduceMotion && game.phase == SkiPhase.PLAYING) {
            spray -= dt
            if (abs(game.lean) > 0.3f && spray <= 0f) {
                spray = 0.035f
                val side = if (game.lean > 0f) -1f else 1f
                puffs.add(
                    Puff(
                        game.x + side * 0.028f, SkiTuning.PLAYER_Y + 0.045f,
                        game.speed * (0.35f + rng.nextFloat() * 0.2f),
                        0.45f + rng.nextFloat() * 0.2f, 0.006f + rng.nextFloat() * 0.005f,
                    )
                )
            }
        }
        val it = puffs.iterator()
        while (it.hasNext()) {
            val p = it.next()
            p.life -= dt
            p.y += p.vy * dt
            p.x += (if (p.r > 0.0085f) 1f else -1f) * dt * 0.02f
            if (p.life <= 0f) it.remove()
        }
    }

    // ------------------------------------------------------------------ drawing

    fun draw(scope: DrawScope) = with(scope) {
        val s = size.minDimension
        drawRect(Brush.verticalGradient(listOf(SnowTop, SnowBottom), startY = 0f, endY = size.height))
        if (game.phase != SkiPhase.HOME) {
            trail(s)
            trees(s)
            for (p in puffs) drawCircle(Color(0xFFCFE3F2).copy(alpha = min(1f, p.life * 2.2f)), p.r * s, Offset(p.x * s, p.y * s))
        }
        skier(s)
        when (game.phase) {
            SkiPhase.HOME -> home(s)
            SkiPhase.CRASHED -> crashed(s)
            SkiPhase.PLAYING -> score(s, game.score, 0.075f, 0.5f, 0.135f, ScoreBlue, centre = true)
        }
    }

    private fun DrawScope.trail(s: Float) {
        if (game.trail.size < 2) return
        val p = Path()
        var first = true
        for (pt in game.trail) {
            val o = Offset(pt.x * s, pt.y * s)
            if (first) { p.moveTo(o.x, o.y); first = false } else p.lineTo(o.x, o.y)
        }
        val fade = Brush.verticalGradient(
            0f to TrailBlue.copy(alpha = 0f),
            0.22f to TrailBlue.copy(alpha = 0f),
            0.42f to TrailBlue,
            startY = 0f, endY = size.height,
        )
        drawPath(p, fade, style = Stroke(s * 0.013f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }

    private fun DrawScope.trees(s: Float) {
        for (t in game.trees.sortedByDescending { it.d }) {
            val cy = SkiTuning.PLAYER_Y - (t.d - game.distance)
            if (cy < -0.22f || cy > 1.15f) continue
            pineTree(s, t.x, cy, t.size)
        }
    }

    /** A pine standing at screen fractions ([xf], [yf]) with its cast shadow to the right. */
    private fun DrawScope.pineTree(s: Float, xf: Float, yf: Float, k: Float) {
        val u = s * 0.001f
        val x = xf * s
        val y = yf * s
        val shadow = Path().apply {
            moveTo(x + 5 * u * k, y - 100 * u * k)
            lineTo(x + 88 * u * k, y + 16 * u * k)
            quadraticTo(x + 40 * u * k, y + 26 * u * k, x + 4 * u * k, y + 12 * u * k)
            close()
        }
        drawPath(shadow, CastShadow)
        withTransform({ scale(k, k, Offset(x, y)) }) {
            drawRoundRect(Trunk, Offset(x - 5 * u, y - 22 * u), Size(10 * u, 24 * u), CornerRadius(3 * u))
            pine(x, y - 18 * u, 150 * u, 46 * u)
            pine(x, y - 56 * u, 112 * u, 64 * u)
            pine(x, y - 92 * u, 76 * u, 82 * u)
        }
    }

    /** One layer of the pine: a soft triangle whose base sits at [baseY], [h] tall, [w] wide. */
    private fun DrawScope.pine(x: Float, baseY: Float, h: Float, w: Float) {
        val p = Path().apply {
            moveTo(x, baseY - h)
            quadraticTo(x - w * 0.18f, baseY - h * 0.42f, x - w / 2f, baseY)
            quadraticTo(x, baseY - 4f, x + w / 2f, baseY)
            quadraticTo(x + w * 0.18f, baseY - h * 0.42f, x, baseY - h)
            close()
        }
        drawPath(p, Pine)
        drawPath(p, PineDeep.copy(alpha = 0.35f), style = Stroke(1.2f))
    }

    private fun DrawScope.score(s: Float, value: Int, hFrac: Float, xFrac: Float, yFrac: Float, colour: Color, centre: Boolean = false) {
        val h = s * hFrac
        val stroke = Stroke(h * 0.2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        var x = if (centre) s * xFrac - widthOf(value.toString(), h) / 2f else s * xFrac
        for (ch in value.toString()) {
            val adv = Numerals.advance(ch, h)
            translate(x + adv / 2f, s * yFrac) { drawPath(Numerals.glyph(ch, h), colour, style = stroke) }
            x += adv + Numerals.gap(h)
        }
    }

    private fun DrawScope.skier(s: Float) {
        val u = s * 0.001f
        val playing = game.phase == SkiPhase.PLAYING
        val leanDeg = if (reduceMotion) 0f else game.lean * 15f
        val spin = if (game.phase == SkiPhase.CRASHED) (game.crashT / 0.7f).coerceIn(0f, 1f) else 0f
        val rot = if (game.phase == SkiPhase.CRASHED) 360f * spin * spin else leanDeg
        val px = (if (game.phase == SkiPhase.HOME) 0.5f else game.x) * s
        val drop = if (game.phase == SkiPhase.CRASHED) min(game.crashT * 0.14f, 0.05f) else 0f
        val py = (SkiTuning.PLAYER_Y + drop) * s
        val bob = if (playing && !reduceMotion) sin(time * 7.5f) * 1.8f * u else 0f

        // his shade on the snow
        withTransform({ scale(1f, 0.26f, Offset(px, py + 58 * u)) }) {
            drawCircle(Color(0xFFD9D6CD).copy(alpha = 0.55f), 34 * u, Offset(px, py + 58 * u))
        }
        withTransform({ rotate(rot, Offset(px, py)) }) {
            // poles trail behind the hands
            drawLine(PoleGrey, Offset(px - 36 * u, py + 20 * u + bob), Offset(px - 60 * u, py + 80 * u), 5 * u, StrokeCap.Round)
            drawLine(PoleGrey, Offset(px + 36 * u, py + 20 * u + bob), Offset(px + 60 * u, py + 80 * u), 5 * u, StrokeCap.Round)
            // skis, splayed a little and pointing down the hill
            for (side in listOf(-1f, 1f)) {
                drawLine(SkiInk, Offset(px + side * 27 * u, py + 58 * u), Offset(px + side * 18 * u, py - 36 * u), 13 * u, StrokeCap.Round)
                drawRoundRect(SkiInk, Offset(px + side * 27 * u - 10 * u, py + 34 * u), Size(20 * u, 14 * u), CornerRadius(5 * u))
            }
            // ears first, so the head sits over their roots
            val flick = if (reduceMotion) 0f else sin(time * 6f + 0.6f) * 3f * u
            val back = leanDeg * 0.35f * u
            ear(px - 15 * u, py - 38 * u + bob, px - 25 * u - back, py - 98 * u + bob, flick)
            ear(px + 15 * u, py - 38 * u + bob, px + 24 * u - back, py - 94 * u + bob, -flick)
            // the puffy jacket, rounded and wider at the hips
            val body = Path().apply {
                moveTo(px - 34 * u, py + 50 * u + bob)
                quadraticTo(px - 37 * u, py + 6 * u + bob, px - 27 * u, py - 8 * u + bob)
                lineTo(px + 27 * u, py - 8 * u + bob)
                quadraticTo(px + 37 * u, py + 6 * u + bob, px + 34 * u, py + 50 * u + bob)
                quadraticTo(px, py + 56 * u + bob, px - 34 * u, py + 50 * u + bob)
                close()
            }
            drawPath(body, Brush.verticalGradient(listOf(Jacket, JacketDeep), startY = py - 8 * u, endY = py + 52 * u))
            // arms
            drawLine(JacketDeep, Offset(px - 25 * u, py + 4 * u + bob), Offset(px - 38 * u, py + 22 * u + bob), 15 * u, StrokeCap.Round)
            drawLine(JacketDeep, Offset(px + 25 * u, py + 4 * u + bob), Offset(px + 38 * u, py + 22 * u + bob), 15 * u, StrokeCap.Round)
            // the scarf, streaming away from the turn
            val away = if (leanDeg > 0f) -1f else 1f
            val flap = if (reduceMotion) 0f else sin(time * 9f) * 5 * u
            val scarf = Path().apply {
                moveTo(px, py - 4 * u + bob)
                quadraticTo(px + away * 32 * u, py + 6 * u + bob + flap, px + away * 62 * u, py + 20 * u + bob - flap * 0.6f)
                quadraticTo(px + away * 66 * u, py + 26 * u + bob, px + away * 58 * u, py + 30 * u + bob)
            }
            drawPath(scarf, Scarf, style = Stroke(12 * u, cap = StrokeCap.Round))
            // head, the beanie over it, and the goggle strap across the back
            drawCircle(Fur, 28 * u, Offset(px, py - 30 * u + bob))
            drawCircle(Color(0xFFE7DFCE), 28 * u, Offset(px, py - 30 * u + bob), style = Stroke(1.6f))
            drawRoundRect(Brush.verticalGradient(listOf(Jacket, JacketDeep), startY = py - 52 * u, endY = py - 28 * u), Offset(px - 28 * u, py - 52 * u + bob), Size(56 * u, 24 * u), CornerRadius(11 * u))
            drawRoundRect(Fur, Offset(px - 28 * u, py - 33 * u + bob), Size(56 * u, 8 * u), CornerRadius(4 * u))
            drawRoundRect(SkiInk.copy(alpha = 0.9f), Offset(px - 27 * u, py - 27 * u + bob), Size(54 * u, 9 * u), CornerRadius(4.5f * u))
            drawRoundRect(TrailBlue, Offset(px + 6 * u, py - 25 * u + bob), Size(18 * u, 5 * u), CornerRadius(2.5f * u))
            drawCircle(Fur, 10 * u, Offset(px, py + 50 * u + bob))
        }
    }

    private fun DrawScope.ear(x0: Float, y0: Float, x1: Float, y1: Float, flick: Float) {
        drawLine(Fur, Offset(x0, y0), Offset(x1 + flick, y1), 15f, StrokeCap.Round)
        drawLine(Pink.copy(alpha = 0.75f), Offset(x0, y0 - 2f), Offset(x1 + flick * 0.8f, y1 + 8f), 6f, StrokeCap.Round)
    }

    private fun DrawScope.home(s: Float) {
        pineTree(s, 0.22f, 0.30f, 1.05f)
        pineTree(s, 0.79f, 0.22f, 0.92f)
        pineTree(s, 0.66f, 0.46f, 0.78f)
        chevron(s, 0.83f, 0.42f + 0.02f * (if (reduceMotion) 0f else sin(time * 2.6f)))
        if (best > 0) score(s, best, 0.055f, 0.5f, 0.105f, ScoreBlue.copy(alpha = 0.55f), centre = true)
    }

    private fun DrawScope.crashed(s: Float) {
        val appear = ((game.crashT - SkiTuning.CRASH_SECONDS) / 0.35f).coerceIn(0f, 1f)
        if (appear <= 0f) return
        score(s, game.score, 0.1f * appear, 0.5f, 0.24f, ScoreBlue, centre = true)
        chevron(s, 0.79f, (0.42f + 0.02f * (if (reduceMotion) 0f else sin(time * 2.6f))) * appear)
    }

    private fun widthOf(text: String, h: Float): Float =
        text.sumOf { Numerals.advance(it, h).toDouble() }.toFloat() + Numerals.gap(h) * (text.length - 1).coerceAtLeast(0)

    /** A soft downward chevron: tap and ski again. */
    private fun DrawScope.chevron(s: Float, yFrac: Float, alpha: Float) {
        val w = s * 0.05f
        val h = s * 0.05f
        val y = s * yFrac
        val p = Path().apply {
            moveTo(s * 0.5f - w, y - h)
            lineTo(s * 0.5f, y)
            lineTo(s * 0.5f + w, y - h)
        }
        drawPath(p, ScoreBlue.copy(alpha = alpha), style = Stroke(s * 0.018f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
