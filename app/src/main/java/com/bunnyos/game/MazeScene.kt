package com.bunnyos.game

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import com.bunnyos.weather.Numerals

private val Paper = Color(0xFFEDEDEA)
private val WallWhite = Color(0xFFFFFFFF)
private val WallShade = Color(0xFFD2D2CC)
private val Ink = Color(0xFF2B2B2B)
private val RouteBlue = Color(0xFF29A9E0)
private val RouteDeep = Color(0xFF1B7FAE)

/**
 * The maze, drawn the way the poster does it: white walls floating on soft grey with their shadow,
 * and the way walked so far as one thick blue line.
 */
internal class MazeScene(private val game: MazeGame) {
    var best = 0
    var onPlay: () -> Unit = {}
    var haptic: (Boolean) -> Unit = {}

    private var time = 0f
    private var winFlash = 0f

    private val cell = 0.092f
    private val left = (1f - game.cols * cell) / 2f
    private val top = (1f - game.rows * cell) / 2f

    private fun cx(cellX: Float) = left + (cellX + 0.5f) * cell
    private fun cy(cellY: Float) = top + (cellY + 0.5f) * cell
    private fun edgeX(cellX: Float) = left + cellX * cell
    private fun edgeY(cellY: Float) = top + cellY * cell

    // ------------------------------------------------------------------ input

    fun tap() {
        if (game.phase == MazePhase.HOME) onPlay()
    }

    fun step(dx: Int, dy: Int) {
        if (game.phase != MazePhase.SOLVING) return
        val before = game.solved
        if (game.step(dx, dy)) haptic(false)
        if (game.solved > before) {
            haptic(true)
            winFlash = 1f
        }
    }

    fun update(dt: Float) {
        time += dt
        game.update(dt)
        winFlash = (winFlash - dt * 1.6f).coerceAtLeast(0f)
    }

    // ------------------------------------------------------------------ drawing

    fun draw(scope: DrawScope) = with(scope) {
        val s = size.minDimension
        drawRect(Brush.verticalGradient(listOf(Color(0xFFF2F2EF), Paper, Color(0xFFE7E7E3)), startY = 0f, endY = size.height))
        walls(s)
        route(s)
        out(s)
        when (game.phase) {
            MazePhase.HOME -> {
                play(s, 0.87f, 1f)
                if (best > 0) number(s, best, 0.05f, 0.5f, 0.115f, Ink.copy(alpha = 0.35f))
            }
            MazePhase.SOLVING -> {
                if (winFlash > 0f) {
                    drawCircle(RouteBlue.copy(alpha = winFlash * 0.35f), s * 0.5f * winFlash, Offset(cx(game.headX()) * s, cy(game.headY()) * s))
                }
                head(s)
            }
        }
    }

    private fun DrawScope.walls(s: Float) {
        val w = s * 0.019f
        val shadow = s * 0.006f
        val shadowWidth = w * 1.1f
        for (cellY in 0 until game.rows) {
            for (cellX in 0 until game.cols) {
                val x0 = edgeX(cellX.toFloat()) * s
                val y0 = edgeY(cellY.toFloat()) * s
                val x1 = x0 + cell * s
                val y1 = y0 + cell * s
                if (game.has(cellX, cellY, Wall.N)) {
                    line(Color(0xFFD2D2CC).copy(alpha = 0.55f), x0 + shadow, y0 + shadow, x1 + shadow, y0 + shadow, shadowWidth)
                    line(WallWhite, x0, y0, x1, y0, w)
                }
                if (game.has(cellX, cellY, Wall.W)) {
                    line(Color(0xFFD2D2CC).copy(alpha = 0.55f), x0 + shadow, y0 + shadow, x0 + shadow, y1 + shadow, shadowWidth)
                    line(WallWhite, x0, y0, x0, y1, w)
                }
                if (cellY == game.rows - 1 && game.has(cellX, cellY, Wall.S)) {
                    line(Color(0xFFD2D2CC).copy(alpha = 0.55f), x0 + shadow, y1 + shadow, x1 + shadow, y1 + shadow, shadowWidth)
                    line(WallWhite, x0, y1, x1, y1, w)
                }
                if (cellX == game.cols - 1 && game.has(cellX, cellY, Wall.E)) {
                    line(Color(0xFFD2D2CC).copy(alpha = 0.55f), x1 + shadow, y0 + shadow, x1 + shadow, y1 + shadow, shadowWidth)
                    line(WallWhite, x1, y0, x1, y1, w)
                }
            }
        }
    }

    private fun DrawScope.line(colour: Color, x0: Float, y0: Float, x1: Float, y1: Float, width: Float) {
        drawLine(colour, Offset(x0, y0), Offset(x1, y1), width, StrokeCap.Round)
    }

    private fun DrawScope.route(s: Float) {
        if (game.trail.isEmpty()) return
        val p = Path()
        var x = cx(game.trail[0][0]) * s
        var y = cy(game.trail[0][1]) * s
        p.moveTo(x, y)
        for (i in 1 until game.trail.size) {
            x = cx(game.trail[i][0]) * s
            y = cy(game.trail[i][1]) * s
            p.lineTo(x, y)
        }
        p.lineTo(cx(game.headX()) * s, cy(game.headY()) * s)
        drawPath(p, RouteBlue, style = Stroke(s * 0.021f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }

    private fun DrawScope.head(s: Float) {
        val x = cx(game.headX()) * s
        val y = cy(game.headY()) * s
        drawCircle(RouteBlue.copy(alpha = 0.22f), s * 0.026f, Offset(x, y))
        drawCircle(RouteDeep, s * 0.012f, Offset(x, y))
    }

    /** The way out at the top of the maze, drawn as the poster's arrow. */
    private fun DrawScope.out(s: Float) {
        val x = cx(game.cols / 2f) * s
        val y = (edgeY(0f) - 0.045f) * s
        val r = s * 0.022f
        val p = Path().apply {
            moveTo(x, y - r)
            lineTo(x + r * 0.75f, y + r * 0.35f)
            lineTo(x - r * 0.75f, y + r * 0.35f)
            close()
        }
        drawPath(p, RouteBlue.copy(alpha = 0.9f))
        drawLine(RouteBlue.copy(alpha = 0.9f), Offset(x, y + r * 0.2f), Offset(x, y + r * 1.5f), s * 0.012f, StrokeCap.Round)
    }

    private fun DrawScope.play(s: Float, yFrac: Float, alpha: Float) {
        val r = s * 0.032f
        val y = s * yFrac
        val p = Path().apply {
            moveTo(s * 0.5f - r * 0.5f, y - r)
            lineTo(s * 0.5f + r, y)
            lineTo(s * 0.5f - r * 0.5f, y + r)
            close()
        }
        drawPath(p, RouteDeep.copy(alpha = alpha * 0.75f), style = Stroke(s * 0.013f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }

    private fun DrawScope.number(s: Float, value: Int, hFrac: Float, xFrac: Float, yFrac: Float, colour: Color) {
        val h = s * hFrac
        val stroke = Stroke(h * 0.15f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        var x = s * xFrac - widthOf(value.toString(), h) / 2f
        for (ch in value.toString()) {
            val adv = Numerals.advance(ch, h)
            translate(x + adv / 2f, s * yFrac) { drawPath(Numerals.glyph(ch, h), colour, style = stroke) }
            x += adv + Numerals.gap(h)
        }
    }

    private fun widthOf(text: String, h: Float): Float =
        text.sumOf { Numerals.advance(it, h).toDouble() }.toFloat() + Numerals.gap(h) * (text.length - 1).coerceAtLeast(0)
}
