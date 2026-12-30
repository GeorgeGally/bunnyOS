package com.bunnyos.steps

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.bunnyos.friends.Figure
import com.bunnyos.friends.FriendStore
import com.bunnyos.friends.MedalSpot
import com.bunnyos.friends.clearForMedal
import com.bunnyos.friends.medalRibbon
import com.bunnyos.friends.rememberFriendFrames
import com.bunnyos.friends.walkMedalSpots
import kotlinx.coroutines.delay
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

/** The medal's radius in the Friend's model units: most of the tummy's width. */
private const val MEDAL_UNITS = .46f
private const val CHEER_MS = 1500

/** What the Friend's medal does at [t], 0..1 through its little celebration; at 1 everything is at rest. */
internal class MedalCheer(val hop: Float, val swing: Float, val scale: Float, val sparks: Float) {
    companion object {
        /** [fresh]: the medal was only just earned, so it pops in; otherwise it is already on and gives a bounce. */
        fun at(t: Float, fresh: Boolean): MedalCheer {
            if (t >= 1f) return MedalCheer(0f, 0f, 1f, 0f)
            val fade = 1f - t
            val hop = if (t < .5f) abs(sin(t * 4f * PI.toFloat())) * (1f - t) else 0f
            val wobble = exp(-t * 6f) * cos(t * 22f)
            return MedalCheer(hop, 16f * sin(t * 20f) * fade * fade, if (fresh) (1f - wobble).coerceAtLeast(0f) else 1f + .18f * sin(t * 22f) * exp(-t * 6f), fade)
        }
    }
}

/**
 * The chosen Friend, walking on the spot while the page is live. On a day that has earned a [badge] it wears
 * that medal, and hops with a few sparks each time the page opens; a buzz marks the first time.
 */
@Composable
internal fun WalkingBunny(active: Boolean, today: LocalDate, badge: Badge, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val view = LocalView.current
    val owner = LocalLifecycleOwner.current
    val store = remember { StepHistoryStore.get(context) }
    val own = FriendStore.get(context).look
    val look = if (badge == Badge.NONE) own else own.clearForMedal()
    val ready = rememberFriendFrames(Figure.WALK, 256, look)
    // a change of outfit takes a moment to draw; the Friend keeps the old one on until then
    var frames by remember { mutableStateOf(ready) }
    if (ready != null) frames = ready
    val spots = remember(look.animal) { walkMedalSpots(look.animal) }
    var frame by remember { mutableIntStateOf(0) }
    val drawn = frames != null
    LaunchedEffect(active, drawn, owner) {
        if (active && drawn) owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) { delay(50); frame++ }
        }
    }
    val fresh = remember(today, badge) { badge > store.popped(today) }
    val cheer = remember(today, badge) { Animatable(if (fresh) 0f else 1f) }
    LaunchedEffect(active, drawn, cheer) {
        if (!active || !drawn || badge == Badge.NONE) return@LaunchedEffect
        if (badge > store.popped(today)) {
            store.setPopped(today, badge)
            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        }
        cheer.snapTo(0f)
        cheer.animateTo(1f, tween(CHEER_MS, easing = LinearEasing))
    }
    val ribbon = Color(medalRibbon(look.fur) or 0xFF000000.toInt())
    Canvas(if (badge == Badge.NONE) modifier else modifier.semantics { contentDescription = "${badge.label} badge today" }) {
        val list = frames ?: return@Canvas
        val at = frame % list.size
        val play = if (badge == Badge.NONE) MedalCheer.at(1f, false) else MedalCheer.at(cheer.value, fresh)
        translate(0f, -size.height * .05f * play.hop) {
            drawImage(list[at], dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
            if (badge != Badge.NONE) drawWornMedal(badge, spots[at % spots.size], play, ribbon)
        }
    }
}

private fun DrawScope.drawWornMedal(badge: Badge, spot: MedalSpot, play: MedalCheer, ribbon: Color) {
    val s = size.minDimension
    val left = spot.left * s
    val right = spot.right * s
    val tummy = spot.tummy * s
    val r = s * spot.unit * MEDAL_UNITS * play.scale
    if (r <= 0f) return
    rotate(play.swing, (left + right) / 2f) {
        // one band of ribbon from each side of the neck, meeting behind the medal, with a pale stripe down the middle
        for ((color, width) in listOf(ribbon to .17f, Color(0xFFFFF0DC) to .05f)) for (end in listOf(left, right)) {
            drawPath(Path().apply { moveTo(end.x, end.y); lineTo(tummy.x, tummy.y - r * .6f) }, color,
                style = androidx.compose.ui.graphics.drawscope.Stroke(s * spot.unit * width, cap = StrokeCap.Round))
        }
        drawMedal(badge, tummy, r)
    }
    if (play.sparks <= 0f) return
    val out = 1f - play.sparks * play.sparks
    for (k in 0 until 8) {
        val a = k * PI.toFloat() / 4f + .4f
        val from = s * spot.unit * MEDAL_UNITS * (1.25f + 1.2f * out)
        val to = from + s * .05f * play.sparks
        val way = Offset(cos(a), sin(a))
        drawLine((if (k % 2 == 0) badge.metal.deep else ribbon).copy(alpha = play.sparks), tummy + way * from, tummy + way * to, s * .018f, StrokeCap.Round)
    }
}
