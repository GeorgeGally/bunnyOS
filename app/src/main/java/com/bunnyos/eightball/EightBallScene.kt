package com.bunnyos.eightball

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.RectF
import com.bunnyos.R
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
internal class EightBallScene(resources: Resources) {
    private val roundedType = Typeface.Builder(resources.assets, "fonts/Fredoka.ttf")
        .setFontVariationSettings("'wght' 600").build()
    private val blush = RadialGradient(135f, 100f, 277f,
        0xfffff2df.toInt(), 0xffffbdba.toInt(), Shader.TileMode.CLAMP)
    private val smile = BitmapFactory.decodeResource(resources, R.drawable.peek_cloud_smile)
    private val surprise = BitmapFactory.decodeResource(resources, R.drawable.peek_cloud_oh)
    private val joy = BitmapFactory.decodeResource(resources, R.drawable.peek_cloud_joy)
    private val paw = BitmapFactory.decodeResource(resources, R.drawable.peek_paw)
    private val spark = BitmapFactory.decodeResource(resources, R.drawable.peek_spark)
    private val heart = BitmapFactory.decodeResource(resources, R.drawable.peek_heart)
    private val bounds = RectF()
    private val sprite = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val blackType = Typeface.create("sans-serif-black", Typeface.NORMAL)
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

    fun draw(canvas: Canvas, width: Float, height: Float, current: String?, next: String?, progress: Float, intro: Float, greeting: Float) {
        val scale = min(width, height) / 360f
        canvas.withSave {
            translate(width / 2f, height / 2f)
            scale(scale, scale)
            translate(-180f, -180f)
            drawPaint(fill(shader = paper))

            val fade = ((intro - .65f) / .35f).coerceIn(0f, 1f)
            val shake = ((greeting - .27f) / .36f).coerceIn(0f, 1f)
            val wobble = sin(4 * PI * shake).toFloat() * sin(PI * shake).toFloat() * fade
            if (intro > 0f) opening(intro, fade, greeting)
            val ballScale = BALL - .95f * intro
            val ballY = 180f - 10f * intro
            val lift = if (next == null) 0f else sin(PI.toFloat() * progress)
            glow(180f + 6f * ballScale, ballY + 114f * ballScale, 85f * ballScale, 10f * ballScale, shadow)
            withSave {
                translate(180f + wobble * 9f, ballY - 5f * lift)
                rotate(22f * wobble)
                scale(ballScale, ballScale)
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
            if (fade > 0f) {
                stamp(paw, 138f + wobble * 9f, 168f, 34f, fade)
                stamp(paw, 222f + wobble * 9f, 168f, 34f, fade)
            }
        }
    }

    private fun Canvas.opening(intro: Float, fade: Float, greeting: Float) {
        drawPaint(fill(shader = blush).apply { alpha = (255 * intro).toInt() })
        if (fade == 0f) return
        val cloud = when {
            greeting < .27f -> smile
            greeting < .63f -> surprise
            else -> joy
        }
        val bob = 4f * sin(PI * 4 * greeting).toFloat()
        stamp(cloud, 180f, 91f + bob, 212f, fade)
        stamp(spark, 73f, 73f, 36f, fade)
        stamp(heart, 282f, 73f - bob, 34f, fade)
        val ink = fill(0xff55343e.toInt()).apply {
            typeface = roundedType
            textSize = 41f
            alpha = (255 * fade).toInt()
        }
        drawText("Magic 8-Ball", 180f, 262f, ink)
        ink.textSize = 28f
        drawText("Shake or tap", 180f, 301f, ink)
    }

    private fun Canvas.stamp(image: Bitmap, x: Float, y: Float, width: Float, fade: Float) {
        val height = width * image.height / image.width
        bounds.set(x - width / 2, y - height / 2, x + width / 2, y + height / 2)
        sprite.alpha = (255 * fade).toInt()
        drawBitmap(image, null, bounds, sprite)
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
