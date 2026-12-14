package com.bunnyos.game

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Pink clay race set. The dial and little sculptures are baked once for each page instance. */
internal class MoonshotScene(assets: AssetManager) {
    var pressed: Int? by mutableStateOf(null)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        typeface = Typeface.Builder(assets, "fonts/Fredoka.ttf").setFontVariationSettings("'wght' 600").build()
        textAlign = Paint.Align.CENTER
    }
    private val playerLane = 0.427f
    private val computerLane = 0.341f
    private val finishTurn = -0.087f
    private val rect = RectF()
    private val path = Path()
    private val ink = 0xFF563B35.toInt()
    private val softInk = 0xFF82524F.toInt()
    private val confettiColors = intArrayOf(0xFFE476A1.toInt(), 0xFFB45AA3.toInt(), 0xFFF2B65E.toInt(), 0xFFF8A9A2.toInt(), 0xFFAA5B83.toInt())
    private val back = 0xFFFFEBEF.toInt()
    private val lip = Clay(0xFFFFFCF8.toInt(), 0xFFFFE8E5.toInt(), 0xFFF2BFBA.toInt())
    private val cap = Clay(0xFFFFFCF9.toInt(), 0xFFFFE9E4.toInt(), 0xFFE8B5A6.toInt())
    private val pink = Clay(0xFFFFC2D4.toInt(), 0xFFF497B5.toInt(), 0xFFD65F81.toInt())
    private val bunny = Clay(0xFFFFFFF8.toInt(), 0xFFFFE8E2.toInt(), 0xFFE9AFA1.toInt())
    private val rival = Clay(0xFFFFECFC.toInt(), 0xFFF0B5E5.toInt(), 0xFFD483BA.toInt())
    private val dial by lazy { bitmap(512) { drawDial(it) } }
    private val racerShadow by lazy { bitmap(96) { shadow(it, 0.5f, 0.5f, 0.5f, 0x69A54557) } }
    private val button by lazy { bitmap(160) { drawButtonCap(it) } }
    private val playerBunny by lazy { bitmap(144) { drawBunny(it) } }
    private val rivalBunny by lazy { bitmap(144) { drawRival(it) } }

    fun draw(c: Canvas, s: Float, controls: List<MoonshotControl>) {
        val w = MoonshotWorld
        c.save()
        c.scale(s, s)
        solid(back)
        c.drawRect(0f, 0f, 1f, 1f, paint)
        stamp(c, dial, 0.5f, 0.5f, 1f)
        if (w.run.phase == RacePhase.WON) confetti(c, w.celebrationTime)
        drawRacers(c, w)
        when {
            w.run.phase == RacePhase.READY -> intro(c, w)
            w.paused -> title(c, "Paused", w.run.level.title)
            w.run.phase == RacePhase.WON -> title(c, if (w.run.finalLevel) "Race champion!" else "You win!", "Round ${w.run.levelIndex + 1} of ${MoonshotLevel.entries.size}")
            w.run.phase == RacePhase.LOST -> title(c, "Computer wins", "${w.run.questionIndex} correct")
            else -> {
                w.question()?.let { question(c, it.prompt) }
                text(c, "Lap ${w.currentLap}/${w.run.level.lapCount}", 0.5f, 0.667f, 0.041f, 0.22f, softInk)
            }
        }
        controls.forEach { toyControl(c, it, w.wrongReactionFor(it.id - MoonshotControl.ANSWER)) }
        c.restore()
    }

    private fun confetti(c: Canvas, elapsed: Float) {
        val t = elapsed / MoonshotWorld.CELEBRATION_SECONDS
        if (t >= 1f) return
        val launchAngle = finishTurn * (2.0 * PI)
        val startX = 0.5f + sin(launchAngle).toFloat() * playerLane
        val startY = 0.5f - cos(launchAngle).toFloat() * playerLane
        val spread = 1f - (1f - t) * (1f - t)
        val opacity = minOf(t * 16f, (1f - t) * 3f, 1f)
        repeat(24) { i ->
            val angle = i * 2.399963
            val distance = 0.16f + (i % 7) * 0.035f
            val x = startX + (0.18f + cos(angle).toFloat() * distance) * spread
            val y = startY + sin(angle).toFloat() * distance * spread + 0.38f * t * t
            val size = if (i % 6 == 0) 0.017f else 0.010f
            solid(confettiColors[i % confettiColors.size])
            paint.alpha = (opacity * 255f).toInt()
            c.save()
            c.rotate(i * 29f + t * (110f + i * 7f), x, y)
            if (i % 6 == 0) {
                path.reset()
                for (point in 0 until 8) {
                    val ray = point * PI / 4.0
                    val radius = if (point % 2 == 0) size else size * 0.36f
                    val px = x + cos(ray).toFloat() * radius
                    val py = y + sin(ray).toFloat() * radius
                    if (point == 0) path.moveTo(px, py) else path.lineTo(px, py)
                }
                path.close()
                c.drawPath(path, paint)
            } else {
                c.drawRoundRect(x - size * 0.7f, y - size, x + size * 0.7f, y + size,
                    size * 0.34f, size * 0.34f, paint)
            }
            c.restore()
        }
    }

    private fun drawDial(c: Canvas) {
        shadow(c, 0.5f, 0.516f, 0.501f, 0x62AA5B68)
        raisedDisc(c, 0.489f, lip)
        groove(c, 0.453f, pink)
        shadow(c, 0.5f, 0.519f, 0.421f, 0x94B14162.toInt())
        raisedDisc(c, 0.401f, lip)
        groove(c, 0.368f, Clay(0xFFFFD2E1.toInt(), 0xFFF8ACCA.toInt(), 0xFFD87EA3.toInt()))
        shadow(c, 0.5f, 0.515f, 0.329f, 0x8AAF4E76.toInt())
        raisedDisc(c, 0.314f, lip)
        finishLine(c)
    }

    private fun finishLine(c: Canvas) {
        val innerEdge = 0.314f
        val outerEdge = 0.453f
        val columns = 10
        val cell = (outerEdge - innerEdge) / columns
        c.save()
        c.translate(0.5f, 0.5f)
        c.rotate(finishTurn * 360f - 90f)
        rounded(c, innerEdge, -1.15f * cell, outerEdge, 1.15f * cell, cell * 0.45f, 0xFFFFE9E7.toInt())
        repeat(columns) { column ->
            val left = innerEdge + column * cell
            val top = if (column % 2 == 0) -cell else 0f
            val inset = cell * 0.08f
            rounded(c, left + inset, top + inset, left + cell - inset, top + cell - inset, cell * 0.13f, 0xFFA8506A.toInt())
        }
        c.restore()
    }

    private fun raisedDisc(c: Canvas, radius: Float, tint: Clay) {
        gradient(LinearGradient(0f, 0.5f - radius, radius * 0.7f, 0.5f + radius,
            intArrayOf(tint.light, tint.base, tint.shade), floatArrayOf(0.07f, 0.55f, 1f), Shader.TileMode.CLAMP))
        c.drawCircle(0.5f, 0.5f, radius, paint)
        val surface = radius * 0.982f
        gradient(RadialGradient(0.36f, 0.24f, radius * 2f,
            intArrayOf(0xFFFFF7F3.toInt(), tint.base, 0xFFF9D5D0.toInt()),
            floatArrayOf(0.02f, 0.69f, 1f), Shader.TileMode.CLAMP))
        c.drawCircle(0.5f, 0.5f - radius * 0.004f, surface, paint)
    }

    private fun groove(c: Canvas, radius: Float, tint: Clay) {
        gradient(LinearGradient(0f, 0.5f - radius, 0f, 0.5f + radius,
            intArrayOf(tint.shade, tint.base, tint.light), floatArrayOf(0f, 0.25f, 1f), Shader.TileMode.CLAMP))
        c.drawCircle(0.5f, 0.5f, radius, paint)
        gradient(RadialGradient(0.5f, 0.507f, radius * 1.025f,
            intArrayOf(0x00A53655, 0x00A53655, 0x42A53655), floatArrayOf(0f, 0.935f, 1f), Shader.TileMode.CLAMP))
        c.drawCircle(0.5f, 0.5f, radius, paint)
    }

    private fun drawRacers(c: Canvas, w: MoonshotWorld) {
        val cpu = w.run.computerLaps
        val player = w.playerPosition
        val inIntro = w.run.phase == RacePhase.READY
        val settle = if (inIntro) (w.introTime / 0.65f).coerceIn(0f, 1f) else 1f
        racer(c, rivalBunny, computerLane, cpu + finishTurn, 0.158f, 14f + sin(cpu * 25f) * 6f, settle)
        racer(c, playerBunny, playerLane, player + finishTurn, 0.138f, -14f + w.playerLean, settle, w.playerHop, bodyOffset = 0.09f)
    }

    private fun racer(
        c: Canvas, sprite: Bitmap, lane: Float, turns: Float, width: Float, lean: Float, progress: Float,
        hop: Float = 0f, bodyOffset: Float = 0f
    ) {
        val angle = turns * (2.0 * PI)
        val x = 0.5f + sin(angle).toFloat() * lane
        val y = 0.5f - cos(angle).toFloat() * lane
        val rise = (1f - progress) * 0.022f
        stamp(c, racerShadow, x, y, width * 0.91f)
        // Moving inward leaves room for the hop at every point on the round display.
        val lift = hop * 0.019f
        val bodyX = x - sin(angle).toFloat() * lift
        val bodyY = y + cos(angle).toFloat() * lift - rise
        c.save()
        c.rotate(lean, bodyX, bodyY)
        val bodyWidth = width * (1f + 0.07f * hop)
        stamp(c, sprite, bodyX, bodyY - bodyOffset * bodyWidth, bodyWidth)
        c.restore()
    }

    private fun intro(c: Canvas, w: MoonshotWorld) {
        val first = w.run.levelIndex == 0
        title(c, if (first) MATH_RACE_TITLE else "Round ${w.run.levelIndex + 1}",
            if (first) "Solve to race" else "${w.run.level.title} · ${w.run.level.lapCount} laps")
        text(c, w.countdownNumber.toString(), 0.5f, 0.62f, 0.155f, 0.24f, softInk)
    }

    private fun title(c: Canvas, title: String, subtitle: String) {
        text(c, title, 0.5f, 0.420f, 0.116f, 0.48f, ink)
        text(c, subtitle, 0.5f, 0.503f, 0.050f, 0.42f, softInk)
    }

    private fun question(c: Canvas, prompt: MoonshotPrompt) {
        if (prompt !is MoonshotPrompt.Shaded) {
            text(c, prompt.equation(), 0.5f, 0.411f, 0.106f, 0.48f, ink)
            return
        }
        text(c, prompt.equation(), 0.5f, 0.372f, 0.051f, 0.47f, ink)
        val spacing = 0.050f
        val left = 0.5f - (prompt.total - 1) * spacing / 2f
        repeat(prompt.total) { i ->
            val x = left + i * spacing
            val color = if (i < prompt.shaded) 0xFFE487A6.toInt() else 0xFFF3CDCB.toInt()
            rounded(c, x - 0.02f, 0.422f, x + 0.02f, 0.466f, 0.012f, color)
        }
    }

    private fun toyControl(c: Canvas, control: MoonshotControl, reaction: Float) {
        if (control.id == MoonshotControl.PAUSE) {
            solid(0xFF986864.toInt())
            paint.strokeWidth = 0.008f
            paint.strokeCap = Paint.Cap.ROUND
            for (dx in listOf(-0.009f, 0.009f)) {
                c.drawLine(control.x + dx, control.y - 0.011f, control.x + dx, control.y + 0.011f, paint)
            }
            return
        }
        val down = pressed == control.id
        val wobble = sin((1f - reaction) * 6f * PI).toFloat() * reaction
        val x = control.x + wobble * 0.023f
        val y = control.y + if (down) 0.012f else 0f
        val size = control.radius * 2f
        val width = size * 1.24f
        val height = if (control.question == null) width * 0.68f else width
        c.save()
        c.rotate(wobble * 10f, x, y)
        stamp(c, button, x, y, width, height)
        val numberSize = if ('/' in control.label) 0.060f else 0.090f
        val fontSize = if (control.question == null) 0.046f else numberSize
        text(c, control.label, x, y, fontSize, size * 0.91f, if (control.missed) 0xFF963B59.toInt() else ink)
        c.restore()
    }

    private fun drawButtonCap(c: Canvas) {
        shadow(c, 0.50f, 0.555f, 0.485f, 0x78A7574C)
        gradient(LinearGradient(0.3f, 0.095f, 0.44f, 0.925f,
            intArrayOf(cap.light, cap.base, cap.shade), floatArrayOf(0f, 0.70f, 1f), Shader.TileMode.CLAMP))
        c.drawCircle(0.5f, 0.51f, 0.404f, paint)
        gradient(RadialGradient(0.37f, 0.26f, 0.75f,
            intArrayOf(cap.light, cap.base, 0xFFF1C9BD.toInt()), floatArrayOf(0f, 0.71f, 1f), Shader.TileMode.CLAMP))
        c.drawCircle(0.5f, 0.489f, 0.398f, paint)
    }

    private fun drawBunny(c: Canvas) {
        c.save()
        c.rotate(-18f, 0.33f, 0.42f)
        glazedOval(c, 0.24f, 0.065f, 0.44f, 0.53f, bunny)
        c.restore()
        c.save()
        c.rotate(3f, 0.61f, 0.39f)
        glazedOval(c, 0.51f, 0.018f, 0.71f, 0.49f, bunny)
        c.restore()
        glazedOval(c, 0.205f, 0.68f, 0.414f, 0.925f, bunny)
        glazedOval(c, 0.568f, 0.69f, 0.774f, 0.902f, bunny)
        glazedOval(c, 0.09f, 0.305f, 0.915f, 0.9f, bunny)
        eyes(c, 0.50f, 0.603f, 0.206f)
    }

    private fun drawRival(c: Canvas) {
        path.reset()
        path.moveTo(0.18f, 0.37f)
        path.cubicTo(0.20f, 0.24f, 0.33f, 0.18f, 0.42f, 0.215f)
        path.cubicTo(0.48f, 0.05f, 0.68f, 0.075f, 0.73f, 0.25f)
        path.cubicTo(0.89f, 0.20f, 0.96f, 0.38f, 0.885f, 0.50f)
        path.cubicTo(0.99f, 0.58f, 0.915f, 0.75f, 0.81f, 0.76f)
        path.cubicTo(0.79f, 0.94f, 0.59f, 0.965f, 0.51f, 0.865f)
        path.cubicTo(0.37f, 0.955f, 0.215f, 0.86f, 0.22f, 0.759f)
        path.cubicTo(0.05f, 0.735f, 0.055f, 0.52f, 0.18f, 0.37f)
        path.close()
        glaze(0.32f, 0.26f, 0.77f, rival)
        c.drawPath(path, paint)
        glazedOval(c, 0.69f, 0.238f, 0.895f, 0.45f, rival)
        eyes(c, 0.488f, 0.552f, 0.203f)
    }

    private fun eyes(c: Canvas, x: Float, y: Float, gap: Float) {
        val dark = Clay(0xFF75534C.toInt(), 0xFF4C342E.toInt(), 0xFF362522.toInt())
        for (eye in listOf(x - gap / 2f, x + gap / 2f)) {
            glazedOval(c, eye - 0.046f, y - 0.068f, eye + 0.046f, y + 0.068f, dark)
        }
    }

    private fun glazedOval(c: Canvas, left: Float, top: Float, right: Float, bottom: Float, tint: Clay) {
        val width = right - left
        val height = bottom - top
        glaze(left + width * 0.34f, top + height * 0.21f, maxOf(width, height) * 0.89f, tint)
        c.drawOval(left, top, right, bottom, paint)
    }

    private fun glaze(x: Float, y: Float, radius: Float, tint: Clay) {
        gradient(RadialGradient(x, y, radius, intArrayOf(tint.light, tint.base, tint.shade),
            floatArrayOf(0f, 0.59f, 1f), Shader.TileMode.CLAMP))
    }

    private fun shadow(c: Canvas, x: Float, y: Float, radius: Float, color: Int) {
        gradient(RadialGradient(x, y, radius, intArrayOf(color, color, color and 0xFFFFFF),
            floatArrayOf(0f, 0.66f, 1f), Shader.TileMode.CLAMP))
        c.drawCircle(x, y, radius, paint)
    }

    private fun rounded(c: Canvas, left: Float, top: Float, right: Float, bottom: Float, r: Float, color: Int) {
        solid(color)
        c.drawRoundRect(left, top, right, bottom, r, r, paint)
    }

    private fun text(c: Canvas, label: String, x: Float, y: Float, fontSize: Float, maxWidth: Float, color: Int) {
        solid(color)
        // Measure in whole pixels so font hinting doesn't distort the normalized canvas coordinates.
        paint.textSize = fontSize * 512f
        val measured = paint.measureText(label)
        if (measured > maxWidth * 512f) paint.textSize *= maxWidth * 512f / measured
        val baseline = -(paint.ascent() + paint.descent()) / 2f
        c.save()
        c.translate(x, y)
        c.scale(1f / 512f, 1f / 512f)
        c.drawText(label, 0f, baseline, paint)
        c.restore()
    }

    private fun bitmap(size: Int, draw: (Canvas) -> Unit): Bitmap =
        Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also {
            val c = Canvas(it)
            c.scale(size.toFloat(), size.toFloat())
            draw(c)
        }

    private fun stamp(c: Canvas, bitmap: Bitmap, x: Float, y: Float, width: Float, height: Float = width) {
        solid(-1)
        rect.set(x - width / 2f, y - height / 2f, x + width / 2f, y + height / 2f)
        c.drawBitmap(bitmap, null, rect, paint)
    }

    private fun solid(color: Int) {
        paint.shader = null
        paint.color = color
    }

    private fun gradient(shader: Shader) {
        paint.alpha = 255
        paint.shader = shader
    }

    private data class Clay(val light: Int, val base: Int, val shade: Int)
}
