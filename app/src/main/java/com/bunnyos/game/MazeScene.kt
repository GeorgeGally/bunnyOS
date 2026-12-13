package com.bunnyos.game

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.Typeface
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/** Geometry in dial units, shared by the renderer and the touch surface. Sector zero points up. */
internal object MazeDial {
    const val SIZE = 400f
    const val MID = SIZE / 2
    const val OUTER = 173f
    const val HUB = 57f
    const val SLICE = 360f / MazeGame.SECTORS
    fun lane(hub: Float) = (OUTER - hub) / MazeGame.RINGS
    fun radius(ring: Float, hub: Float) = if (ring < 0f) 0f else hub + (ring + 0.5f) * lane(hub)
    fun angle(sector: Float) = sector * SLICE - 90f
    fun x(sector: Float, radius: Float) = MID + radius * cos(angle(sector) * PI / 180).toFloat()
    fun y(sector: Float, radius: Float) = MID + radius * sin(angle(sector) * PI / 180).toFloat()

    fun hit(x: Float, y: Float): MazeCell? {
        val r = hypot(x - MID, y - MID)
        if (r > OUTER + 8f) return null
        if (r < HUB) return MazeGame.center
        val degrees = atan2(y - MID, x - MID) * 180 / PI + 90
        val sector = floor(degrees / SLICE + 0.5).toInt().mod(MazeGame.SECTORS)
        return MazeCell(sector, ((r - HUB) / lane(HUB)).toInt().coerceAtMost(MazeGame.RINGS - 1))
    }
}

private val ink = Color.rgb(40, 36, 31)
private val ivory = Color.rgb(247, 238, 214)
private val pool = Color.rgb(95, 193, 174)
private val orange = Color.rgb(255, 103, 38)

internal class MazeScene(private val game: MazeGame, context: Context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val font = Typeface.Builder(context.assets, "fonts/Fredoka.ttf")
        .setFontVariationSettings("'wght' 650").build()
    private var plate: Bitmap? = null
    private var plateSeed = 0L
    private var plateHome = false

    fun draw(canvas: Canvas, width: Float, height: Float, best: Int) {
        val size = minOf(width, height)
        val pixels = size.roundToInt()
        if (pixels <= 0) return
        val home = game.phase == MazePhase.HOME
        if (plate?.width != pixels || plateSeed != game.seed || plateHome != home) {
            val image = Bitmap.createBitmap(pixels, pixels, Bitmap.Config.ARGB_8888)
            Canvas(image).apply {
                scale(pixels / MazeDial.SIZE, pixels / MazeDial.SIZE)
                board(home)
            }
            plate = image
            plateHome = home
            plateSeed = game.seed
        }
        canvas.save()
        canvas.translate((width - size) / 2f, (height - size) / 2f)
        // The bitmap was rasterized at the viewport's physical pixel size.
        canvas.drawBitmap(plate!!, null, Rect(0, 0, pixels, pixels), null)
        canvas.scale(size / MazeDial.SIZE, size / MazeDial.SIZE)
        if (home) canvas.cover(best) else canvas.play()
        canvas.restore()
    }

    private fun fill(color: Int): Paint {
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = color
        return paint
    }

    private fun Canvas.disc(x: Float, y: Float, r: Float, color: Int) =
        drawCircle(x, y, r, fill(color))

    private fun Canvas.board(home: Boolean) {
        val hub = if (home) 91f else MazeDial.HUB
        drawColor(Color.BLACK)
        val p = fill(Color.WHITE)
        p.shader = LinearGradient(57f, 43f, 344f, 365f, 0xFF514E43.toInt(), 0xFF242623.toInt(), Shader.TileMode.CLAMP)
        drawCircle(200f, 200f, 180f, p)
        val rails = Path()
        for (ring in 0 until MazeGame.RINGS) {
            val inner = hub + MazeDial.lane(hub) * ring
            val outer = inner + MazeDial.lane(hub)
            for (sector in 0 until MazeGame.SECTORS) {
                val cell = MazeCell(sector, ring)
                val a = sector - 0.5f
                if (!game.open(cell, MazeWay.IN)) {
                    rails.arcTo(200f - inner, 200f - inner, 200f + inner, 200f + inner,
                        MazeDial.angle(a), MazeDial.SLICE, true)
                }
                if (!game.open(cell, MazeWay.CCW)) {
                    rails.moveTo(MazeDial.x(a, inner), MazeDial.y(a, inner))
                    rails.lineTo(MazeDial.x(a, outer), MazeDial.y(a, outer))
                }
            }
        }
        rails.addCircle(200f, 200f, MazeDial.OUTER, Path.Direction.CW)
        fun relief(color: Int, width: Float, lift: Float) {
            val stroke = fill(color)
            stroke.strokeWidth = width
            stroke.style = Paint.Style.STROKE
            stroke.strokeCap = Paint.Cap.ROUND
            stroke.strokeJoin = Paint.Join.ROUND
            save()
            translate(0f, lift)
            drawPath(rails, stroke)
            restore()
        }
        relief(0x820D100F.toInt(), 11f, 3.6f)
        relief(0xFFB8A98E.toInt(), 8.5f, 1.8f)
        relief(ivory, 7.4f, -0.5f)

        if (!home) {
            disc(200f, 202f, 26f, 0xFF68665A.toInt())
            disc(200f, 200f, 26f, 0xFF202521.toInt())
            disc(200f, 201f, 21f, 0xFF334941.toInt())
            flag()
        }
    }

    private fun Canvas.flag() {
        drawRoundRect(192f, 189f, 195f, 212f, 1.5f, 1.5f, fill(ivory))
        for (row in 0..1) for (col in 0..2) {
            val x = 195f + col * 4.8f
            val y = 189f + row * 4.8f
            drawRect(x, y, x + 5f, y + 5f, fill(if ((row + col) % 2 == 0) ivory else pool))
        }
    }

    private fun Canvas.label(text: String, y: Float, size: Float, color: Int) {
        val p = fill(color)
        p.typeface = font
        p.textAlign = Paint.Align.CENTER
        p.textSize = size
        drawText(text, 200f, y, p)
    }

    private fun Canvas.cover(best: Int) {
        label("Maze", 192f, 59f, ivory)
        drawRoundRect(151f, 205f, 249f, 248f, 22f, 22f, fill(0xFF974021.toInt()))
        drawRoundRect(151f, 202f, 249f, 244f, 21f, 21f, fill(orange))
        label("Play", 231f, 25f, ink)
        label(if (best > 0) "Best $best" else "Tap to roll", 268f, 20f, ivory)
        marble(MazeDial.x(5f, MazeDial.radius(2f, 91f)), MazeDial.y(5f, MazeDial.radius(2f, 91f)), 9f)
    }

    private fun Canvas.play() {
        val trail = Path()
        val first = game.trail.first()
        val startRadius = MazeDial.radius(first.ring.toFloat(), MazeDial.HUB)
        trail.moveTo(MazeDial.x(first.sector.toFloat(), startRadius), MazeDial.y(first.sector.toFloat(), startRadius))
        fun segment(from: MazeCell, to: MazeCell, fraction: Float) {
            val radius = MazeDial.radius(from.ring.toFloat(), MazeDial.HUB)
            val sector = from.sector.toFloat()
            if (from.ring == to.ring) {
                val turn = if ((to.sector - from.sector).mod(MazeGame.SECTORS) == 1) 1 else -1
                trail.arcTo(200f - radius, 200f - radius, 200f + radius, 200f + radius,
                    MazeDial.angle(sector), turn * MazeDial.SLICE * fraction, false)
            } else {
                val end = radius + (MazeDial.radius(to.ring.toFloat(), MazeDial.HUB) - radius) * fraction
                trail.lineTo(MazeDial.x(sector, end), MazeDial.y(sector, end))
            }
        }
        for (i in 1 until game.trail.size) segment(game.trail[i - 1], game.trail[i], 1f)
        game.heading?.let { segment(game.cell, game.cell.neighbor(it), game.progress) }
        val stroke = fill(0xFFC88D64.toInt())
        stroke.style = Paint.Style.STROKE
        stroke.strokeCap = Paint.Cap.ROUND
        stroke.strokeJoin = Paint.Join.ROUND
        stroke.strokeWidth = 3.5f
        drawPath(trail, stroke)

        if (game.phase == MazePhase.SOLVING && game.heading == null) {
            for (way in MazeWay.entries) {
                if (!game.open(game.cell, way)) continue
                val next = game.cell.neighbor(way)
                if (next == MazeGame.center) continue
                val r = MazeDial.radius(next.ring.toFloat(), MazeDial.HUB)
                disc(MazeDial.x(next.sector.toFloat(), r), MazeDial.y(next.sector.toFloat(), r), 4f, 0xFFBAB3A2.toInt())
            }
        }
        val cell = game.cell
        val way = game.heading
        val t = game.progress
        val sector = cell.sector + (way?.turn ?: 0) * t
        val from = MazeDial.radius(cell.ring.toFloat(), MazeDial.HUB)
        val to = MazeDial.radius((cell.ring + (way?.radial ?: 0)).toFloat(), MazeDial.HUB)
        val r = from + (to - from) * t
        val x = MazeDial.x(sector, r)
        val y = MazeDial.y(sector, r)
        marble(x, y, 12.8f)
        if (game.phase == MazePhase.ARRIVED) {
            drawRoundRect(165f, 229f, 235f, 259f, 15f, 15f, fill(ink))
            label("✓ " + game.solved, 251f, 20f, ivory)
        }
    }

    private fun Canvas.marble(x: Float, y: Float, r: Float) {
        disc(x + 1f, y + 3f, r + 1f, 0x950F100E.toInt())
        val p = fill(Color.WHITE)
        p.shader = RadialGradient(x - r * 0.38f, y - r * 0.45f, r * 1.5f,
            intArrayOf(0xFFFFC08A.toInt(), orange, 0xFFAE3D1B.toInt()), floatArrayOf(0f, 0.62f, 1f), Shader.TileMode.CLAMP)
        drawCircle(x, y, r, p)
    }
}
