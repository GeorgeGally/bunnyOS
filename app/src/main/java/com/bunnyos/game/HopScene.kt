package com.bunnyos.game

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import com.bunnyos.friends.HOP_RUN_FRAMES
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.sin

internal const val PUDDLE_HOP_TITLE = "Puddle Hop"

/**
 * Puddle Hop, seen from the side on a 400-unit square: a sunny meadow scrolls past while the
 * chosen Friend runs on the spot a third of the way across and hops what comes along.
 */
internal class HopScene(private val game: HopGame) {
    var best = 0
    /** The run that just ended beat the record. */
    var newBest = false
    var onStart: () -> Unit = {}
    var onHop: () -> Unit = {}
    /** The Friend's [com.bunnyos.friends.Figure.HOP] frames, or null until they are drawn. */
    var friend: List<Bitmap>? = null

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val picture = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val path = Path()
    private val box = RectF()
    private var type: Typeface = Typeface.DEFAULT_BOLD
    private var loaded = false

    private val obstacles = HopObstacles(GROUND)
    private val sky = HopSky(HORIZON)
    private val heart = Path().apply {
        moveTo(0f, .92f)
        cubicTo(-1.35f, -.08f, -.78f, -1.08f, 0f, -.36f)
        cubicTo(.78f, -1.08f, 1.35f, -.08f, 0f, .92f)
        close()
    }

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        type = runCatching {
            Typeface.Builder(context.assets, "fonts/Fredoka.ttf").setFontVariationSettings("'wght' 700, 'wdth' 100").build()
        }.getOrDefault(Typeface.DEFAULT_BOLD)
    }

    fun tap() {
        when (game.phase) {
            HopPhase.HOME -> onStart()
            HopPhase.SPLASHED -> if (game.splashT > RETRY_AFTER) onStart()
            HopPhase.PLAYING -> if (!game.jumping) {
                game.press()
                onHop()
            }
        }
    }

    /** The run or its ending. [t] is a free-running clock in seconds for the things that only drift. */
    fun draw(scope: DrawScope, t: Float) = with(scope) {
        drawIntoCanvas {
            val c = it.nativeCanvas
            sky.turnTo(game.sky)
            c.drawColor(sky.grassDark)
            frame(c, size.width, size.height) {
                backdrop(c, game.distance * 400f, t, 316f, 104f, cheer())
                val hit = game.splashed
                var pond: StonePond? = null
                for (obstacle in game.obstacles) {
                    if (obstacle.pond != null && obstacle.pond !== pond) {
                        pond = obstacle.pond
                        steppingStones(c, obstacle.pond, t)
                    }
                    obstacles.draw(c, obstacle, x(obstacle), obstacle.d - game.distance, t, if (obstacle === hit) game.splashT else -1f, sky.rim)
                }
                for (obstacle in game.obstacles) prize(c, obstacle, t)
                player(c, t)
                if (hit != null) {
                    obstacles.lip(c, hit, x(hit))
                    when {
                        hit.kind == HopKind.BRANCH -> Unit
                        hit.kind.solid -> puff(c, game.splashT)
                        else -> spray(c, x(hit), game.splashT, if (hit.kind == HopKind.MUD) HopObstacles.MUD_LIT else HopObstacles.WATER_LIT)
                    }
                }
                sparkles(c)
                if (game.phase == HopPhase.SPLASHED) result(c) else counter(c)
            }
        }
    }

    /** The games stack's opening picture: the Friend mid-hop over a puddle, under the game's name. */
    fun cover(c: Canvas, width: Float, height: Float, t: Float) {
        sky.turnTo(0f)
        c.drawColor(sky.grassDark)
        frame(c, width, height) {
            backdrop(c, 0f, t, 60f, 132f, 0f)
            obstacles.draw(c, COVER_PUDDLE, 200f, 0f, t, -1f, sky.rim)
            heartAt(c, 292f, 150f + sin(t * 2.4f) * 4f, 13f, 1f)
            heartAt(c, 322f, 198f + sin(t * 2.4f + 1.3f) * 3f, 8f, .9f)
            val lift = 36f + sin(t * 2.1f) * 6f
            shadow(c, 200f, lift / HOP_LIFT)
            friend?.let { figure(c, it[HOP_RUN_FRAMES], 200f, GROUND - lift, sin(t * 2.1f) * 3f, 1f, 1f) }
            title(c, PUDDLE_HOP_TITLE, 90f, 50f, BERRY)
        }
    }

    private inline fun frame(c: Canvas, width: Float, height: Float, body: () -> Unit) {
        val scale = minOf(width, height) / 400f
        c.save()
        c.translate((width - 400 * scale) / 2, (height - 400 * scale) / 2)
        c.scale(scale, scale)
        body()
        c.restore()
    }

    private fun across(d: Float) = (HopTrack.PLAYER_X + d - game.distance) * 400f

    private fun x(obstacle: Obstacle) = across(obstacle.place(game.distance))

    private fun steppingStones(c: Canvas, pond: StonePond, t: Float) {
        val left = across(pond.near)
        val right = across(pond.far)
        if (right < -20f || left > 420f) return
        val gaps = game.obstacles.filter { it.pond === pond }.map { across(it.near)..across(it.far) }
        obstacles.stones(c, left, right, gaps, t, sky.rim)
    }

    // ------------------------------------------------------------------ the meadow

    private fun backdrop(c: Canvas, scroll: Float, t: Float, sunX: Float, sunY: Float, rainbow: Float) {
        fill.shader = sky.sky
        c.drawRect(0f, 0f, 400f, HORIZON + 4f, fill)
        fill.shader = null
        if (sky.night > 0f) stars(c, t)
        sun(c, sunX, sunY, t)
        if (rainbow > 0f) rainbow(c, rainbow)
        // low in the sky, clear of the sun, the counter and the words
        cloud(c, wrap(40f - scroll * .05f - t * 3f), 198f, 70f)
        cloud(c, wrap(230f - scroll * .08f - t * 4f), 178f, 52f)
        cloud(c, wrap(400f - scroll * .06f - t * 3.4f), 216f, 60f)
        hill(c, scroll * .16f, 48f, 330f, .6f, sky.hillFar)
        hill(c, scroll * .36f, 26f, 236f, 2.4f, sky.hillNear)
        fill.shader = sky.grass
        c.drawRect(0f, HORIZON, 400f, 400f, fill)
        fill.shader = null
        stroke.color = 0x55FFFFFF
        stroke.strokeWidth = 3f
        c.drawLine(0f, HORIZON + 1.5f, 400f, HORIZON + 1.5f, stroke)
        meadow(c, scroll)
    }

    private fun wrap(x: Float) = (x % 540f + 540f) % 540f - 70f

    private fun sun(c: Canvas, x: Float, y: Float, t: Float) {
        c.save()
        c.translate(x, y)
        val breath = 1f + .04f * sin(t * 1.3f)
        c.scale(breath, breath)
        fill.shader = sky.glow
        c.drawCircle(0f, 0f, 58f, fill)
        fill.shader = null
        c.restore()
        fill.color = sky.sun
        c.drawCircle(x, y, 25f, fill)
        fill.color = 0x66FFFFFF
        c.drawCircle(x - 8f, y - 9f, 9f, fill)
        // a sleepy happy face
        stroke.color = sky.sunInk
        stroke.strokeWidth = 2.4f
        for (side in -1..1 step 2) {
            box.set(x + side * 9f - 4.5f, y - 6f, x + side * 9f + 4.5f, y + 2f)
            c.drawArc(box, 200f, 140f, false, stroke)
        }
        box.set(x - 6f, y - 1f, x + 6f, y + 10f)
        c.drawArc(box, 25f, 130f, false, stroke)
        fill.color = 0x77FF9A9A
        c.drawCircle(x - 15f, y + 6f, 4f, fill)
        c.drawCircle(x + 15f, y + 6f, 4f, fill)
    }

    private fun rainbow(c: Canvas, alpha: Float) {
        stroke.strokeCap = Paint.Cap.BUTT
        stroke.strokeWidth = 7f
        RAINBOW.forEachIndexed { i, colour ->
            val r = 176f - i * 6.5f
            stroke.color = colour
            stroke.alpha = (alpha * 215).toInt()
            box.set(200f - r, 318f - r, 200f + r, 318f + r)
            c.drawArc(box, 180f, 180f, false, stroke)
        }
        stroke.alpha = 255
        stroke.strokeCap = Paint.Cap.ROUND
    }

    /** A flat-bottomed pile of puffs. */
    private fun cloud(c: Canvas, x: Float, y: Float, w: Float) {
        fill.color = sky.cloud
        val r = w * .26f
        // one outline, so a see-through night cloud shows no seams
        path.reset()
        path.addCircle(x - w * .26f, y, r * .82f, Path.Direction.CW)
        path.addCircle(x + w * .24f, y + r * .08f, r * .74f, Path.Direction.CW)
        path.addCircle(x, y - r * .34f, r * 1.02f, Path.Direction.CW)
        box.set(x - w * .5f, y, x + w * .5f, y + r * .8f)
        path.addRoundRect(box, r * .4f, r * .4f, Path.Direction.CW)
        c.drawPath(path, fill)
    }

    private fun stars(c: Canvas, t: Float) {
        for (i in 0 until 34) {
            val shine = .55f + .45f * sin(t * (1.2f + hash(i, 23)) + i * 2.1f)
            fill.color = if (i % 4 == 0) 0xFFFFEFB0.toInt() else Color.WHITE
            fill.alpha = (sky.night * shine * 230).toInt()
            c.drawCircle(400f * hash(i, 21), 12f + 190f * hash(i, 22), 1.1f + 1.5f * hash(i, 24), fill)
        }
        fill.alpha = 255
    }

    private fun hill(c: Canvas, shift: Float, rise: Float, length: Float, turn: Float, colour: Int) {
        path.reset()
        path.moveTo(0f, 400f)
        var x = 0f
        while (x <= 400f) {
            path.lineTo(x, HORIZON + 2f - rise * (.5f + .5f * sin((x + shift) * 2f * PI.toFloat() / length + turn)))
            x += 8f
        }
        path.lineTo(400f, 400f)
        path.close()
        fill.color = colour
        c.drawPath(path, fill)
    }

    /** Tufts along the horizon and flowers in the front grass, the same ones every time they scroll by. */
    private fun meadow(c: Canvas, scroll: Float) {
        val first = floor(scroll / CELL).toInt() - 1
        for (i in first..first + 11) {
            val left = i * CELL - scroll
            tuft(c, left + CELL * hash(i, 1), HORIZON + 9f + 6f * hash(i, 2), 4.5f)
            val x = left + CELL * hash(i, 3)
            val y = GROUND + 30f + 62f * hash(i, 4)
            val kind = (hash(i, 5) * 6).toInt()
            if (kind < 4) flower(c, x, y, 5.5f + 2.5f * hash(i, 6), kind) else tuft(c, x, y, 7f)
        }
    }

    private fun tuft(c: Canvas, x: Float, y: Float, tall: Float) {
        stroke.color = sky.tuft
        stroke.strokeWidth = tall * .34f
        c.drawLine(x, y, x - tall * .55f, y - tall * .8f, stroke)
        c.drawLine(x, y, x, y - tall, stroke)
        c.drawLine(x, y, x + tall * .55f, y - tall * .8f, stroke)
    }

    private fun flower(c: Canvas, x: Float, y: Float, r: Float, kind: Int) {
        fill.color = PETALS[kind]
        for (i in 0 until 5) {
            val a = i * 2f * PI.toFloat() / 5f - PI.toFloat() / 2f
            c.drawCircle(x + cos(a) * r * .68f, y + sin(a) * r * .68f, r * .52f, fill)
        }
        fill.color = if (kind == 2) 0xFFFFA24D.toInt() else 0xFFFFD45C.toInt()
        c.drawCircle(x, y, r * .42f, fill)
    }

    private fun hash(i: Int, salt: Int): Float {
        var h = i * 374761393 + salt * 668265263
        h = (h xor (h ushr 13)) * 1274126177
        return ((h xor (h ushr 16)) and 0xffff) / 65536f
    }

    // ------------------------------------------------------------------ hearts and stars

    /** The heart or star of an obstacle; once caught it flies up to the counter. */
    private fun prize(c: Canvas, obstacle: Obstacle, t: Float) {
        val x = across(obstacle.d)
        // a heart under a bough hangs low: run on, and it is yours
        val home = when (obstacle.kind) {
            HopKind.BRANCH -> LOW_HEART_Y
            HopKind.POND -> POND_HEART_Y
            else -> HEART_Y
        }
        val star = obstacle.kind == HopKind.STAR
        if (obstacle.heartAt < 0f) {
            // the hearts still waiting fade away under the result
            val alpha = if (game.phase == HopPhase.SPLASHED) 1f - smooth(game.splashT / .25f) else 1f
            if (x !in -24f..424f || alpha <= 0f) return
            val y = home + sin(t * 2.6f + obstacle.d * 7f) * 4f
            if (star) starAt(c, x, y, 17f + sin(t * 5f), sin(t * 2f) * .2f, alpha) else heartAt(c, x, y, 11f, alpha)
            return
        }
        val u = (game.time - obstacle.heartAt) / CATCH_TIME
        if (u >= 1f) return
        val e = smooth(u)
        val px = x + (COUNTER_X - x) * e
        val py = home + (COUNTER_Y - home) * e
        val size = 11f + 5f * sin(u * PI.toFloat()) - 4f * e
        if (star) starAt(c, px, py, size * 1.5f, u * 5f, 1f) else heartAt(c, px, py, size, 1f)
        stroke.color = Color.WHITE
        stroke.alpha = ((1f - u) * 220).toInt()
        stroke.strokeWidth = 2.5f
        c.drawCircle(x, home, 10f + 22f * u, stroke)
        stroke.alpha = 255
    }

    /** A plump gold star with a sleepy smile. */
    private fun starAt(c: Canvas, x: Float, y: Float, size: Float, turn: Float, alpha: Float) {
        c.save()
        c.translate(x, y)
        c.rotate(turn * 180f / PI.toFloat())
        star(0f, 0f, size, -PI.toFloat() / 2f)
        stroke.color = 0xFFF7B53C.toInt()
        stroke.alpha = (alpha * 255).toInt()
        stroke.strokeWidth = 7f
        c.drawPath(path, stroke)
        fill.color = 0xFFFFE07A.toInt()
        fill.alpha = (alpha * 255).toInt()
        c.drawPath(path, fill)
        stroke.color = 0xFFFFE07A.toInt()
        stroke.alpha = (alpha * 255).toInt()
        stroke.strokeWidth = 3f
        c.drawPath(path, stroke)
        stroke.color = 0xFFB9772A.toInt()
        stroke.alpha = (alpha * 255).toInt()
        stroke.strokeWidth = size * .1f
        for (side in -1..1 step 2) c.drawPoint(side * size * .24f, -size * .06f, stroke)
        box.set(-size * .18f, -size * .08f, size * .18f, size * .24f)
        c.drawArc(box, 25f, 130f, false, stroke)
        stroke.alpha = 255
        fill.alpha = 255
        c.restore()
    }

    private fun heartAt(c: Canvas, x: Float, y: Float, size: Float, alpha: Float) {
        c.save()
        c.translate(x, y)
        c.scale(size, size)
        fill.color = HEART_DARK
        fill.alpha = (alpha * 255).toInt()
        c.drawPath(heart, fill)
        c.scale(.86f, .86f)
        c.translate(0f, -.06f)
        fill.color = HEART
        fill.alpha = (alpha * 255).toInt()
        c.drawPath(heart, fill)
        fill.color = Color.WHITE
        fill.alpha = (alpha * 170).toInt()
        c.drawOval(-.72f, -.62f, -.3f, -.28f, fill)
        fill.alpha = 255
        c.restore()
    }

    // ------------------------------------------------------------------ the Friend

    private fun player(c: Canvas, t: Float) {
        val home = HopTrack.PLAYER_X * 400f
        val hit = game.splashed
        if (hit != null) {
            // slide into the middle of the puddle, or sit down beside what was bumped, and wobble to a stop
            val settle = (game.splashT / .2f).coerceAtMost(1f)
            val e = settle * (2f - settle)
            val wobble = exp(-game.splashT * 7f) * cos(game.splashT * 21f)
            val dry = hit.kind.solid || hit.kind == HopKind.BRANCH
            val seat = when {
                hit.kind == HopKind.BRANCH -> home
                !hit.kind.solid -> x(hit)
                game.distance > hit.d -> x(hit) + 62f
                else -> x(hit) - 62f
            }
            val x = home + (seat - home) * e
            val fall = game.fallFrom * HOP_LIFT * (1f - (game.splashT / .28f).coerceAtMost(1f).let { it * it })
            val sink = if (dry) 0f else 9f * e
            if (dry) shadow(c, x, fall / HOP_LIFT)
            friend?.let { figure(c, it[HOP_RUN_FRAMES + 1], x, GROUND - fall + sink + sin(t * 2.2f) * .8f, wobble * 4f, 1f + .07f * wobble, 1f - .09f * wobble) }
            return
        }
        val h = game.height
        shadow(c, home, h)
        val frames = friend ?: return
        // the head goes down to fit under a bough
        val duck = game.obstacles.firstOrNull { it.kind == HopKind.BRANCH && it.far + .1f > game.distance }
            ?.let { smooth((.12f + it.half - abs(it.d - game.distance)) / .12f) } ?: 0f
        if (game.jumping) {
            val u = game.jumpT / game.airtime
            // pushed off short and wide, stretched tall in the air
            val stretch = .07f * sin(u * PI.toFloat()) - .06f * exp(-u * 16f) - .06f * exp(-(1f - u) * 16f)
            figure(c, frames[HOP_RUN_FRAMES], home, GROUND - h * HOP_LIFT, (u - .5f) * 12f, 1f - stretch * .7f, 1f + stretch)
        } else {
            val step = floor(game.distance * STRIDES * HOP_RUN_FRAMES).toInt().mod(HOP_RUN_FRAMES)
            figure(c, frames[step], home, GROUND, 0f, 1f + .06f * duck, 1f - .2f * duck)
        }
    }

    private fun shadow(c: Canvas, x: Float, height: Float) {
        val k = 1f - .4f * height
        fill.color = 0xFF3E7D52.toInt()
        fill.alpha = (70 * k).toInt()
        c.drawOval(x - 38f * k, GROUND - 4f, x + 38f * k, GROUND + 8f, fill)
        fill.alpha = 255
    }

    /** One frame of the Friend with its feet at ([x], [feet]), leaning by [tilt] degrees. */
    private fun figure(c: Canvas, frame: Bitmap, x: Float, feet: Float, tilt: Float, wide: Float, tall: Float) {
        c.save()
        c.translate(x, feet)
        c.rotate(tilt, 0f, -FRIEND * .4f)
        c.scale(wide, tall)
        box.set(-FRIEND / 2f, -FRIEND * FEET, FRIEND / 2f, FRIEND * (1f - FEET))
        c.drawBitmap(frame, null, box, picture)
        c.restore()
    }

    /** Drops thrown up by the splash, then slow rings spreading over the water. */
    private fun spray(c: Canvas, x: Float, age: Float, colour: Int) {
        val y = GROUND + 3f
        fill.color = colour
        for (i in 0 until 9) {
            val a = (-160f + i * 17.5f) * PI.toFloat() / 180f
            val v = 150f + 60f * hash(i, 9)
            val dx = cos(a) * v * age
            val dy = sin(a) * v * age + 280f * age * age
            if (dy > 6f) continue
            fill.alpha = 235
            c.drawCircle(x + dx, y - 4f + dy, 4.2f - 1.6f * hash(i, 10), fill)
        }
        fill.alpha = 255
        stroke.color = Color.WHITE
        stroke.strokeWidth = 1.8f
        for (ring in 0..1) {
            val u = ((age - ring * .32f) % 1.5f) / 1.5f
            if (age < ring * .32f) continue
            stroke.alpha = ((1f - u) * 170).toInt()
            c.drawOval(x - 16f - 26f * u, y - 3f - 5f * u, x + 16f + 26f * u, y + 3f + 5f * u, stroke)
        }
        stroke.alpha = 255
    }

    /** A soft ring of hearts and stars where two friends bumped into each other. */
    private fun puff(c: Canvas, age: Float) {
        val u = age / .8f
        if (u >= 1f) return
        val x = HopTrack.PLAYER_X * 400f + 34f
        for (i in 0 until 6) {
            val a = (-170f + i * 32f) * PI.toFloat() / 180f
            val reach = 24f + 46f * (1f - (1f - u) * (1f - u))
            val px = x + cos(a) * reach
            val py = GROUND - 24f + sin(a) * reach
            if (i % 2 == 0) heartAt(c, px, py, 7f * (1f - u) + 1f, 1f - u) else {
                star(px, py, 8f * (1f - u) + 1f, a)
                fill.color = 0xFFFFE27A.toInt()
                c.drawPath(path, fill)
            }
        }
    }

    // ------------------------------------------------------------------ cheering

    /** How strongly the rainbow shows: in quickly at every tenth heart, out again a few seconds later. */
    private fun cheer(): Float {
        val age = game.time - game.cheerAt
        if (age < 0f || age > CHEER_SECONDS) return 0f
        return smooth(age / .4f) * (1f - smooth((age - (CHEER_SECONDS - 1.2f)) / 1.2f))
    }

    private fun smooth(v: Float): Float {
        val u = v.coerceIn(0f, 1f)
        return u * u * (3f - 2f * u)
    }

    /** Little stars bursting round the Friend at a cheer. */
    private fun sparkles(c: Canvas) {
        val u = (game.time - game.cheerAt) / .9f
        if (u < 0f || u >= 1f) return
        val x = HopTrack.PLAYER_X * 400f
        val y = GROUND - game.height * HOP_LIFT - FRIEND * .5f
        for (i in 0 until 8) {
            val a = i * PI.toFloat() / 4f + .3f
            val reach = 46f + 52f * (1f - (1f - u) * (1f - u))
            star(x + cos(a) * reach, y + sin(a) * reach * .85f, 8f * (1f - u) + 1f, a)
            fill.color = if (i % 2 == 0) 0xFFFFE27A.toInt() else 0xFFFFFFFF.toInt()
            c.drawPath(path, fill)
        }
    }

    private fun star(cx: Float, cy: Float, r: Float, turn: Float) {
        path.reset()
        for (i in 0 until 10) {
            val rr = if (i % 2 == 0) r else r * .46f
            val a = turn + i * PI.toFloat() / 5f
            if (i == 0) path.moveTo(cx + rr * cos(a), cy + rr * sin(a)) else path.lineTo(cx + rr * cos(a), cy + rr * sin(a))
        }
        path.close()
    }

    // ------------------------------------------------------------------ words and numbers

    private fun counter(c: Canvas) {
        val count = game.hearts.toString()
        text.typeface = type
        text.textSize = 19f
        val w = 44f + text.measureText(count)
        val last = game.obstacles.maxOfOrNull { it.heartAt } ?: -1f
        val since = game.time - last - CATCH_TIME
        val pop = if (last >= 0f && since in 0f..(.25f)) 1f + .16f * sin(since / .25f * PI.toFloat()) else 1f
        c.save()
        c.scale(pop, pop, COUNTER_X, COUNTER_Y)
        fill.color = 0xEEFFFFFF.toInt()
        c.drawRoundRect(200f - w / 2f, 27f, 200f + w / 2f, 55f, 14f, 14f, fill)
        heartAt(c, 200f - w / 2f + 17f, COUNTER_Y + .5f, 7.5f, 1f)
        text.color = INK
        c.drawText(count, 200f + 11f, 47.5f, text)
        c.restore()
    }

    private fun result(c: Canvas) {
        val show = smooth((game.splashT - .25f) / .3f)
        if (show == 0f) return
        val rise = (1f - show) * 10f
        val (word, ink) = ending(game.splashed?.kind)
        title(c, word, 98f + rise, 46f, ink, show)
        val count = game.hearts.toString()
        text.typeface = type
        text.textSize = 30f
        val w = text.measureText(count)
        heartAt(c, 200f - w / 2f - 6f, 127f + rise, 11f, show)
        text.color = ink(sky.night)
        text.alpha = (show * 255).toInt()
        c.drawText(count, 200f + 14f, 138f + rise, text)
        if (newBest || best > 0) {
            text.textSize = 15f
            text.color = if (newBest && sky.night < .5f) BERRY else ink(sky.night)
            text.alpha = (show * (if (newBest) 255 else 190)).toInt()
            c.drawText(if (newBest) "New best!" else "Best $best", 200f, 160f + rise, text)
        }
        text.alpha = 255
        if (game.splashT > RETRY_AFTER) {
            // a big, child-sized button, the same as every game's play-again (the scene is 400 across)
            val w = AgainButton.WIDTH * 400f; val h = AgainButton.HEIGHT * 400f
            val left = 200f - w / 2f; val top = AgainButton.CENTER_Y * 400f - h / 2f
            fill.color = 0x33B03A6A
            c.drawRoundRect(left, top + 4f, left + w, top + h + 4f, h / 2f, h / 2f, fill)
            fill.color = BERRY
            c.drawRoundRect(left, top, left + w, top + h, h / 2f, h / 2f, fill)
            text.textSize = AgainButton.TEXT * 400f
            text.color = Color.WHITE
            c.drawText("Hop again", 200f, top + h / 2f - (text.ascent() + text.descent()) / 2f, text)
        }
    }

    /** The words' own colour, turning white as the sky gets dark. */
    private fun ink(night: Float) = if (night > .5f) Color.WHITE else INK

    private fun ending(kind: HopKind?): Pair<String, Int> = when (kind) {
        HopKind.MUD -> "Squelch!" to 0xFF9A6B50.toInt()
        HopKind.HEDGEHOG -> "Boop!" to 0xFFA8735A.toInt()
        HopKind.BALL -> "Boing!" to 0xFFE0823A.toInt()
        HopKind.FROG -> "Ribbit!" to 0xFF3F9A5B.toInt()
        HopKind.BRANCH -> "Rustle!" to 0xFFD9568A.toInt()
        else -> "Splash!" to WATER_INK
    }

    /** A big round word with a soft white edge so it reads on sky, cloud or sun. */
    private fun title(c: Canvas, words: String, baseline: Float, size: Float, colour: Int, alpha: Float = 1f) {
        text.typeface = type
        text.textSize = size
        text.style = Paint.Style.STROKE
        text.strokeJoin = Paint.Join.ROUND
        text.strokeWidth = size * .2f
        text.color = Color.WHITE
        text.alpha = (alpha * 235).toInt()
        c.drawText(words, 200f, baseline, text)
        text.style = Paint.Style.FILL
        text.color = colour
        text.alpha = (alpha * 255).toInt()
        c.drawText(words, 200f, baseline, text)
        text.alpha = 255
    }

    private companion object {
        /** The line the feet run along, and the far edge of the grass. */
        const val GROUND = 294f
        const val HORIZON = 262f
        const val HEART_Y = 142f
        const val POND_HEART_Y = 160f
        const val LOW_HEART_Y = 226f
        const val HOP_LIFT = 86f
        /** The Friend's picture is this wide and tall; its feet are this far down it. */
        const val FRIEND = 160f
        const val FEET = .954f
        const val STRIDES = 5.5f
        const val CELL = 46f
        const val COUNTER_X = 200f
        const val COUNTER_Y = 41f
        const val CATCH_TIME = .4f
        const val CHEER_SECONDS = 4.5f
        const val RETRY_AFTER = .6f

        const val WATER_INK = 0xFF3A8CCB.toInt()
        const val HEART = 0xFFFF7FA8.toInt()
        const val HEART_DARK = 0xFFEE5A8C.toInt()
        const val BERRY = 0xFFF0568C.toInt()
        const val INK = 0xFF46557A.toInt()

        val RAINBOW = intArrayOf(0xFFFF9AA8.toInt(), 0xFFFFC48A.toInt(), 0xFFFFE98A.toInt(), 0xFFA8E6A1.toInt(), 0xFF9AD0FF.toInt(), 0xFFC9B0FF.toInt())
        val PETALS = intArrayOf(0xFFFFB3CF.toInt(), 0xFFFFFFFF.toInt(), 0xFFFFE27A.toInt(), 0xFFD9C2FF.toInt())
        val COVER_PUDDLE = Obstacle(HopKind.PUDDLE, 0f, .11f, duck = true)
    }
}
