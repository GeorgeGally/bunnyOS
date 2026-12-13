package com.bunnyos.eightball

import android.content.res.AssetManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.CornerPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.graphics.withSave
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Drawn in a 360-unit dial, with the ball and its markings sharing one local origin. */
internal class EightBallScene(assets: AssetManager) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val blackType = Typeface.create("sans-serif-black", Typeface.NORMAL)
    private val titleType = Typeface.Builder(assets, "fonts/Fredoka.ttf").setFontVariationSettings("'wght' 600").build()
    private val labelType = Typeface.create("sans-serif", Typeface.NORMAL)
    private val answerType = Typeface.create("sans-serif-condensed", Typeface.BOLD)
    private val clamp = Shader.TileMode.CLAMP
    private val paper = RadialGradient(100f, 64f, 342f, 0xfffaf5e8.toInt(), 0xffd9cfbb.toInt(), clamp)
    private val resin = RadialGradient(-52f, -65f, 197f,
        intArrayOf(0xff595a5c.toInt(), 0xff35363a.toInt(), 0xff202124.toInt(),
            0xff101114.toInt(), 0xff08090c.toInt(), 0xff262529.toInt()),
        floatArrayOf(0f, .22f, .43f, .67f, .84f, 1f), clamp)
    private val ivory = LinearGradient(-45f, -45f, 42f, 50f,
        0xfffffdf1.toInt(), 0xffe3dcce.toInt(), clamp)
    private val collar = LinearGradient(-45f, -75f, 50f, 76f,
        intArrayOf(0xff111218.toInt(), 0xff050509.toInt(), 0xff57575e.toInt()), null, clamp)
    private val water = RadialGradient(-18f, 26f, 99f,
        intArrayOf(0xff36469d.toInt(), 0xff202963.toInt(), 0xff10122d.toInt(), 0xff080910.toInt()), null, clamp)
    private val die = LinearGradient(-15f, -40f, 24f, 65f,
        0xff666ff0.toInt(), 0xff3848a6.toInt(), clamp)
    private val bunny = RadialGradient(-24f, -40f, 102f,
        intArrayOf(0xffffac70.toInt(), 0xffff682b.toInt(), 0xffd74313.toInt()), null, clamp)
    private val rounded = CornerPathEffect(5f)
    private val triangle = Path().apply {
        moveTo(-64f, -35f)
        lineTo(64f, -35f)
        lineTo(0f, 65f)
        close()
    }
    private val shadow = RadialGradient(0f, 0f, 1f,
        intArrayOf(0x680e0912, 0x260e0912, 0x000e0912), floatArrayOf(0f, .55f, 1f), clamp)
    private val reflection = RadialGradient(0f, 0f, 1f,
        intArrayOf(0x66fff9e9, 0x22fff9e9, 0x00fff9e9), floatArrayOf(0f, .53f, 1f), clamp)

    /** How much larger than its 113-unit drawing the ball is shown; 1.35 nearly fills the dial. */
    private val BALL = 1.35f

    fun draw(canvas: Canvas, width: Float, height: Float, current: String?, next: String?, progress: Float, intro: Float) {
        val scale = min(width, height) / 360f
        canvas.withSave {
            translate(width / 2f, height / 2f)
            scale(scale, scale)
            translate(-180f, -180f)
            drawPaint(fill(shader = paper))

            val lift = if (next == null) 0f else sin(PI.toFloat() * progress)
            if (intro > 0f) {
                val layer = saveLayerAlpha(0f, 0f, 360f, 360f, (255 * intro).toInt())
                opening()
                restoreToCount(layer)
            }
            val layer = saveLayerAlpha(0f, 0f, 360f, 360f, (255 * (1f - intro)).toInt())
            glow(180f + 6f * BALL, 180f + 114f * BALL, 85f * BALL, 12f, shadow)
            withSave {
                translate(180f, 180f - 5f * lift)
                scale(BALL, BALL)
                drawCircle(0f, 0f, 113f, fill(shader = resin))
                withSave {
                    rotate(-37f, -56f, -74f)
                    glow(-56f, -74f, 37f, 10f, reflection)
                }
                if (current == null) {
                    val angle = PI * progress
                    val front = cos(angle).toFloat()
                    // The mark rolls around the sphere and vanishes at the silhouette.
                    withSave {
                        translate(-71f * sin(angle).toFloat() * (if (front >= 0) 1 else -1), 0f)
                        scale(abs(front), 1f)
                        if (front >= 0 || next == null) number() else window(next, 1f, 0f)
                    }
                } else {
                    val visibility = if (next == null) 1f else abs(cos(progress * PI).toFloat())
                    window(if (progress >= .5f && next != null) next else current, visibility, lift)
                }
            }
            restoreToCount(layer)
        }
    }

    private fun Canvas.number() = withSave {
        translate(-8f, -9f)
        rotate(-13f)
        scale(.96f, 1f)
        drawCircle(0f, 0f, 50f, fill(shader = ivory))
        val ink = fill(0xff151619.toInt()).apply { typeface = blackType; textSize = 100f }
        // Centre the ink rather than the font's line box.
        drawText("8", 0f, 36f, ink)
    }

    private fun Canvas.window(answer: String, visibility: Float, lift: Float) {
        drawCircle(0f, 0f, 83f, fill(shader = collar))
        drawCircle(0f, 0f, 78f, fill(shader = water))
        withSave {
            translate(0f, lift * 6f)
            rotate(-13f * lift)
            val depth = .85f + .15f * visibility
            scale(depth, depth)
            val face = fill(shader = die).apply {
                alpha = (255 * visibility).toInt()
                pathEffect = rounded
            }
            drawPath(triangle, face)
            val lines = answer.uppercase(Locale.ROOT).split('\n')
            val lettering = fill(Color.WHITE).apply {
                typeface = answerType
                textSize = 20f
                alpha = (255 * visibility).toInt()
            }
            val widest = lines.maxOf { lettering.measureText(it) }
            if (widest > 89f) lettering.textSize *= 89f / widest
            lines.forEachIndexed { i, line ->
                drawText(line, 0f, if (lines.size == 1) -5f else -14f + 21f * i, lettering)
            }
        }
    }

    private fun Canvas.opening() {
        val title = fill(0xff1e1b19.toInt()).apply {
            typeface = titleType
            textSize = 33f
        }
        drawText("Magic 8-ball", 180f, 64f, title)
        withSave {
            translate(180f, 166f)
            glow(2f, 88f, 56f, 7f, shadow)
            for (side in listOf(-1f, 1f)) {
                withSave {
                    rotate(side * 12f, side * 21f, -32f)
                    drawRoundRect(side * 21f - 12f, -87f, side * 21f + 12f, -25f, 13f, 13f, fill(shader = bunny))
                    drawRoundRect(side * 21f - 5f, -76f, side * 21f + 5f, -39f, 6f, 6f, fill(0xffffd8b6.toInt()))
                }
            }
            drawCircle(0f, -18f, 41f, fill(shader = bunny))
            for (side in listOf(-1f, 1f)) {
                drawRoundRect(side * 15f - 3f, -29f, side * 15f + 3f, -19f, 4f, 4f, fill(0xff342019.toInt()))
                drawCircle(side * 24f, -10f, 6f, fill(0xffffa877.toInt()))
            }
            drawCircle(0f, -9f, 3f, fill(0xff73381f.toInt()))
            val smile = fill(0xff73381f.toInt()).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2f
                strokeCap = Paint.Cap.ROUND
            }
            drawArc(-6f, -7f, 6f, 2f, 12f, 156f, false, smile)
            withSave {
                translate(0f, 37f)
                scale(.44f, .44f)
                drawCircle(0f, 0f, 113f, fill(shader = resin))
                glow(-56f, -74f, 30f, 10f, reflection)
                number()
            }
            for (side in listOf(-1f, 1f)) {
                drawOval(side * 43f - 10f, 29f, side * 43f + 10f, 55f, fill(shader = bunny))
            }
        }
        val instruction = fill(0xff48453f.toInt()).apply {
            typeface = labelType
            textSize = 17f
        }
        drawText("Ask a yes/no question.", 180f, 285f, instruction)
        drawText("Shake or tap for an answer.", 180f, 308f, instruction)
    }

    private fun Canvas.glow(x: Float, y: Float, rx: Float, ry: Float, light: Shader) = withSave {
        translate(x, y)
        scale(rx, ry)
        drawCircle(0f, 0f, 1f, fill(shader = light))
    }

    private fun fill(color: Int = Color.WHITE, shader: Shader? = null): Paint = paint.apply {
        this.shader = shader
        this.color = color
        pathEffect = null
        style = Paint.Style.FILL
    }
}
