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
    Track(Color(0xFF135F8B), Color(0xFF5EAFD8), Color(0xFFEAF3F6), listOf(Color(0xFFF3E7D0), Color(0xFF1E4F63), Color(0xFF2F7A4F)), Color(0xFFD79A72)),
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
     * A runner from directly above: shoulders wider than the waist, a head set into them, arms
     * swinging one forward and one back, legs striding underneath, and a long shadow cast clear.
     */
    private fun DrawScope.runner(s: Float, xFrac: Float, yFrac: Float, k: Float, jersey: Color, skin: Color, height: Float, angle: Float) {
        val u = s * 0.001f * k
        val r = 26f * u
        val cx = xFrac * s
        val cy = yFrac * s
        val y = cy - height * 0.07f * s
        val stride = if (reduceMotion) 0f else sin(time * 12f)
        val deep = blend(jersey, Color.Black, 0.32f)
        val light = blend(jersey, Color.White, 0.26f)
        val skinDeep = blend(skin, Color.Black, 0.26f)
        val hair = Color(0xFF241E1A)

        fun limb(x0: Float, y0: Float, x1: Float, y1: Float, w: Float, colour: Color) =
            drawLine(colour, Offset(cx + x0, y + y0), Offset(cx + x1, y + y1), w, StrokeCap.Round)

        withTransform({ rotate(angle, Offset(cx, cy)) }) {
            // the shadow, stretched away from the light
            withTransform({ scale(1f, 0.26f, Offset(cx, cy)) }) {
                drawCircle(Color.Black.copy(alpha = 0.20f - height * 0.09f), 62 * u, Offset(cx - 40 * u, cy + 70 * u))
            }
            // legs: one driving back, one folding forward
            limb(-0.5f * r, 0.9f * r, -0.6f * r + stride * 0.5f * r, 3.0f * r, 1.05f * r, skinDeep)
            limb(-0.5f * r, 0.9f * r, -0.6f * r + stride * 0.5f * r, 3.0f * r, 0.8f * r, skin)
            limb(0.5f * r, 0.9f * r, 0.6f * r - stride * 0.5f * r, 2.9f * r, 1.05f * r, skinDeep)
            limb(0.5f * r, 0.9f * r, 0.6f * r - stride * 0.5f * r, 2.9f * r, 0.8f * r, skin)
            // arms: opposite swing to the legs
            limb(-1.3f * r, -0.5f * r, -1.7f * r - stride * 0.5f * r, -2.0f * r, 0.95f * r, skinDeep)
            limb(-1.3f * r, -0.5f * r, -1.7f * r - stride * 0.5f * r, -2.0f * r, 0.7f * r, skin)
            limb(1.3f * r, -0.5f * r, 1.7f * r + stride * 0.5f * r, 1.4f * r, 0.95f * r, skinDeep)
            limb(1.3f * r, -0.5f * r, 1.7f * r + stride * 0.5f * r, 1.4f * r, 0.7f * r, skin)
            // the jersey: broad shoulders narrowing to the waist
            val torso = Path().apply {
                moveTo(cx - 1.5f * r, y - 0.55f * r)
                quadraticTo(cx, y - 1.15f * r, cx + 1.5f * r, y - 0.55f * r)
                quadraticTo(cx + 1.25f * r, y + 0.5f * r, cx + 0.75f * r, y + 1.0f * r)
                lineTo(cx - 0.75f * r, y + 1.0f * r)
                quadraticTo(cx - 1.25f * r, y + 0.5f * r, cx - 1.5f * r, y - 0.55f * r)
                close()
            }
            drawPath(
                torso,
                Brush.radialGradient(
                    0f to light, 0.6f to jersey, 1f to deep,
                    center = Offset(cx - 0.5f * r, y - 0.75f * r), radius = 2.6f * r,
                ),
            )
            // shorts over the hips, and a number panel on the back
            drawRoundRect(
                blend(jersey, Color.Black, 0.55f),
                Offset(cx - 1.05f * r, y + 0.62f * r), Size(2.1f * r, 0.75f * r), CornerRadius(0.28f * r),
            )
            drawRoundRect(
                blend(jersey, Color.Black, 0.35f).copy(alpha = 0.55f),
                Offset(cx - 0.5f * r, y - 0.45f * r), Size(1.0f * r, 1.05f * r), CornerRadius(0.22f * r),
            )
            // head set into the shoulders, hair on top, one ear catching the light
            drawCircle(hair, 0.95f * r, Offset(cx, y - 1.55f * r))
            drawCircle(blend(hair, Color.White, 0.22f), 0.55f * r, Offset(cx - 0.25f * r, y - 1.8f * r))
            drawCircle(skin, 0.28f * r, Offset(cx + 0.8f * r, y - 1.45f * r))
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
