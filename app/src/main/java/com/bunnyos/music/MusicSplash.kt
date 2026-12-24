package com.bunnyos.music

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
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
 * The music splash, laid out like the walkie's and for the same time, on the system colour: the Friend in its
 * headphones nods to the beat while candy notes pop out round it. A tap hurries it on.
 */
@Composable
internal fun MusicSplash(running: Boolean, onSkip: () -> Unit) {
    val skip = Modifier.clickable(remember { MutableInteractionSource() }, null, onClick = onSkip)
    val plate = Color(Accent.base)
    val ink = if (com.bunnyos.faces.FaceContrast.contrast(0xFFFFFFFF.toInt(), Accent.base) >= 2.5) Color.White else Color(0xFF1E1B19)
    BoxWithConstraints(skip.fillMaxSize().background(plate).semantics { contentDescription = "Music" }, contentAlignment = Alignment.Center) {
        val hero = maxWidth * .48f
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            MusicHero(Modifier.size(hero), running)
            AlarmText("Music", 21, ink)
        }
    }
}

@Composable
private fun MusicHero(modifier: Modifier, running: Boolean) {
    val friend = rememberLoudFriend(4)
    val time by heroTime(running)
    val candy = Color(Candy.behind(Accent.base))
    val edge = Color(com.bunnyos.faces.FaceContrast.mix(Candy.behind(Accent.base), 0xFF000000.toInt(), 25))
    Canvas(modifier) {
        val s = size.minDimension
        val nod = if (running) sin(time * 7f) * 4f else 0f
        if (friend != null) {
            val side = s * .86f
            rotate(nod, Offset(size.width / 2f, s * .9f)) {
                drawImage(friend, dstOffset = IntOffset((size.width / 2f - side / 2f).roundToInt(), (s * .96f - side).roundToInt()),
                    dstSize = IntSize(side.roundToInt(), side.roundToInt()), filterQuality = FilterQuality.High)
            }
        }
        // at rest the notes are out, so the page reads while it slides in
        val spots = listOf(Offset(.12f, .3f), Offset(.86f, .2f), Offset(.9f, .62f))
        for (i in 0 until MusicHeroBeat.NOTES) {
            val k = if (running) MusicHeroBeat.popped(i, time) else 1f
            if (k <= 0f) continue
            val at = Offset(spots[i].x * s, spots[i].y * s - (if (running) sin(time * 4f + i) * s * .015f else 0f))
            note(at, s * .1f * k, candy, edge, if (i == 1) -12f else 10f)
        }
    }
}

/** A fat quaver: a round head, a stem and a flag, in the candy colour with a darker edge. */
private fun DrawScope.note(at: Offset, h: Float, body: Color, edge: Color, tilt: Float) {
    if (h <= 0f) return
    withTransform({ translate(at.x, at.y); rotate(tilt, Offset.Zero) }) {
        for ((color, grow) in listOf(edge to h * .06f, body to 0f)) {
            drawOval(color, Offset(-h * .42f - grow, h * .38f - grow), Size(h * .62f + grow * 2, h * .46f + grow * 2))
            drawRoundRect(color, Offset(h * .06f - grow, -h * .62f - grow), Size(h * .16f + grow * 2, h * 1.24f + grow * 2), CornerRadius(h * .08f))
            drawRoundRect(color, Offset(h * .06f - grow, -h * .62f - grow), Size(h * .5f + grow * 2, h * .26f + grow * 2), CornerRadius(h * .13f))
        }
        drawOval(Color.White.copy(alpha = .45f), Offset(-h * .3f, h * .44f), Size(h * .22f, h * .12f))
    }
}
