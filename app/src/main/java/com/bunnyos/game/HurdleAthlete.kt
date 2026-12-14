package com.bunnyos.game

import android.content.res.Resources
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LightingColorFilter
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import androidx.annotation.DrawableRes
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

/** Rows 1–2 are a running step, rows 3–4 are takeoff through landing. */
internal class HurdleAthlete(resources: Resources, @DrawableRes sheet: Int) {
    private val atlas = BitmapFactory.decodeResource(resources, sheet)
    private val cell = atlas.width / 5
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val shadow = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = LightingColorFilter(0, 0xff6e3526.toInt())
    }
    private val source = Rect()
    private val target = RectF()

    fun draw(c: Canvas, x: Float, y: Float, size: Float, stride: Float, jump: Float? = null,
             brake: Float? = null, opacity: Float = 1f) {
        val step = floor(stride * 20f).toInt().mod(20)
        val frame = when {
            brake != null -> 16 + (brake.coerceIn(0f, 1f) * 3).roundToInt()
            jump != null -> 10 + (jump.coerceIn(0f, 1f) * 9).roundToInt()
            else -> step % 10
        }
        val left = frame % 5 * cell
        val top = frame / 5 * cell
        source.set(left, top, left + cell, top + cell)
        val radius = cell * 0.25f * size
        target.set(-radius, -radius - 4f * size, radius, radius - 4f * size)

        val lift = if (jump != null && brake == null) sin(jump * PI.toFloat()) else 0f
        val mirroredStep = jump == null && brake == null && step >= 10
        c.save()
        c.translate(x + size * (5f + 7f * lift), y + size * (3f + 3f * lift))
        c.skew(-0.23f, 0f)
        c.scale(if (mirroredStep) -1f else 1f, 0.81f)
        shadow.alpha = (opacity * (78 - 15 * lift)).roundToInt()
        c.drawBitmap(atlas, source, target, shadow)
        c.restore()

        c.save()
        c.translate(x, y - size * 7f * lift)
        if (mirroredStep) c.scale(-1f, 1f)
        paint.alpha = (opacity * 255).roundToInt()
        c.drawBitmap(atlas, source, target, paint)
        c.restore()
    }
}
