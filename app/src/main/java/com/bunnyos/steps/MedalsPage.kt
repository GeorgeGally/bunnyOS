package com.bunnyos.steps

import android.graphics.Paint
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import com.bunnyos.face.ClockDial
import com.bunnyos.face.ClockPalette
import java.text.NumberFormat
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Where the seven medals sit: round the dial, today at the top and the days before it running back anticlockwise. In dial widths. */
internal object MedalRing {
    const val RADIUS = .345f
    const val MEDAL = .108f
    const val TODAY_RING = .126f
    /** The day letters sit on a small disc over the inner edge of their own medal. */
    const val LETTER_RADIUS = .232f
    const val LETTER_DISC = .04f
    /** The widest the count in the middle may be. */
    const val COUNT_WIDTH = .34f

    /** Slot [i] of seven, oldest first, at [radius] from the dial's centre. */
    fun at(i: Int, d: Float, radius: Float = RADIUS): Offset {
        val a = (i - 6) * 2f * PI.toFloat() / 7f
        return Offset(d * (.5f + radius * sin(a)), d * (.5f - radius * cos(a)))
    }
}

/** What a screen reader says for one day. */
internal fun PrizeDay.spoken(locale: Locale): String {
    val name = if (today) "Today" else date.dayOfWeek.getDisplayName(TextStyle.FULL, locale)
    val count = steps?.let { "${NumberFormat.getIntegerInstance(locale).format(it)} steps" } ?: "no steps recorded"
    return "$name, ${badge.label.lowercase()}${if (badge == Badge.NONE) "" else " badge"}, $count"
}

/**
 * The last seven days as big medals round the dial, each with its day letter. The middle shows the steps of
 * the day whose letter is filled in: today, until another medal is tapped. Today's slot wears a ring that
 * fills towards the next badge.
 */
@Composable
internal fun MedalsPage(days: List<PrizeDay>, active: Boolean) {
    val locale = Locale.getDefault()
    // the system colour is the page, solid; marks in whichever ink reads on it, today's ring in the Friend's candy
    val ground = Color(com.bunnyos.Accent.base)
    val ink = Color(com.bunnyos.Ground.ink)
    val accent = Color(com.bunnyos.Candy.behind(com.bunnyos.Accent.base))
    val paint = rememberCountPaint()
    val clock = remember { ClockDial() }
    val todayDate = days.last().date
    var chosen by remember(todayDate) { mutableIntStateOf(days.lastIndex) }
    LaunchedEffect(active) { if (!active) chosen = days.lastIndex }
    val grow = days.indices.map { i ->
        animateFloatAsState(if (i == chosen) 1f else 0f, spring(dampingRatio = .45f, stiffness = 420f), label = "medal")
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(ground), contentAlignment = Alignment.TopCenter) {
        val dial = minOf(maxWidth, maxHeight)
        Box(Modifier.size(dial)) {
            Canvas(Modifier.fillMaxSize()) {
                val d = size.minDimension
                days.forEachIndexed { i, day ->
                    val at = MedalRing.at(i, d)
                    val r = d * MedalRing.MEDAL * (.94f + .06f * grow[i].value)
                    if (day.today) {
                        val ring = d * MedalRing.TODAY_RING
                        val stroke = Stroke(d * .016f, cap = StrokeCap.Round)
                        drawCircle(ink.copy(alpha = .12f), ring, at, style = stroke)
                        val progress = day.progress ?: 0f
                        if (progress > 0f) drawArc(accent, -90f, 360f * progress, false, at - Offset(ring, ring), Size(ring * 2f, ring * 2f), style = stroke)
                    }
                    if (day.badge == Badge.NONE) drawEmptySlot(at, r, ink) else drawMedal(day.badge, at, r)

                    val mark = MedalRing.at(i, d, MedalRing.LETTER_RADIUS)
                    drawCircle(if (i == chosen) ink else ink.copy(alpha = .16f), d * MedalRing.LETTER_DISC, mark)
                    paint.textAlign = Paint.Align.CENTER
                    paint.textSize = d * .06f
                    paint.color = (if (i == chosen) ground else ink).toArgb()
                    val letter = day.date.dayOfWeek.getDisplayName(TextStyle.NARROW_STANDALONE, locale)
                    drawIntoCanvas { it.nativeCanvas.drawText(letter, mark.x, mark.y + d * .0215f, paint) }
                }
                drawStepNumber(clock, d, days[chosen].steps?.toString() ?: "-", .62f, d * MedalRing.COUNT_WIDTH)
            }
            val touch = dial * (MedalRing.TODAY_RING * 2f)
            days.forEachIndexed { i, day ->
                val at = MedalRing.at(i, 1f)
                Box(Modifier.offset(dial * at.x - touch / 2, dial * at.y - touch / 2).size(touch)
                    .clickable(remember { MutableInteractionSource() }, null, role = Role.Button) { chosen = i }
                    .semantics { contentDescription = day.spoken(locale); selected = i == chosen })
            }
        }
    }
}
