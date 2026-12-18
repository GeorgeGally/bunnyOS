package com.bunnyos.steps

import android.graphics.Paint
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import android.view.HapticFeedbackConstants
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/** Where the seven prize slots sit: on an arc that follows the round dial's lower edge. All in dial widths. */
internal object PrizeArc {
    const val RADIUS = .385f
    const val STEP_DEG = 17.5f
    const val MEDAL = .047f
    const val RING = MEDAL * 1.25f
    /** How far above its slot's centre a day letter's baseline sits. */
    const val LETTER_RISE = .068f

    /** Slot [i] of seven, oldest on the left, at [radius] from the dial's centre. */
    fun at(i: Int, d: Float, radius: Float = RADIUS): Offset {
        val a = (i - 3) * STEP_DEG * PI.toFloat() / 180f
        return Offset(d * (.5f + radius * sin(a)), d * (.5f + radius * cos(a)))
    }
}

/**
 * The last seven days under the counter: a day letter and a prize slot each. A day that met a goal
 * holds its medal; one that did not is simply empty. Today's slot wears a ring that fills towards
 * the next badge, and the medal pops with a few sparks the moment a new one is earned.
 */
@Composable
internal fun PrizeRow(days: List<PrizeDay>, active: Boolean, modifier: Modifier = Modifier) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val view = LocalView.current
    val store = remember { StepHistoryStore.get(context) }
    val paint = rememberCountPaint()
    val locale = Locale.getDefault()
    val ink = Color(com.bunnyos.face.ClockPalette.INK)
    val accent = Color(com.bunnyos.face.ClockPalette.ORANGE)
    val today = days.last()
    val pop = remember { Animatable(0f) }
    LaunchedEffect(today.badge, today.date, active) {
        if (!active || today.badge <= store.popped(today.date)) return@LaunchedEffect
        store.setPopped(today.date, today.badge)
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        pop.snapTo(0f)
        pop.animateTo(1f, tween(1400, easing = LinearEasing))
        pop.snapTo(0f)
    }
    val label = days.joinToString(". ") { day ->
        val name = if (day.today) "Today" else day.date.dayOfWeek.getDisplayName(TextStyle.FULL, locale)
        if (day.badge == Badge.NONE) name else "$name, ${day.badge.label} badge"
    }
    Canvas(modifier.semantics { contentDescription = label }) {
        val d = size.minDimension
        val r = d * PrizeArc.MEDAL
        days.forEachIndexed { i, day ->
            val at = PrizeArc.at(i, d)
            val letter = day.date.dayOfWeek.getDisplayName(TextStyle.NARROW_STANDALONE, locale)
            // straight above its own slot, so each letter clearly belongs to one prize
            val rise = d * (PrizeArc.LETTER_RISE + if (day.today) PrizeArc.RING - PrizeArc.MEDAL else 0f)
            paint.textAlign = Paint.Align.CENTER
            paint.textSize = d * .05f
            paint.color = (if (day.today) ink else ink.copy(alpha = .5f)).toArgb()
            drawIntoCanvas { it.nativeCanvas.drawText(letter, at.x, at.y - rise, paint) }
            if (!day.today) {
                if (day.badge == Badge.NONE) drawEmptySlot(at, r, ink) else drawMedal(day.badge, at, r)
                return@forEachIndexed
            }
            // today: the ring first, then whatever has been earned so far
            val ring = d * PrizeArc.RING
            val stroke = Stroke(d * .013f, cap = StrokeCap.Round)
            drawCircle(ink.copy(alpha = .12f), ring, at, style = stroke)
            val progress = day.progress ?: 0f
            if (progress > 0f) drawArc(accent, -90f, 360f * progress, false, at - Offset(ring, ring), Size(ring * 2f, ring * 2f), style = stroke)
            val t = pop.value
            if (day.badge == Badge.NONE) drawEmptySlot(at, r * .84f, ink)
            else {
                // up fast, then settling with a little wobble
                val bump = if (t == 0f) 0f else if (t < .12f) t / .12f else exp(-(t - .12f) * 6f) * cos((t - .12f) * 19f)
                drawMedal(day.badge, at, r * .84f * (1f + .7f * bump))
            }
            if (t > 0f && day.badge != Badge.NONE) {
                val metal = day.badge.metal
                val out = 1f - (1f - t) * (1f - t)
                for (k in 0 until 8) {
                    val a = k * PI.toFloat() / 4f + .4f
                    val from = ring * (1.15f + 1.1f * out)
                    val len = ring * .5f * (1f - t)
                    drawLine((if (k % 2 == 0) metal.base else accent).copy(alpha = (1f - t).coerceIn(0f, 1f)),
                        at + Offset(cos(a) * from, sin(a) * from), at + Offset(cos(a) * (from + len), sin(a) * (from + len)),
                        d * .012f, StrokeCap.Round)
                }
                drawCircle(metal.base.copy(alpha = .5f * (1f - t)), ring * (1f + 1.6f * out), at, style = Stroke(d * .008f))
            }
        }
    }
}

