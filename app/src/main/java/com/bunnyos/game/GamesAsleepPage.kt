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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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

/** The whole Games section while games are closed: the Friend yawning on the moon at bedtime, or reading at school. A tap goes home. */
@Composable
internal fun GamesAsleepPage(ctx: PageContext, block: GamesBlock) {
    val context = LocalContext.current
    val home by rememberUpdatedState(ctx.goHome)
    val calm = remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    val bedtime = block.why == Asleep.BEDTIME
    val friend = rememberFriendFrames(if (bedtime) Figure.YAWN else Figure.READ, 320)
    val art = remember { AsleepArt(Typeface.Builder(context.assets, "fonts/Fredoka.ttf").setFontVariationSettings("'wght' 600, 'wdth' 100").build()) }
    val lines = block.lines()
    val frame = rememberFrames(ctx.active && !calm) { }
    Canvas(
        Modifier
            .fillMaxSize()
            .semantics {
                contentDescription = "${lines.first} ${lines.second}"
                onClick(label = "Go home") { home(); true }
            }
            .pointerInput(Unit) { detectTapGestures { home() } }
    ) {
        val t = if (calm) 0f else (frame / 1e9 % 3600.0).toFloat()
        drawIntoCanvas { art.draw(it.nativeCanvas, size.minDimension, t, bedtime, friend?.map { f -> f.asAndroidBitmap() }, lines) }
    }
}

private class AsleepArt(type: Typeface) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = type; textAlign = Paint.Align.CENTER; color = CREAM }
    private val path = Path()

    fun draw(c: android.graphics.Canvas, s: Float, t: Float, bedtime: Boolean, friend: List<android.graphics.Bitmap>?, lines: Pair<String, String>) {
        paint.shader = RadialGradient(s * .5f, s * .36f, s * .68f, if (bedtime) NIGHT_LIT else BOARD_LIT, if (bedtime) NIGHT else BOARD, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, s, s, paint)
        paint.shader = null
        if (bedtime) night(c, s, t, friend) else school(c, s, t, friend)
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

    private fun night(c: android.graphics.Canvas, s: Float, t: Float, friend: List<android.graphics.Bitmap>?) {
        for ((i, star) in STARS.withIndex()) {
            paint.color = CREAM
            paint.alpha = (150 + 90 * sin(t * 1.1f + i * 1.9f)).roundToInt()
            c.drawCircle(s * star.first, s * star.second, s * .009f, paint)
        }
        paint.color = MOON
        // a crescent lying back, its lower horn the seat
        path.reset()
        path.addCircle(s * .47f, s * .37f, s * .28f, Path.Direction.CW)
        val bite = Path().apply { addCircle(s * .57f, s * .29f, s * .235f, Path.Direction.CW) }
        path.op(bite, Path.Op.DIFFERENCE)
        c.drawPath(path, paint)
        // rest for a while, then one slow yawn
        val beat = t % 6f
        val open = if (t == 0f || beat < 3.6f) 0f else sin((beat - 3.6f) / 2.4f * PI.toFloat())
        val breath = 1f + .012f * sin(t * 1.6f)
        friend?.let { picture(c, it[(open * YAWN_FRAMES).roundToInt().coerceIn(0, it.lastIndex)], s * .56f, s * .585f, s * .43f, breath) }
    }

    private fun school(c: android.graphics.Canvas, s: Float, t: Float, friend: List<android.graphics.Bitmap>?) {
        val blink = t % 4.2f > 4.05f
        friend?.let { picture(c, it[if (blink) 1 else 0], s * .5f, s * .63f, s * .52f, 1f + .008f * sin(t * 1.6f)) }
        book(c, s * .5f, s * .56f, s)
    }

    /** Draws [b] standing on [floor], stretched up by [tall]. */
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
        val STARS = listOf(.5f to .05f, .8f to .2f, .9f to .42f, .13f to .33f, .24f to .15f, .1f to .52f, .86f to .56f, .67f to .1f)
    }
}
