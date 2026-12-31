package com.bunnyos.music

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.bunnyos.Accent
import com.bunnyos.Candy
import com.bunnyos.alarms.AlarmText
import com.bunnyos.alarms.SPLASH_PACE
import com.bunnyos.alarms.heroTime
import com.bunnyos.friends.rememberLoudFriend
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

/** The music splash: when its notes pop out, in seconds. */
internal object MusicHeroBeat {
    const val NOTES = 3
    private const val BEAT = .18f

    /** How far note [i] has popped out at [time]: 0 before its turn, then a little bounce that settles at 1. */
    fun popped(i: Int, time: Float): Float {
        val t = time - .15f - i * BEAT
        return if (t <= 0f) 0f else 1f - exp(-t * 10f) * cos(t * 14f)
    }
}

/**
 * The music splash, filling the dial like the other sections' splashes and for the same time, on the system colour: the
 * Friend in its headphones nods to the beat, big, while candy notes pop out round it, over the word Music. A tap hurries it on.
 */
@Composable
internal fun MusicSplash(running: Boolean, onSkip: () -> Unit) {
    val skip = Modifier.clickable(remember { MutableInteractionSource() }, null, onClick = onSkip)
    val plate = Color(Accent.base)
    val ink = if (com.bunnyos.faces.FaceContrast.contrast(0xFFFFFFFF.toInt(), Accent.base) >= 2.5) Color.White else Color(0xFF1E1B19)
    BoxWithConstraints(skip.fillMaxSize().background(plate).semantics { contentDescription = "Music" }) {
        val side = minOf(maxWidth, maxHeight)
        MusicHero(Modifier.fillMaxSize(), running)
        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().padding(bottom = side * .1f), contentAlignment = Alignment.BottomCenter) {
            AlarmText("Music", 24, ink)
        }
    }
}

@Composable
private fun MusicHero(modifier: Modifier, running: Boolean) {
    val friend = rememberLoudFriend(4)
    val time by heroTime(running, pace = SPLASH_PACE)
    val candy = Color(Candy.behind(Accent.base))
    Canvas(modifier) {
        val s = size.minDimension
        val cx = size.width / 2f
        val nod = if (running) sin(time * 7f) * 4f else 0f
        if (friend != null) {
            val side = s * .66f
            val feet = s * .74f
            rotate(nod, Offset(cx, feet)) {
                drawImage(friend, dstOffset = IntOffset((cx - side / 2f).roundToInt(), (feet - side).roundToInt()),
                    dstSize = IntSize(side.roundToInt(), side.roundToInt()), filterQuality = FilterQuality.High)
            }
        }
        // at rest the notes are out, so the page reads while it slides in
        val spots = listOf(Offset(.2f, .3f), Offset(.78f, .2f), Offset(.84f, .5f))
        for (i in 0 until MusicHeroBeat.NOTES) {
            val k = if (running) MusicHeroBeat.popped(i, time) else 1f
            if (k <= 0f) continue
            val at = Offset(spots[i].x * s, spots[i].y * s - (if (running) sin(time * 4f + i) * s * .012f else 0f))
            note(at, s * .095f * k, candy, if (i == 1) -12f else 10f)
        }
    }
}

/** A fat quaver: a round head, a stem and a flag, in the candy colour with a soft white shine. */
private fun DrawScope.note(at: Offset, h: Float, body: Color, tilt: Float) {
    if (h <= 0f) return
    withTransform({ translate(at.x, at.y); rotate(tilt, Offset.Zero) }) {
        drawOval(body, Offset(-h * .42f, h * .38f), Size(h * .62f, h * .46f))
        drawRoundRect(body, Offset(h * .06f, -h * .62f), Size(h * .16f, h * 1.24f), CornerRadius(h * .08f))
        drawRoundRect(body, Offset(h * .06f, -h * .62f), Size(h * .5f, h * .26f), CornerRadius(h * .13f))
        drawOval(Color.White.copy(alpha = .5f), Offset(-h * .3f, h * .44f), Size(h * .22f, h * .12f))
    }
}
