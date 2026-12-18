package com.bunnyos.game

import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import com.bunnyos.Accent
import com.bunnyos.face.rememberFrames
import com.bunnyos.friends.Figure
import com.bunnyos.friends.YAWN_FRAMES
import com.bunnyos.friends.rememberFriendFrames
import com.bunnyos.pages.PageContext
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** The whole Games section while games are closed: the Friend yawning on the moon at bedtime, or reading at school. A tap makes it hop; swiping leaves. */
@Composable
internal fun GamesAsleepPage(ctx: PageContext, block: GamesBlock) {
    val context = LocalContext.current
    val calm = remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    val bedtime = block.why == Asleep.BEDTIME
    val friend = rememberFriendFrames(if (bedtime) Figure.YAWN else Figure.READ, 320)
    val art = remember { AsleepArt(Typeface.Builder(context.assets, "fonts/Fredoka.ttf").setFontVariationSettings("'wght' 600, 'wdth' 100").build()) }
    val lines = block.lines()
    val hop = remember { SleepyHop() }
    val hum = remember { lazy { HopSounds.staticTrack(HopSounds.Tunes.sleepy()) } }
    DisposableEffect(Unit) { onDispose { if (hum.isInitialized()) hum.value?.release() } }
    val frame = rememberFrames(ctx.active && !calm) { hop.step(it) }
    fun tap() {
        if (!calm) hop.tap()
        // never a sound in class
        if (GamesCurfew.block?.why == Asleep.BEDTIME) HopSounds.replay(hum.value)
    }
    Canvas(
        Modifier
            .fillMaxSize()
            .semantics {
                contentDescription = "${lines.first} ${lines.second}"
                onClick(label = "Hop") { tap(); true }
            }
            .pointerInput(Unit) { detectTapGestures { tap() } }
    ) {
        val t = if (calm) 0f else (frame / 1e9 % 3600.0).toFloat()
        drawIntoCanvas { art.draw(it.nativeCanvas, size.minDimension, t, hop, bedtime, friend?.map { f -> f.asAndroidBitmap() }, lines) }
    }
}

private class AsleepArt(type: Typeface) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = type; textAlign = Paint.Align.CENTER; color = CREAM }
    private val path = Path()

    fun draw(c: android.graphics.Canvas, s: Float, t: Float, hop: SleepyHop, bedtime: Boolean, friend: List<android.graphics.Bitmap>?, lines: Pair<String, String>) {
        paint.alpha = 255
        paint.shader = RadialGradient(s * .5f, s * .36f, s * .68f, if (bedtime) NIGHT_LIT else BOARD_LIT, if (bedtime) NIGHT else BOARD, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, s, s, paint)
        paint.shader = null
        if (bedtime) night(c, s, t, hop, friend) else school(c, s, t, hop, friend)
        drifting(c, s, hop, bedtime)
        text.alpha = 255
        text.textSize = s * .085f
        val k = min(1f, min(fit(lines.first, s, LINE_1), fit(lines.second, s, LINE_2)))
        text.textSize *= k
        c.drawText(lines.first, s / 2f, s * LINE_1, text)
        c.drawText(lines.second, s / 2f, s * LINE_2, text)
    }

    /** How much larger [words] could be and still fit across the round screen at height [y]. */
    private fun fit(words: String, s: Float, y: Float): Float {
        val down = y + .01f - .5f
        return 2f * sqrt(.25f - down * down) * s * .93f / text.measureText(words)
    }

    private fun night(c: android.graphics.Canvas, s: Float, t: Float, hop: SleepyHop, friend: List<android.graphics.Bitmap>?) {
        for ((i, star) in STARS.withIndex()) {
            paint.color = CREAM
            paint.alpha = (150 + 90 * sin(t * 1.1f + i * 1.9f)).roundToInt()
            c.drawCircle(s * star.first, s * star.second, s * .009f, paint)
            // a tap lights them up, each twinkling in its own time
            val shine = hop.glow * (.65f + .35f * sin(t * 9f + i * 2.3f))
            if (shine > .02f) sparkle(c, s * star.first, s * star.second, s * .036f * shine, CREAM, 255)
        }
        paint.color = MOON
        // the moon gives a little under a landing
        val dip = s * .1f * (-hop.stretch).coerceAtLeast(0f)
        c.save()
        c.translate(0f, dip)
        // a crescent lying back, its lower horn the seat
        path.reset()
        path.addCircle(s * .47f, s * .37f, s * .28f, Path.Direction.CW)
        val bite = Path().apply { addCircle(s * .57f, s * .29f, s * .235f, Path.Direction.CW) }
        path.op(bite, Path.Op.DIFFERENCE)
        c.drawPath(path, paint)
        // rest for a while, then one slow yawn; a hop starts the rest again
        val beat = hop.rested % 6f
        val open = if (beat < 3.6f) 0f else sin((beat - 3.6f) / 2.4f * PI.toFloat())
        val breath = 1f + .012f * sin(t * 1.6f)
        val pose = if (hop.moving) YAWN_FRAMES + 1 else (open * YAWN_FRAMES).roundToInt()
        val floor = s * (.585f - .075f * hop.height)
        squash(c, hop.stretch, s * .56f, floor)
        friend?.let { picture(c, it[pose.coerceIn(0, it.lastIndex)], s * .56f, floor, s * .43f, breath) }
        c.restore()
    }

    private fun school(c: android.graphics.Canvas, s: Float, t: Float, hop: SleepyHop, friend: List<android.graphics.Bitmap>?) {
        val blink = t % 4.2f > 4.05f
        val floor = s * (.63f - .05f * hop.height)
        c.save()
        squash(c, hop.stretch, s * .5f, floor)
        friend?.let { picture(c, it[if (blink || hop.moving) 1 else 0], s * .5f, floor, s * .52f, 1f + .008f * sin(t * 1.6f)) }
        book(c, s * .5f, floor - s * .07f, s)
        c.restore()
    }

    /** What a tap sends floating up beside the Friend's head: a z from the moon, a little star from the book. */
    private fun drifting(c: android.graphics.Canvas, s: Float, hop: SleepyHop, bedtime: Boolean) {
        for (age in hop.drifts) {
            val k = age / SleepyHop.DRIFT
            if (k >= 1f) continue
            val x = s * (.73f + .035f * k + .012f * sin(k * 9f))
            val y = s * (.34f - .2f * k)
            val alpha = (255 * min(1f, min(k * 8f, (1f - k) * 2.5f))).roundToInt()
            if (bedtime) {
                text.textSize = s * (.06f + .05f * k)
                text.alpha = alpha
                c.drawText("z", x, y, text)
            } else sparkle(c, x, y, s * (.025f + .02f * k), MOON, alpha)
        }
    }

    private fun sparkle(c: android.graphics.Canvas, x: Float, y: Float, r: Float, color: Int, alpha: Int) {
        path.reset()
        path.moveTo(x, y - r)
        path.quadTo(x, y, x + r, y)
        path.quadTo(x, y, x, y + r)
        path.quadTo(x, y, x - r, y)
        path.quadTo(x, y, x, y - r)
        path.close()
        paint.color = color
        paint.alpha = alpha
        c.drawPath(path, paint)
    }

    /** What is drawn next stands on [floor] and is [stretch] taller, and as much narrower. */
    private fun squash(c: android.graphics.Canvas, stretch: Float, cx: Float, floor: Float) = c.scale(1f / (1f + stretch), 1f + stretch, cx, floor)

    /** Draws [b] standing on [floor], breathing up by [tall]. */
    private fun picture(c: android.graphics.Canvas, b: android.graphics.Bitmap, cx: Float, floor: Float, side: Float, tall: Float) {
        paint.alpha = 255
        c.drawBitmap(b, null, android.graphics.RectF(cx - side / 2f, floor - side * tall, cx + side / 2f, floor), paint)
    }

    /** An open book seen from its cover side, in the system colour. */
    private fun book(c: android.graphics.Canvas, cx: Float, cy: Float, s: Float) {
        val w = s * .15f
        val h = s * .075f
        for (side in intArrayOf(-1, 1)) {
            fun leaf(out: Float, top: Float, bottom: Float, color: Int) {
                path.reset()
                path.moveTo(cx, cy - top + s * .02f)
                path.quadTo(cx + side * out * .5f, cy - top - s * .015f, cx + side * out, cy - top)
                path.lineTo(cx + side * out, cy + bottom)
                path.quadTo(cx + side * out * .5f, cy + bottom - s * .015f, cx, cy + bottom + s * .02f)
                path.close()
                paint.color = color
                c.drawPath(path, paint)
            }
            leaf(w * .94f, h + s * .014f, h, CREAM)
            leaf(w, h, h + s * .006f, if (side < 0) Accent.lit else Accent.base)
        }
        paint.color = Accent.shade
        c.drawRoundRect(cx - s * .007f, cy - h + s * .016f, cx + s * .007f, cy + h + s * .026f, s * .007f, s * .007f, paint)
    }

    private companion object {
        /** Baselines of the two lines, of the screen's height. */
        const val LINE_1 = .755f
        const val LINE_2 = .845f
        const val CREAM = 0xFFFFF6EA.toInt()
        const val NIGHT_LIT = 0xFF2C3470.toInt()
        const val NIGHT = 0xFF12163A.toInt()
        const val BOARD_LIT = 0xFF2B5A4B.toInt()
        const val BOARD = 0xFF163229.toInt()
        const val MOON = 0xFFFFE3A0.toInt()
        val STARS = listOf(.5f to .05f, .87f to .27f, .9f to .42f, .13f to .33f, .24f to .15f, .1f to .52f, .86f to .56f, .67f to .1f)
    }
}
