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

private class Track(val field: Color, val band: Color, val line: Color, val jerseys: List<Color>, val skin: Color)

private val tracks = listOf(
    Track(Color(0xFF135F8B), Color(0xFF5EAFD8), Color(0xFFEAF3F6), listOf(Color(0xFF1E4F63), Color(0xFFF2D9B8), Color(0xFF2F7A4F)), Color(0xFFD79A72)),
    Track(Color(0xFF8F3A10), Color(0xFFD0661F), Color(0xFFF7EFDF), listOf(Color(0xFF23303A), Color(0xFFF4E9D6), Color(0xFF3F6F4E)), Color(0xFFD9A07B)),
    Track(Color(0xFF2E4B3A), Color(0xFF57704F), Color(0xFFF4EFE2), listOf(Color(0xFFE9C25A), Color(0xFFF2E7D6), Color(0xFF22303A)), Color(0xFFCE9670)),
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
        drawRect(t.band, Offset(left * s, 0f), Size((right - left) * s, size.height))
        val w = s * HurdleTrack.LINE
        for (i in 0..HurdleTrack.LANES) {
            val x = (left + i * HurdleTrack.LANE_W) * s
            drawLine(t.line.copy(alpha = 0.95f), Offset(x, 0f), Offset(x, size.height), w)
        }
        // the start ladder: a band of white boxes across the track, as on a real start line
        val y = size.height * 0.90f
        val cell = HurdleTrack.LANE_W * s
        for (i in 0 until HurdleTrack.LANES) {
            drawRect(t.line.copy(alpha = 0.9f), Offset(left * s + i * cell + cell * 0.18f, y), Size(cell * 0.64f, s * 0.016f))
            drawRect(t.line.copy(alpha = 0.9f), Offset(left * s + i * cell + cell * 0.18f, y + s * 0.026f), Size(cell * 0.64f, s * 0.016f))
        }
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
        // the shadow under the bar gives it height against a light track
        drawRoundRect(
            Color.Black.copy(alpha = 0.22f),
            Offset(x - w / 2f + s * 0.008f, y + thick * 1.4f), Size(w, thick * 0.8f), CornerRadius(thick * 0.5f),
        )
        drawRoundRect(t.line, Offset(x - w / 2f, y), Size(w, thick * 1.6f), CornerRadius(thick))
        drawRoundRect(Color.Black.copy(alpha = 0.10f), Offset(x - w / 2f, y + thick * 1.2f), Size(w, thick * 0.4f), CornerRadius(thick * 0.3f))
    }

    private fun DrawScope.rivals(s: Float, t: Track) {
        val offsets = listOf(0.26f to 0, 0.16f to 3)
        for ((offset, lane) in offsets) {
            val d = game.distance + offset - 0.30f + sin(time * 0.5f + offset * 10f) * 0.03f
            val y = HurdleTrack.PLAYER_Y - (d - game.distance)
            runner(s, game.laneCentre(lane), y, 1f, t.jerseys[lane % t.jerseys.size], t.skin, 0f, 0f)
        }
    }

    /**
     * A low-poly runner from above: a faceted body, a head, swinging arms and legs, and the long
     * grey shadow the poster style wants.
     */
    /**
     * A runner seen from above, drawn with volume: a rounded jersey lit from the top left, shoulders,
     * arms out for balance, a head with its own shading, and the long shadow the poster style wants.
     */
    private fun DrawScope.runner(s: Float, xFrac: Float, yFrac: Float, k: Float, jersey: Color, skin: Color, height: Float, angle: Float) {
        val u = s * 0.001f * k
        val cx = xFrac * s
        val cy = yFrac * s
        val lift = height * 0.07f * s
        val y = cy - lift
        val stride = if (reduceMotion) 0f else sin(time * 13f) * 6f * u
        val deep = blend(jersey, Color.Black, 0.30f)
        val light = blend(jersey, Color.White, 0.30f)
        val skinDeep = blend(skin, Color.Black, 0.28f)

        withTransform({ rotate(angle, Offset(cx, cy)) }) {
            // a long soft shadow, thrown away from the light
            withTransform({ scale(1f, 0.28f, Offset(cx, cy)) }) {
                drawCircle(Color.Black.copy(alpha = 0.20f - height * 0.08f), 52 * u, Offset(cx - 34 * u, cy + 58 * u))
            }
            // legs, then arms, both with a shaded underside so they read round
            for (side in listOf(-1f, 1f)) {
                val sway = side * stride
                drawLine(skinDeep, Offset(cx + side * 8 * u, y + 14 * u), Offset(cx + side * 13 * u + sway * 0.4f, y + 40 * u), 10 * u, StrokeCap.Round)
                drawLine(skin, Offset(cx + side * 8 * u - 1 * u, y + 13 * u), Offset(cx + side * 13 * u + sway * 0.4f - 1 * u, y + 38 * u), 8 * u, StrokeCap.Round)
                drawLine(skinDeep, Offset(cx + side * 12 * u, y - 8 * u), Offset(cx + side * 26 * u, y + 8 * u - sway * 0.5f), 9 * u, StrokeCap.Round)
                drawLine(skin, Offset(cx + side * 12 * u - 1 * u, y - 9 * u), Offset(cx + side * 26 * u - 1 * u, y + 6 * u - sway * 0.5f), 7 * u, StrokeCap.Round)
            }
            // the jersey: shoulders into a tapered back, lit from the top left
            val torso = Path().apply {
                moveTo(cx, y - 30 * u)
                quadraticTo(cx + 17 * u, y - 26 * u, cx + 16 * u, y - 6 * u)
                quadraticTo(cx + 12 * u, y + 18 * u, cx, y + 22 * u)
                quadraticTo(cx - 12 * u, y + 18 * u, cx - 16 * u, y - 6 * u)
                quadraticTo(cx - 17 * u, y - 26 * u, cx, y - 30 * u)
                close()
            }
            drawPath(
                torso,
                Brush.radialGradient(
                    0f to light, 0.55f to jersey, 1f to deep,
                    center = Offset(cx - 7 * u, y - 14 * u), radius = 34 * u,
                ),
            )
            // the head sits forward of the shoulders, with its own round shading
            drawCircle(skinDeep, 9 * u, Offset(cx, y - 34 * u + 1.5f * u))
            drawCircle(
                Brush.radialGradient(
                    0f to blend(skin, Color.White, 0.25f), 0.7f to skin, 1f to skinDeep,
                    center = Offset(cx - 2.5f * u, y - 37 * u), radius = 11 * u,
                ),
                8 * u, Offset(cx, y - 34 * u),
            )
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
