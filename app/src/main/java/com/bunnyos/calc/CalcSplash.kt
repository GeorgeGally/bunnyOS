package com.bunnyos.calc

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.bunnyos.alarms.PageSplash
import com.bunnyos.alarms.SPLASH_PACE
import com.bunnyos.alarms.heroTime
import com.bunnyos.friends.Figure
import com.bunnyos.friends.rememberFriendFrames
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

/** The toy calculator of the splash: when its keys pop up and when its face cheers, in seconds. */
internal object CalcHeroBeat {
    const val KEYS = 16
    private const val BEAT = .04f
    /** Its face shuts its eyes in a happy bounce here, well before the splash makes way. */
    const val CHEER = .95f

    /** How far key [i] has popped up at [time]: 0 before its turn, then a little bounce that settles at 1. */
    fun popped(i: Int, time: Float): Float {
        val t = time - .1f - i * BEAT
        return if (t <= 0f) 0f else 1f - exp(-t * 11f) * cos(t * 15f)
    }
}

/**
 * The calculator's splash, on the same plate and for the same time as the alarms': the Friend peeks over a
 * squishy calculator in the system colour whose keys pop up one by one, and its face cheers. A tap hurries it on.
 */
@Composable
internal fun CalcSplash(running: Boolean, onSkip: () -> Unit) {
    PageSplash("Calculator", onSkip) { CalcHero(it, running) }
}

@Composable
private fun CalcHero(modifier: Modifier, running: Boolean) {
    val head = rememberFriendFrames(Figure.HEAD, 256)?.firstOrNull()
    val time by heroTime(running, pace = SPLASH_PACE)
    // the splash plate is the system colour, so the hero wears the Friend's candy to stand out on it
    val accent = com.bunnyos.Ground.candy
    val p = remember(accent) { CalcPalette.of(accent) }
    Canvas(modifier) {
        val s = size.minDimension
        val w = s * .68f
        val h = s * .7f
        val left = (size.width - w) / 2f
        val top = s * .31f
        val since = if (running) time - CalcHeroBeat.CHEER else -1f
        val cheer = if (since in 0f..(.5f)) sin(since / .5f * PI.toFloat()) else 0f
        if (head != null) {
            val side = s * .56f
            rotate(if (running) sin(time * 5f) * 3f else 0f, Offset(size.width / 2f, top)) {
                drawImage(head, dstOffset = IntOffset((size.width / 2f - side / 2f).roundToInt(), (top - side * .64f - cheer * s * .05f).roundToInt()),
                    dstSize = IntSize(side.roundToInt(), side.roundToInt()), filterQuality = FilterQuality.High)
            }
        }
        // the body: a thick soft pillow in the system colour
        drawOval(Color(0x22352A24), Offset(left - s * .02f, top + h - s * .04f), Size(w + s * .04f, s * .1f))
        val round = CornerRadius(s * .16f)
        drawRoundRect(p.bodyDeep, Offset(left, top + s * .03f), Size(w, h), round)
        drawRoundRect(Brush.verticalGradient(listOf(p.bodyLit, p.body), top, top + h), Offset(left, top), Size(w, h), round)
        // its screen and the face on it; the face is happy from the start when nothing moves
        val glass = Size(w * .74f, h * .25f)
        val screen = Offset(left + (w - glass.width) / 2f, top + h * .1f)
        calcScreen(screen, glass, glass.height * .42f, p)
        val happy = cheer > 0f || !running
        calcFace(screen + Offset(glass.width / 2f, glass.height * .55f - cheer * s * .012f), glass.width * 1.75f, p,
            if (happy) Mood.HAPPY else Mood.CALM, glee = if (happy) 1f else 0f)
        // sixteen squishy keys, popping up one after another: numbers in cream, signs in the deeper tone
        val across = w * .205f
        val down = h * .142f
        for (i in 0 until CalcHeroBeat.KEYS) {
            val k = if (running) CalcHeroBeat.popped(i, time) else 1f
            if (k <= 0f) continue
            val at = Offset(size.width / 2f + (i % 4 - 1.5f) * across, top + h * .48f + (i / 4) * down)
            puffyKey(at, across * .41f * k, down * .36f * k, down * .26f * k, deep = i % 4 == 3 || i == 14, p)
        }
    }
}
