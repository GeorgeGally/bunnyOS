package com.bunnyos.game

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.Typeface
import com.bunnyos.R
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
    const val OUTER = 172f
    const val HUB = 62f
    const val SLICE = 360f / MazeGame.SECTORS
    fun lane(hub: Float) = (OUTER - hub) / MazeGame.RINGS
    fun radius(ring: Float, hub: Float) = if (ring < 0f) 0f else hub + (ring + 0.5f) * lane(hub)
    fun angle(sector: Float) = sector * SLICE - 90f
    fun x(sector: Float, radius: Float) = MID + radius * cos(angle(sector) * PI / 180).toFloat()
    fun y(sector: Float, radius: Float) = MID + radius * sin(angle(sector) * PI / 180).toFloat()

    /** How far [way] runs from [cell], against a typical stretch of 70 dial units. */
    fun length(cell: MazeCell, way: MazeWay): Float {
        val units = if (way.turn == 0) lane(HUB) else radius(cell.ring.toFloat(), HUB) * (SLICE * PI / 180).toFloat()
        return units / 70f
    }

    /** Which way [way] points on screen, [t] of the way along it from [cell]. */
    fun direction(cell: MazeCell, way: MazeWay, t: Float): Pair<Float, Float> {
        fun at(u: Float): Pair<Float, Float> {
            val from = radius(cell.ring.toFloat(), HUB)
            val to = radius((cell.ring + way.radial).toFloat(), HUB)
            val r = from + (to - from) * u
            val sector = cell.sector + way.turn * u
            return x(sector, r) to y(sector, r)
        }
        val (ax, ay) = at(t - 0.05f)
        val (bx, by) = at(t + 0.05f)
        return bx - ax to by - ay
    }

    fun hit(x: Float, y: Float): MazeCell? {
        val dx = x - MID
        val dy = y - MID
        val r = hypot(dx, dy)
        if (r > OUTER + 8f) return null
        if (r < HUB) return MazeGame.center
        val degrees = atan2(dy, dx) * 180 / PI + 90
        val sector = floor(degrees / SLICE + 0.5).toInt().mod(MazeGame.SECTORS)
        return MazeCell(sector, ((r - HUB) / lane(HUB)).toInt().coerceAtMost(MazeGame.RINGS - 1))
    }
}

private val cocoa = Color.rgb(94, 44, 50)
private val vanilla = Color.rgb(255, 244, 224)
private val confetti = intArrayOf(0xFFE476A1.toInt(), 0xFFFFC94A.toInt(), 0xFF45B8CC.toInt(), 0xFF8CCB5E.toInt(), 0xFFFF7A45.toInt(), 0xFFFFF4E0.toInt())

internal class MazeScene(private val game: MazeGame, context: Context) {
    private val flower = BitmapFactory.decodeResource(context.resources, R.drawable.maze_flower)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val font = Typeface.Builder(context.assets, "fonts/Fredoka.ttf")
        .setFontVariationSettings("'wght' 650").build()
    private var plate: Bitmap? = null
    private var plateSeed = 0L

    fun draw(canvas: Canvas, width: Float, height: Float, best: Int) {
        val size = minOf(width, height)
        val pixels = size.roundToInt()
        if (pixels <= 0) return
        val home = game.phase == MazePhase.HOME
        if (plate?.width != pixels || plateSeed != game.seed) {
            val image = Bitmap.createBitmap(pixels, pixels, Bitmap.Config.ARGB_8888)
            Canvas(image).apply {
                scale(pixels / MazeDial.SIZE, pixels / MazeDial.SIZE)
                board()
            }
            plate = image
            plateSeed = game.seed
        }
        canvas.save()
        canvas.translate((width - size) / 2f, (height - size) / 2f)
        // The bitmap was rasterized at the viewport's physical pixel size.
        canvas.drawBitmap(requireNotNull(plate), null, Rect(0, 0, pixels, pixels), fill(Color.WHITE))
        canvas.scale(size / MazeDial.SIZE, size / MazeDial.SIZE)
        if (home) canvas.button(best) else canvas.play()
        canvas.restore()
    }

    private fun fill(color: Int): Paint {
        paint.maskFilter = null
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = color
        return paint
    }

    private fun Canvas.disc(x: Float, y: Float, r: Float, color: Int) =
        drawCircle(x, y, r, fill(color))

    private fun Canvas.board() {
        val hub = MazeDial.HUB
        // Let the flower extend past the bezel so its rim ornaments sit outside the lanes.
        drawBitmap(flower, null, Rect(-40, -40, 440, 440), fill(Color.WHITE))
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
        // Shade the joined wall as one piece, including the rounded ends at every doorway.
        fun relief(color: Int, width: Float, dx: Float, dy: Float, blur: Float = 0f) {
            val stroke = fill(color)
            stroke.strokeWidth = width
            stroke.style = Paint.Style.STROKE
            stroke.strokeCap = Paint.Cap.ROUND
            stroke.strokeJoin = Paint.Join.ROUND
            if (blur > 0f) stroke.maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
            save()
            translate(dx, dy)
            drawPath(rails, stroke)
            restore()
        }
        relief(0xB5662133.toInt(), 19.2f, 1.5f, 5.5f, 3.6f)
        relief(0xFFCA8F70.toInt(), 17.8f, 0.5f, 3.8f)
        relief(0xFFE5BB98.toInt(), 17.9f, 0.4f, 2.4f)
        relief(0xFFF4DCC0.toInt(), 17.8f, 0f, 0.6f)
        relief(0xFFFFEED9.toInt(), 17.4f, 0f, -0.8f)
        relief(0xFFFFF7E9.toInt(), 13f, -0.75f, -2f, 1.4f)
    }

    private fun Canvas.label(text: String, y: Float, size: Float, color: Int) {
        val p = fill(color)
        p.typeface = font
        p.textAlign = Paint.Align.CENTER
        p.textSize = size
        drawText(text, 200f, y, p)
    }

    private fun Canvas.button(best: Int) {
        val text = if (best > 0) "Play · Best $best" else "Play"
        val half = if (best > 0) 66f else 36f
        drawRoundRect(200f - half, 336f, 200f + half, 367f, 16f, 16f, fill(0xFFC68873.toInt()))
        drawRoundRect(200f - half, 333f, 200f + half, 364f, 16f, 16f, fill(vanilla))
        label(text, 355f, 21f, cocoa)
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
        val stroke = fill(0xFFA53C5E.toInt())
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
                disc(MazeDial.x(next.sector.toFloat(), r), MazeDial.y(next.sector.toFloat(), r), 4f, 0xFFAE3D65.toInt())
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
        if (game.phase == MazePhase.SOLVING) marble(x, y, 12f)
        if (game.phase == MazePhase.ARRIVED) cheer(game.celebrated)
    }

    /** Rings and confetti burst from the middle, then the praise pops up. */
    private fun Canvas.cheer(t: Float) {
        for (i in 0..2) {
            val wave = (t - i * 0.18f) / 0.8f
            if (wave <= 0f || wave >= 1f) continue
            val p = fill(vanilla)
            p.style = Paint.Style.STROKE
            p.strokeWidth = 12f * (1f - wave) + 1f
            p.alpha = ((1f - wave) * 255).toInt()
            drawCircle(200f, 200f, 30f + 170f * wave, p)
        }
        for (i in 0 until 70) {
            // each piece flies out, slows, then drifts down
            val angle = i * 2.39996f
            val reach = 70f + (i * 37 % 130)
            val out = 1f - (1f - (t / 0.7f).coerceAtMost(1f)).let { it * it * it }
            val x = 200f + cos(angle) * reach * out + sin(t * 5f + i) * 5f
            val y = 200f + sin(angle) * reach * out + 45f * t * t
            val fade = ((MazeGame.CELEBRATE - t) / 0.6f).coerceIn(0f, 1f)
            val p = fill(confetti[i % confetti.size])
            p.alpha = (fade * 255).toInt()
            save()
            rotate(t * (200f + i * 7 % 300) + i * 40f, x, y)
            drawRoundRect(x - 6f, y - 3.5f, x + 6f, y + 3.5f, 2f, 2f, p)
            restore()
        }
        val pop = (t / 0.35f).coerceAtMost(1f)
        val size = pop + sin(pop * PI.toFloat()) * 0.25f
        save()
        scale(size, size, 200f, 200f)
        drawRoundRect(98f, 163f, 302f, 243f, 40f, 40f, fill(0x66662133))
        drawRoundRect(98f, 158f, 302f, 238f, 40f, 40f, fill(vanilla))
        label("You did it!", 196f, 34f, cocoa)
        label(if (game.solved == 1) "1 maze" else "${game.solved} mazes", 224f, 19f, 0xFFA53C5E.toInt())
        restore()
    }

    private fun Canvas.marble(x: Float, y: Float, r: Float) {
        disc(x + 1f, y + 3f, r + 1f, 0x836A233A.toInt())
        val p = fill(Color.WHITE)
        p.shader = RadialGradient(x - r * 0.38f, y - r * 0.45f, r * 1.5f,
            intArrayOf(0xFFC3F9FF.toInt(), 0xFF319EB5.toInt(), 0xFF1E617E.toInt()), floatArrayOf(0f, 0.62f, 1f), Shader.TileMode.CLAMP)
        drawCircle(x, y, r, p)
    }
}
