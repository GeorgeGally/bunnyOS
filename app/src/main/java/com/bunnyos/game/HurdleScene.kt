package com.bunnyos.game

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import com.bunnyos.R
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

private const val STRIDE_CYCLES_PER_TRACK_WIDTH = 1.9f

internal class HurdleScene(private val game: HurdleGame) {
    var best = 0
    var onStart: () -> Unit = {}
    var haptic: (Boolean) -> Unit = {}

    private val ink = 0xff203139.toInt()
    private val chalk = 0xffffefce.toInt()
    private val clay = 0xffef914d.toInt()
    private val outer = 0xffc66839.toInt()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private lateinit var player: HurdleAthlete
    private lateinit var insideRunner: HurdleAthlete
    private lateinit var outsideRunner: HurdleAthlete

    private val runnerScale = HurdleTrack.ART_SCALE * 1.45f
    private val barScale = HurdleTrack.ART_SCALE * 1.15f

    fun loadRunners(resources: Resources) {
        player = HurdleAthlete(resources, R.drawable.hurdler_red)
        insideRunner = HurdleAthlete(resources, R.drawable.hurdler_blue)
        outsideRunner = HurdleAthlete(resources, R.drawable.hurdler_navy)
    }
    private val display = Typeface.create("sans-serif-condensed", Typeface.BOLD_ITALIC)
    private val label = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val grain = Paint().apply {
        val random = Random(41)
        val pixels = IntArray(128 * 128) {
            if (random.nextBoolean()) Color.argb(random.nextInt(14), 90, 43, 25)
            else Color.argb(random.nextInt(21), 255, 247, 223)
        }
        shader = BitmapShader(Bitmap.createBitmap(pixels, 128, 128, Bitmap.Config.ARGB_8888),
            Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    }

    fun tap() {
        when (game.phase) {
            HurdlePhase.HOME -> onStart()
            HurdlePhase.CRASHED -> if (game.crashT > 0.45f) onStart()
            HurdlePhase.PLAYING -> if (!game.jumping) {
                game.tap()
                haptic(false)
            }
        }
    }

    fun draw(scope: DrawScope) = with(scope) {
        drawIntoCanvas {
            val c = it.nativeCanvas
            val scale = size.minDimension / 400f
            c.drawColor(outer)
            c.save()
            c.translate((size.width - 400 * scale) / 2, (size.height - 400 * scale) / 2)
            c.scale(scale, scale)
            val home = game.phase == HurdlePhase.HOME
            track(c, if (home) 0f else game.distance)
            if (home) cover(c) else race(c)
            c.restore()
        }
    }

    private fun track(c: Canvas, distance: Float) {
        val laneWidth = HurdleTrack.LANE_W * 400
        val left = lane(0) - laneWidth / 2
        val right = 400f - left
        rect(c, left, 0f, right, 400f, clay)
        c.drawRect(0f, 0f, 400f, 400f, grain)
        for (i in 0..HurdleTrack.LANES) {
            val x = left + i * laneWidth
            rect(c, x - 0.75f, 0f, x + 0.75f, 400f, chalk)
        }
        val start = 291f + distance * 400
        if (start < 401f) {
            rect(c, left, start, right, start + 2, chalk)
            for (i in 0 until HurdleTrack.LANES) {
                val x = lane(i)
                text(c, "${i + 1}", x, start + 19, 18f, chalk, display)
                rect(c, x - 17, start + 23, x + 17, start + 24, chalk)
            }
        }
    }

    private fun cover(c: Canvas) {
        hurdle(c, lane(1), 187f)
        hurdle(c, lane(2), 221f)
        hurdle(c, lane(3), 144f)
        insideRunner.draw(c, lane(1), 176f, 0.98f * runnerScale, stride = 0.16f)
        outsideRunner.draw(c, lane(3), 246f, 0.98f * runnerScale, stride = 0.62f)
        player.draw(c, lane(2), 237f, 1.21f * runnerScale, stride = 0f, jump = 0.49f)
        text(c, "Hurdles", 197f, 115f, 76f, ink, display)
        if (best > 0) text(c, "Best  $best", 200f, 46f, 14f, ink)
        button(c, "Tap to race")
    }

    private fun race(c: Canvas) {
        val y = HurdleTrack.PLAYER_Y * 400
        val stride = game.distance * STRIDE_CYCLES_PER_TRACK_WIDTH
        val crashed = game.phase == HurdlePhase.CRASHED
        // Leave the result and replay areas clear while keeping the struck bar in view.
        val visible = if (crashed) 159f..307f else -15f..401f
        for (bar in game.hurdles) {
            val top = y - (bar.d - game.distance) * 400
            if (top - 76f * runnerScale in visible) hurdle(c, lane(1), top - 76f * runnerScale)
            if (top + 53f * runnerScale in visible) hurdle(c, lane(3), top + 53f * runnerScale)
            if (top in visible) hurdle(c, lane(2), top)
            if (!crashed && bar.d > game.distance && top in -130f * runnerScale..y) {
                val mark = top + game.speed * HurdleTrack.TAKEOFF_SECONDS * 400
                val active = abs(mark - y) < game.speed * 0.12f * 400
                val colour = if (active) ink else chalk
                for (side in -1..1 step 2) {
                    val x = lane(2) + side * 19f * barScale
                    line(c, x, mark, x - side * 7f * barScale, mark, 2.8f * barScale, colour)
                }
            }
        }
        rival(c, insideRunner, 1, y - 58f * runnerScale + sin(game.distance * 2f) * 15f * runnerScale, -76f * runnerScale, stride + 0.31f)
        rival(c, outsideRunner, 3, y + 32f * runnerScale - sin(game.distance * 1.5f) * 20f * runnerScale, 53f * runnerScale, stride - 0.16f)
        val jump = if (game.jumping) game.jumpT / HurdleTrack.JUMP_SECONDS else null
        val brake = if (crashed) game.crashT / 0.32f else null
        player.draw(c, lane(2), y + 5f * runnerScale, 1.16f * runnerScale, stride, jump, brake)
        if (crashed) {
            text(c, game.cleared.toString(), 197f, 100f, 75f, ink, display)
            text(c, if (game.cleared == 1) "hurdle cleared" else "hurdles cleared", 200f, 122f, 16f, ink)
            if (best > 0) text(c, "Best  $best", 200f, 146f, 14f, ink)
            if (game.crashT > 0.45f) button(c, "Race again")
        } else {
            val count = game.cleared.toString()
            val w = 33f + count.length * 12
            paint.color = ink
            c.drawRoundRect(200 - w / 2, 27f, 200 + w / 2, 55f, 14f, 14f, paint)
            val x = 207 - w / 2
            line(c, x, 38f, x + 12, 38f, 2f, chalk)
            line(c, x + 1, 38f, x + 1, 46f, 2f, chalk)
            line(c, x + 11, 38f, x + 11, 46f, 2f, chalk)
            text(c, count, 208f, 47f, 18f, chalk, display)
            if (game.cleared == 0) text(c, "Tap at the marks", 200f, 351f, 15f, ink)
        }
    }

    private fun rival(c: Canvas, runner: HurdleAthlete, laneIndex: Int, y: Float, stagger: Float, stride: Float) {
        // The camera stops with the player. The other two athletes finish their strides and pass.
        val progress = game.crashT * game.speed
        val runnerY = y - progress * 400
        val opacity = (1f - game.crashT / 0.42f).coerceIn(0f, 1f)
        if (opacity == 0f) return
        val playerY = HurdleTrack.PLAYER_Y * 400
        val nearest = game.hurdles.minByOrNull { abs(playerY - (it.d - game.distance) * 400 + stagger - runnerY) }
        val barY = nearest?.let { playerY - (it.d - game.distance) * 400 + stagger }
        val phase = barY?.let { 0.5f + (it - runnerY) / (400 * game.speed * HurdleTrack.JUMP_SECONDS) }
        runner.draw(c, lane(laneIndex), runnerY, 0.98f * runnerScale, stride + progress * STRIDE_CYCLES_PER_TRACK_WIDTH,
            jump = phase?.takeIf { it in 0f..1f }, opacity = opacity)
    }

    private fun hurdle(c: Canvas, x: Float, y: Float) {
        val shade = 0xffad5a36.toInt()
        c.save()
        c.translate(x, y)
        c.scale(barScale, barScale)
        for (side in -1..1 step 2) {
            val post = side * 21f
            line(c, post, 7f, post + 12, 13f, 1.7f, shade)
            line(c, post, 0f, post, 8f, 2.2f, ink)
        }
        line(c, -9f, 13f, 33f, 13f, 2f, shade)
        rect(c, -22f, -1.8f, 22f, 1.8f, ink)
        for (offset in -1..1) {
            val mark = 13f * offset
            rect(c, mark - 3.7f, -1.8f, mark + 3.7f, 1f, chalk)
        }
        c.restore()
    }

    private fun button(c: Canvas, title: String) {
        paint.color = ink
        c.drawRoundRect(143f, 327f, 257f, 358f, 15.5f, 15.5f, paint)
        text(c, title, 200f, 348f, 16f, chalk)
    }

    private fun lane(i: Int) = HurdleTrack.laneCentre(i) * 400
    private fun rect(c: Canvas, x: Float, y: Float, right: Float, bottom: Float, colour: Int) {
        paint.color = colour
        c.drawRect(x, y, right, bottom, paint)
    }

    private fun line(c: Canvas, x: Float, y: Float, x2: Float, y2: Float, width: Float, colour: Int) {
        paint.color = colour
        paint.strokeWidth = width
        c.drawLine(x, y, x2, y2, paint)
    }

    private fun text(c: Canvas, value: String, x: Float, y: Float, size: Float, colour: Int, face: Typeface = label) {
        paint.color = colour
        paint.typeface = face
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = size
        c.drawText(value, x, y, paint)
    }
}
