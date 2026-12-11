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
import kotlin.math.min
import kotlin.math.sin

private class Theme(
    val field: Color,
    val player: Color,
    val traffic: List<Color>,
)

private val themes = listOf(
    Theme(Color(0xFFC9798A), Color(0xFF45297F), listOf(Color(0xFFF2EAE1), Color(0xFFEFC9A6), Color(0xFF5E6B77))),
    Theme(Color(0xFFBF211B), Color(0xFFF2EEE6), listOf(Color(0xFF3B1915), Color(0xFFF7D9A8), Color(0xFFF2EEE6))),
    Theme(Color(0xFF6C7A89), Color(0xFFE7B83C), listOf(Color(0xFFF1ECE2), Color(0xFF2E3A46), Color(0xFFD4664F))),
    Theme(Color(0xFF24282C), Color(0xFFD0443A), listOf(Color(0xFFEDE6DB), Color(0xFF6C7A89), Color(0xFFE7B83C))),
    Theme(Color(0xFFC4A379), Color(0xFF2C4640), listOf(Color(0xFFF6F1E6), Color(0xFF8B4A3A), Color(0xFF4E5A62))),
)

private val road = Color(0xFFF4F1EA)
private val tyre = Color(0xFF23252A)
private val glass = Color(0xFF1E2024)

private class RoadPoint(var x: Float, var y: Float)

private class Crumb(var x: Float, var y: Float, var vy: Float, var life: Float, val r: Float)

/**
 * The race, drawn as a poster: one flat colour fills the face, a pale road runs away behind the
 * car, and the car is the only thing with weight - a soft gradient and a cast shadow on a flat field.
 */
internal class RaceScene(private val game: RaceGame) {
    var reduceMotion = false
    var best = 0
    var onStart: () -> Unit = {}
    var haptic: (Boolean) -> Unit = {}

    private var lastPhase = CircuitPhase.HOME
    private var time = 0f
    private val crumbs = ArrayList<Crumb>()
    private val roadPoints = ArrayList<RoadPoint>()

    private val theme get() = themes[((game.seed ushr 3) % themes.size).toInt()]

    val playing get() = game.phase == CircuitPhase.PLAYING

    fun down(x: Float) { game.steerTo(x) }

    fun drag(x: Float) { game.steerTo(x) }

    fun tap() {
        when (game.phase) {
            CircuitPhase.HOME -> onStart()
            CircuitPhase.CRASHED -> if (game.crashTime > 0.45f) onStart()
            else -> {}
        }
    }

    fun scroll(dir: Int) { game.nudge(dir) }

    fun crash() {
        haptic(true)
        val t = theme
        repeat(10) {
            crumbs.add(
                Crumb(
                    game.x + (Math.random().toFloat() - 0.5f) * 0.1f,
                    RaceTrack.PLAYER_Y - (Math.random().toFloat() - 0.5f) * 0.06f,
                    0.12f + Math.random().toFloat() * 0.25f,
                    0.55f + Math.random().toFloat() * 0.3f,
                    0.005f + Math.random().toFloat() * 0.006f,
                )
            )
        }
        crumbs.add(Crumb(game.x, RaceTrack.PLAYER_Y, 0.05f, 0.5f, 0.05f))
    }

    fun update(dt: Float) {
        time += dt
        if (game.phase == CircuitPhase.PLAYING) {
            if (game.phase != lastPhase) roadPoints.clear()
            roadPoints.add(RoadPoint(game.x, RaceTrack.PLAYER_Y + 0.105f))
            val drift = game.speed * 0.62f * dt
            val it = roadPoints.iterator()
            while (it.hasNext()) {
                val p = it.next()
                p.y += drift
                if (p.y > 1.2f) it.remove()
            }
            while (roadPoints.size > 400) roadPoints.removeAt(0)
        } else if (game.phase == CircuitPhase.HOME) {
            roadPoints.clear()
        }
        lastPhase = game.phase
        val it = crumbs.iterator()
        while (it.hasNext()) {
            val c = it.next()
            c.life -= dt
            c.y += c.vy * dt
            if (c.life <= 0f) it.remove()
        }
    }

    // ------------------------------------------------------------------ drawing

    fun draw(scope: DrawScope) = with(scope) {
        val s = size.minDimension
        val t = theme
        drawRect(t.field)
        when (game.phase) {
            CircuitPhase.HOME -> {
                roadStub(s)
                car(s, 0.5f, 0.66f, t.player, RaceTrack.CAR_WIDTH, RaceTrack.CAR_LENGTH, 0f, true)
                play(s, 0.36f, 0.85f)
                if (best > 0) score(s, best, 0.05f, 0.185f, blend(t.player, t.field, 0.35f).copy(alpha = 0.45f))
            }
            else -> {
                for (c in crumbs) drawCircle(
                    Color.White.copy(alpha = min(1f, c.life * 1.4f) * 0.8f), c.r * s, Offset(c.x * s, c.y * s)
                )
                trail(s)
                for (c in game.traffic.sortedByDescending { it.distance }) {
                    val y = RaceTrack.PLAYER_Y - (c.distance - game.distance)
                    if (y < -0.22f || y > 1.12f) continue
                    val fade = (y / 0.12f).coerceIn(0f, 1f)
                    car(s, c.x, y, t.traffic[c.theme % t.traffic.size], RaceTrack.CAR_WIDTH, RaceTrack.CAR_LENGTH, 0f, false, fade)
                }
                val spin = if (game.phase == CircuitPhase.CRASHED) (game.crashTime / 0.6f).coerceIn(0f, 1f) else 0f
                car(
                    s, game.x, RaceTrack.PLAYER_Y + spin * 0.03f, t.player,
                    RaceTrack.CAR_WIDTH, RaceTrack.CAR_LENGTH,
                    if (game.phase == CircuitPhase.CRASHED) spin * 26f else game.lean * 7f, true,
                )
                if (game.phase == CircuitPhase.CRASHED) {
                    score(s, game.score, 0.062f, 0.24f, blend(t.player, t.field, 0.3f).copy(alpha = 0.7f))
                    play(s, 0.40f, (game.crashTime / 0.4f).coerceIn(0f, 1f) * 0.85f)
                }
            }
        }
    }

    private fun DrawScope.roadStub(s: Float) {
        val w = s * 0.135f
        drawRoundRect(
            road.copy(alpha = 0.94f), Offset(s * 0.5f - w / 2f, s * 0.775f), Size(w, s * 0.36f), CornerRadius(w * 0.14f),
        )
    }

    /** The road is the line the car has carved, so it bends with every turn. */
    private fun DrawScope.trail(s: Float) {
        val points = roadPoints
        if (points.size < 2) return
        val p = Path()
        p.moveTo(points[0].x * s, points[0].y * s)
        for (i in 0 until points.size - 1) {
            val a = points[i]
            val b = points[i + 1]
            p.quadraticTo(a.x * s, a.y * s, (a.x + b.x) / 2f * s, (a.y + b.y) / 2f * s)
        }
        val last = points.last()
        p.lineTo(last.x * s, last.y * s)
        drawPath(p, road.copy(alpha = 0.94f), style = Stroke(s * 0.135f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }

    private fun DrawScope.car(
        s: Float, xFrac: Float, yFrac: Float, colour: Color,
        wFrac: Float, hFrac: Float, angle: Float, hero: Boolean, fade: Float = 1f,
    ) {
        fun tint(c: Color) = c.copy(alpha = c.alpha * fade)
        val w = wFrac * s
        val h = hFrac * s
        val cx = xFrac * s
        val cy = yFrac * s
        val top = cy - h / 2f
        val bottom = cy + h / 2f
        val paintColour = tint(colour)
        val deep = tint(blend(colour, Color.Black, 0.30f))
        val lift = tint(blend(colour, Color.White, 0.30f))

        withTransform({ rotate(angle, Offset(cx, cy)) }) {
            // the shade the car throws on the road, soft and off to the side
            drawRoundRect(
                Color(0xFF000000).copy(alpha = (if (hero) 0.20f else 0.15f) * fade),
                Offset(cx - w * 0.5f + w * 0.10f, top + h * 0.06f),
                Size(w * 1.0f, h * 0.96f), CornerRadius(w * 0.34f),
            )
            for (side in listOf(-1f, 1f)) {
                drawRoundRect(tint(tyre), Offset(cx + side * w * 0.44f - w * 0.10f, top + h * 0.14f), Size(w * 0.20f, h * 0.15f), CornerRadius(w * 0.06f))
                drawRoundRect(tint(tyre), Offset(cx + side * w * 0.44f - w * 0.10f, bottom - h * 0.28f), Size(w * 0.20f, h * 0.17f), CornerRadius(w * 0.06f))
            }
            val body = Path().apply {
                moveTo(cx - w * 0.30f, top + h * 0.05f)
                quadraticTo(cx, top - h * 0.01f, cx + w * 0.30f, top + h * 0.05f)
                quadraticTo(cx + w * 0.46f, top + h * 0.14f, cx + w * 0.49f, cy + h * 0.12f)
                quadraticTo(cx + w * 0.50f, bottom - h * 0.06f, cx + w * 0.38f, bottom - h * 0.01f)
                quadraticTo(cx, bottom + h * 0.02f, cx - w * 0.38f, bottom - h * 0.01f)
                quadraticTo(cx - w * 0.50f, bottom - h * 0.06f, cx - w * 0.49f, cy + h * 0.12f)
                quadraticTo(cx - w * 0.46f, top + h * 0.14f, cx - w * 0.30f, top + h * 0.05f)
                close()
            }
            drawPath(body, Brush.verticalGradient(listOf(lift, paintColour, deep), startY = top, endY = bottom))
            // two pale stripes over the roof, as on the reference car
            if (hero) {
                for (side in listOf(-1f, 1f)) {
                    drawRoundRect(
                        Color(0xFFF7F4EE).copy(alpha = 0.93f * fade),
                        Offset(cx + side * w * 0.175f - w * 0.028f, top + h * 0.03f),
                        Size(w * 0.056f, h * 0.86f), CornerRadius(w * 0.028f),
                    )
                }
            }
            // the windscreen, tapered and dark
            val glassPath = Path().apply {
                moveTo(cx - w * 0.27f, top + h * 0.27f)
                quadraticTo(cx, top + h * 0.22f, cx + w * 0.27f, top + h * 0.27f)
                quadraticTo(cx + w * 0.21f, top + h * 0.44f, cx + w * 0.17f, top + h * 0.46f)
                lineTo(cx - w * 0.17f, top + h * 0.46f)
                quadraticTo(cx - w * 0.21f, top + h * 0.44f, cx - w * 0.27f, top + h * 0.27f)
                close()
            }
            drawPath(glassPath, tint(glass))
            // the roof behind it, a shade darker than the body
            drawRoundRect(
                tint(blend(colour, Color.Black, 0.10f)).copy(alpha = 0.65f * fade),
                Offset(cx - w * 0.18f, top + h * 0.47f), Size(w * 0.36f, h * 0.20f), CornerRadius(w * 0.09f),
            )
            // a thin specular line along the near flank, and the tail
            drawLine(Color.White.copy(alpha = 0.22f * fade), Offset(cx - w * 0.36f, top + h * 0.30f), Offset(cx - w * 0.38f, bottom - h * 0.16f), w * 0.03f, StrokeCap.Round)
            drawRoundRect(deep, Offset(cx - w * 0.34f, bottom - h * 0.06f), Size(w * 0.68f, h * 0.05f), CornerRadius(w * 0.02f))
        }
    }

    private fun blend(a: Color, b: Color, k: Float) = Color(
        a.red + (b.red - a.red) * k,
        a.green + (b.green - a.green) * k,
        a.blue + (b.blue - a.blue) * k,
        a.alpha,
    )

    private fun DrawScope.score(s: Float, value: Int, hFrac: Float, yFrac: Float, colour: Color) {
        val h = s * hFrac
        val stroke = Stroke(h * 0.15f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        var x = s * 0.5f - widthOf(value.toString(), h) / 2f
        for (ch in value.toString()) {
            val adv = Numerals.advance(ch, h)
            translate(x + adv / 2f, s * yFrac) { drawPath(Numerals.glyph(ch, h), colour, style = stroke) }
            x += adv + Numerals.gap(h)
        }
    }

    private fun widthOf(text: String, h: Float): Float =
        text.sumOf { Numerals.advance(it, h).toDouble() }.toFloat() + Numerals.gap(h) * (text.length - 1).coerceAtLeast(0)

    private fun DrawScope.play(s: Float, yFrac: Float, alpha: Float) {
        val r = s * 0.028f
        val y = s * yFrac
        val p = Path().apply {
            moveTo(s * 0.5f - r * 0.5f, y - r)
            lineTo(s * 0.5f + r, y)
            lineTo(s * 0.5f - r * 0.5f, y + r)
            close()
        }
        drawPath(p, Color.White.copy(alpha = alpha * 0.75f), style = Stroke(s * 0.012f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
