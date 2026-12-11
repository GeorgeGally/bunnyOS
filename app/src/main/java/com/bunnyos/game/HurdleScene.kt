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
import kotlin.math.sin

private class Track(val field: Color, val line: Color, val jerseys: List<Color>, val skin: Color)

private val tracks = listOf(
    Track(Color(0xFFD0661F), Color(0xFFF7EFDF), listOf(Color(0xFF23303A), Color(0xFFF4E9D6), Color(0xFF3F6F4E)), Color(0xFFD9A07B)),
    Track(Color(0xFF1C5F87), Color(0xFFF1F4F1), listOf(Color(0xFFE4572F), Color(0xFFF7EEDC), Color(0xFF22303A)), Color(0xFFC98B62)),
    Track(Color(0xFF57704F), Color(0xFFF4EFE2), listOf(Color(0xFFE9C25A), Color(0xFFF2E7D6), Color(0xFF2A3A33)), Color(0xFFCE9670)),
)

/**
 * The hurdles, drawn from above in the flat-track style of the race poster: one washed field, thin
 * lane lines, low-poly runners with long cast shadows, and white hurdles laid across the lane.
 */
internal class HurdleScene(private val game: HurdleGame) {
    var reduceMotion = false
    var best = 0
    var onStart: () -> Unit = {}
    var haptic: (Boolean) -> Unit = {}

    private var time = 0f

    private val track get() = tracks[((game.seed ushr 5) % tracks.size).toInt()]

    // ------------------------------------------------------------------ input

    fun tap() {
        when (game.phase) {
            HurdlePhase.HOME -> onStart()
            HurdlePhase.CRASHED -> if (game.crashT > 0.6f) onStart()
            else -> if (!game.jumping) {
                game.tap()
                haptic(false)
            }
        }
    }

    fun update(dt: Float) { time += dt }

    fun crash() = haptic(true)

    // ------------------------------------------------------------------ drawing

    fun draw(scope: DrawScope) = with(scope) {
        val s = size.minDimension
        val t = track
        drawRect(t.field)
        lanes(s, t)
        when (game.phase) {
            HurdlePhase.HOME -> {
                hurdles(s, t, home = true)
                runner(s, 0.5f, HurdleTrack.PLAYER_Y - 0.02f, 1f, t.jerseys[0], t.skin, 0f, 0f)
                play(s, 0.86f, 1f)
                if (best > 0) score(s, best, 0.05f, 0.10f, Color.White.copy(alpha = 0.5f))
            }
            else -> {
                hurdles(s, t, home = false)
                rivals(s, t)
                runner(
                    s, 0.5f, HurdleTrack.PLAYER_Y, 1f, t.jerseys[0], t.skin,
                    game.height, game.lean(),
                )
                if (game.phase == HurdlePhase.CRASHED) {
                    val appear = (game.crashT / 0.4f).coerceIn(0f, 1f)
                    score(s, game.cleared, 0.085f * appear, 0.18f, Color.White.copy(alpha = 0.88f))
                    play(s, 0.86f, appear * 0.9f)
                }
            }
        }
    }

    private fun HurdleGame.lean() = if (phase == HurdlePhase.CRASHED) (crashT / 0.6f).coerceIn(0f, 1f) * 40f else 0f

    private fun DrawScope.lanes(s: Float, t: Track) {
        val left = game.laneCentre(0) - HurdleTrack.LANE_W / 2f
        val right = game.laneCentre(HurdleTrack.LANES - 1) + HurdleTrack.LANE_W / 2f
        val w = s * HurdleTrack.LINE
        for (i in 0..HurdleTrack.LANES) {
            val x = (left + i * HurdleTrack.LANE_W) * s
            drawLine(t.line.copy(alpha = 0.92f), Offset(x, 0f), Offset(x, size.height), w)
        }
        // a thin outer edge, as the track is cut into the field
        drawLine(t.line.copy(alpha = 0.5f), Offset(left * s - w, 0f), Offset(left * s - w, size.height), w * 0.7f)
        drawLine(t.line.copy(alpha = 0.5f), Offset(right * s + w, 0f), Offset(right * s + w, size.height), w * 0.7f)
    }

    private fun DrawScope.hurdles(s: Float, t: Track, home: Boolean) {
        val ys = if (home) listOf(0.30f, 0.47f) else emptyList()
        if (home) {
            for (y in ys) hurdle(s, t, 0.5f, y, 1f)
            return
        }
        for (h in game.hurdles) {
            val y = HurdleTrack.PLAYER_Y - (h.d - game.distance)
            if (y < -0.08f || y > 1.1f) continue
            hurdle(s, t, game.laneCentre(h.lane), y, 1f)
        }
    }

    /** A hurdle seen from above: a white bar with two legs and a long shadow behind it. */
    private fun DrawScope.hurdle(s: Float, t: Track, xFrac: Float, yFrac: Float, k: Float) {
        val w = s * HurdleTrack.LANE_W * 0.80f * k
        val x = xFrac * s
        val y = yFrac * s
        val thick = s * 0.012f
        drawRoundRect(
            Color.Black.copy(alpha = 0.16f),
            Offset(x - w / 2f + s * 0.012f, y + s * 0.004f), Size(w, thick * 1.4f), CornerRadius(thick),
        )
        drawRoundRect(t.line, Offset(x - w / 2f, y), Size(w, thick), CornerRadius(thick))
        drawRoundRect(t.line.copy(alpha = 0.75f), Offset(x - w / 2f + s * 0.004f, y + thick * 1.1f), Size(w * 0.96f, thick * 0.45f), CornerRadius(thick * 0.4f))
    }

    private fun DrawScope.rivals(s: Float, t: Track) {
        val pace = 0.6f
        val offsets = listOf(0.34f to 1, 0.20f to 2)
        for ((offset, lane) in offsets) {
            val d = game.distance + offset - 0.42f + sin(time * pace + offset * 8f) * 0.02f
            val y = HurdleTrack.PLAYER_Y - (d - game.distance)
            val x = game.laneCentre(lane)
            runner(s, x, y, 1f, t.jerseys[lane % t.jerseys.size], t.skin, 0f, 0f)
        }
    }

    /**
     * A low-poly runner from above: a faceted body, a head, swinging arms and legs, and the long
     * grey shadow the poster style wants.
     */
    private fun DrawScope.runner(s: Float, xFrac: Float, yFrac: Float, k: Float, jersey: Color, skin: Color, height: Float, angle: Float) {
        val u = s * 0.0017f * k
        val cx = xFrac * s
        val cy = yFrac * s
        val lift = height * 0.06f * s
        val y = cy - lift
        val stride = if (reduceMotion) 0f else sin(time * 13f) * 5f * u
        val scale = 1f + height * 0.10f
        val deep = blend(jersey, Color.Black, 0.28f)
        val light = blend(jersey, Color.White, 0.22f)

        withTransform({ rotate(angle, Offset(cx, cy)) }) {
            // the long shadow, thrown away from the light
            withTransform({ scale(1f, 0.30f, Offset(cx, cy)) }) {
                drawCircle(Color.Black.copy(alpha = 0.16f - height * 0.06f), 42 * u, Offset(cx - 30 * u, cy + 52 * u))
            }
            // legs and arms swing across the stride
            drawLine(skin, Offset(cx - 7 * u, y + 12 * u), Offset(cx - 12 * u, y + 34 * u - stride), 8 * u, StrokeCap.Round)
            drawLine(skin, Offset(cx + 7 * u, y + 12 * u), Offset(cx + 12 * u, y + 34 * u + stride), 8 * u, StrokeCap.Round)
            drawLine(skin, Offset(cx - 11 * u, y - 6 * u), Offset(cx - 22 * u, y + 6 * u + stride * 0.6f), 7 * u, StrokeCap.Round)
            drawLine(skin, Offset(cx + 11 * u, y - 6 * u), Offset(cx + 22 * u, y + 6 * u - stride * 0.6f), 7 * u, StrokeCap.Round)
            // the faceted torso
            val body = Path().apply {
                moveTo(cx, y - 26 * u)
                lineTo(cx + 13 * u, y - 12 * u)
                lineTo(cx + 10 * u, y + 16 * u)
                lineTo(cx, y + 22 * u)
                lineTo(cx - 10 * u, y + 16 * u)
                lineTo(cx - 13 * u, y - 12 * u)
                close()
            }
            withTransform({ scale(scale, scale, Offset(cx, y)) }) {
                drawPath(body, jersey)
                // three flat facets, the low-poly read: lit shoulder, dark flank, shaded back
                val lit = Path().apply {
                    moveTo(cx, y - 26 * u)
                    lineTo(cx - 13 * u, y - 12 * u)
                    lineTo(cx - 10 * u, y + 16 * u)
                    lineTo(cx, y + 22 * u)
                    close()
                }
                drawPath(lit, light)
                val flank = Path().apply {
                    moveTo(cx, y - 26 * u)
                    lineTo(cx + 13 * u, y - 12 * u)
                    lineTo(cx + 10 * u, y + 16 * u)
                    lineTo(cx, y + 22 * u)
                    close()
                }
                drawPath(flank, deep)
                drawPath(body, deep.copy(alpha = 0.55f), style = Stroke(1.2f))
                val head = Offset(cx, y - 31 * u)
                drawCircle(skin, 9 * u, head)
                val half = Path().apply {
                    moveTo(head.x, head.y - 9 * u)
                    lineTo(head.x + 9 * u, head.y)
                    lineTo(head.x, head.y + 9 * u)
                    close()
                }
                drawPath(half, deep.copy(alpha = 0.45f))
            }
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
        val r = s * 0.03f
        val y = s * yFrac
        val p = Path().apply {
            moveTo(s * 0.5f - r * 0.5f, y - r)
            lineTo(s * 0.5f + r, y)
            lineTo(s * 0.5f - r * 0.5f, y + r)
            close()
        }
        drawPath(p, Color.White.copy(alpha = alpha * 0.8f), style = Stroke(s * 0.013f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
