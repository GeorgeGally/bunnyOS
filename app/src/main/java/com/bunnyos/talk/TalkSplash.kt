package com.bunnyos.talk

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.bunnyos.alarms.AlarmText
import com.bunnyos.alarms.SPLASH_PACE
import com.bunnyos.alarms.heroTime
import com.bunnyos.friends.Figure
import com.bunnyos.friends.rememberFriendFrames
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

/** The walkie of the splash: when its button goes down and its waves go out, in seconds. */
internal object WalkieHeroBeat {
    const val WAVES = 3
    /** The talk button is pressed from here until [RELEASE]. */
    const val PRESS = .12f
    const val RELEASE = .9f
    private const val BEAT = .16f

    /** How far the talk button is down at [time]: 0 up, 1 fully pressed. */
    fun pressed(time: Float): Float = when {
        time < PRESS || time > RELEASE + .12f -> 0f
        time < PRESS + .08f -> (time - PRESS) / .08f
        time < RELEASE -> 1f
        else -> 1f - (time - RELEASE) / .12f
    }

    /** How far wave [i] has gone out at [time]: 0 before its turn, then a little bounce that settles at 1. */
    fun wave(i: Int, time: Float): Float {
        val t = time - PRESS - .1f - i * BEAT
        return if (t <= 0f) 0f else 1f - exp(-t * 10f) * cos(t * 14f)
    }
}

/**
 * The walkie's splash, laid out like the alarms' and for the same time, on the walkie's own solid system colour: the
 * Friend peeks over a squishy candy walkie-talkie, its talk button goes down and waves go out from the aerial. A tap
 * hurries it on.
 */
@Composable
internal fun TalkSplash(running: Boolean, onSkip: () -> Unit) {
    val skip = Modifier.clickable(remember { MutableInteractionSource() }, null, onClick = onSkip)
    BoxWithConstraints(skip.fillMaxSize().background(talkPlate).semantics { contentDescription = "Walkie Talkie" }, contentAlignment = Alignment.Center) {
        val hero = maxWidth * .42f
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            WalkieHero(Modifier.size(hero), running)
            AlarmText("Walkie Talkie", 21, talkInk)
        }
    }
}

private val grilleCream = Color(0xFFFFF7EE)
private val grilleDot = Color(0xFF4A3038)

@Composable
private fun WalkieHero(modifier: Modifier, running: Boolean) {
    val head = rememberFriendFrames(Figure.HEAD, 256)?.firstOrNull()
    val time by heroTime(running, pace = SPLASH_PACE)
    val base = talkCandy
    val lit = talkCandyLit
    val deep = talkCandyShade
    val waves = talkInk
    Canvas(modifier) {
        val s = size.minDimension
        val w = s * .5f
        val h = s * .66f
        val left = (size.width - w) / 2f
        val top = s * .32f
        // at rest the waves are out and the button is up, so the page reads while it slides in
        val press = if (running) WalkieHeroBeat.pressed(time) else 0f
        // the aerial, behind the Friend, with its ball on top
        val aerialX = left + w * .8f
        val aerialTop = top - s * .25f
        drawLine(deep, Offset(aerialX, top + s * .02f), Offset(aerialX, aerialTop), s * .05f, StrokeCap.Round)
        drawCircle(Brush.radialGradient(listOf(lit, base), Offset(aerialX - s * .012f, aerialTop - s * .014f), s * .05f), s * .045f, Offset(aerialX, aerialTop))
        for (i in 0 until WalkieHeroBeat.WAVES) {
            val k = if (running) WalkieHeroBeat.wave(i, time) else 1f
            if (k <= 0f) continue
            val r = s * (.085f + i * .06f) * k
            drawArc(waves.copy(alpha = k.coerceIn(0f, 1f)), -48f, 96f, false, Offset(aerialX - r, aerialTop - r), Size(r * 2, r * 2),
                style = Stroke(s * .028f, cap = StrokeCap.Round))
        }
        if (head != null) {
            val side = s * .5f
            val hop = press * s * .03f
            rotate(if (running) sin(time * 5f) * 3f else 0f, Offset(size.width / 2f - s * .04f, top)) {
                drawImage(head, dstOffset = IntOffset((size.width / 2f - s * .04f - side / 2f).roundToInt(), (top - side * .64f - hop).roundToInt()),
                    dstSize = IntSize(side.roundToInt(), side.roundToInt()), filterQuality = FilterQuality.High)
            }
        }
        // the body: a tall soft pillow in the system colour
        drawOval(Color(0x22352A24), Offset(left - s * .02f, top + h - s * .04f), Size(w + s * .04f, s * .1f))
        val round = CornerRadius(s * .14f)
        drawRoundRect(deep, Offset(left, top + s * .03f), Size(w, h), round)
        drawRoundRect(Brush.verticalGradient(listOf(lit, base), top, top + h), Offset(left, top), Size(w, h), round)
        drawRoundRect(Brush.linearGradient(listOf(Color.White.copy(alpha = .45f), Color.Transparent), Offset(left, top), Offset(left + w, top + h)),
            Offset(left + s * .006f, top + s * .006f), Size(w - s * .012f, h - s * .012f), round, style = Stroke(s * .01f))
        // the speaker: a sunken cream panel with the grille's dark dots
        val panel = Size(w * .74f, h * .36f)
        val at = Offset(left + (w - panel.width) / 2f, top + h * .1f)
        drawRoundRect(deep.copy(alpha = .5f), at - Offset(0f, s * .008f), panel, CornerRadius(s * .07f))
        drawRoundRect(grilleCream, at, panel, CornerRadius(s * .07f))
        for (row in 0 until 3) for (col in 0 until 4) {
            val x = at.x + panel.width * (.2f + col * .2f)
            val y = at.y + panel.height * (.27f + row * .23f)
            drawCircle(grilleDot.copy(alpha = .85f), s * .016f, Offset(x, y))
        }
        // the round talk button, which sinks into the body while it is held
        val cx = size.width / 2f
        val cy = top + h * .72f
        val r = w * .22f
        drawCircle(deep, r * 1.08f, Offset(cx, cy + s * .016f))
        val down = press * s * .012f
        drawCircle(Brush.verticalGradient(listOf(Color.White, grilleCream), cy - r + down, cy + r + down), r * (1f - press * .06f), Offset(cx, cy + down))
        drawArc(Color.White.copy(alpha = .9f), 200f, 70f, false, Offset(cx - r * .7f, cy - r * .7f + down), Size(r * 1.4f, r * 1.4f),
            style = Stroke(s * .012f, cap = StrokeCap.Round))
    }
}
