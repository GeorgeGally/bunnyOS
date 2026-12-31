package com.bunnyos.game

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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.bunnyos.alarms.AlarmText
import com.bunnyos.alarms.SPLASH_ACT
import com.bunnyos.alarms.SPLASH_PACE
import com.bunnyos.alarms.heroTime
import com.bunnyos.alarms.mix
import com.bunnyos.friends.Figure
import com.bunnyos.friends.rememberFriendFrames
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The Games section's own splash, like the Steps and Walkie Talkie ones: the Friend peeking over a candy game pad on
 * the system colour, and the name under it. It stays until it is tapped (the captain: "wheres my games splash?"); the
 * tap goes in to the games.
 */
@Composable
internal fun GamesSplash(running: Boolean, onTap: () -> Unit) {
    val tap = Modifier.clickable(remember { MutableInteractionSource() }, null, onClick = onTap)
    BoxWithConstraints(tap.fillMaxSize().background(com.bunnyos.Ground.color).semantics { contentDescription = "Games" },
        contentAlignment = Alignment.Center) {
        val hero = maxWidth * .46f
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            GamePadHero(Modifier.size(hero), running)
            AlarmText("Games", 21)
        }
    }
}

private val padCream = Color(0xFFFFF7EE)
private val padInk = Color(0xFF4A3038)
private val buttonColours = listOf(Color(0xFFFF5C8A), Color(0xFFFFC24B), Color(0xFF5BD37A), Color(0xFF4FA7FF))

@Composable
private fun GamePadHero(modifier: Modifier, running: Boolean) {
    val head = rememberFriendFrames(Figure.HEAD, 256)?.firstOrNull()
    // plays its little act once, then rests: a waiting splash asks for no more frames
    val time by heroTime(running, SPLASH_ACT, SPLASH_PACE)
    val base = com.bunnyos.Ground.candyColor
    val lit = base.mix(Color.White, .35f)
    val deep = base.mix(Color.Black, .3f)
    Canvas(modifier) {
        val s = size.minDimension
        val cx = size.width / 2f
        val w = s * .9f
        val h = s * .44f
        val left = cx - w / 2f
        val top = s * .5f
        // the Friend first, peeking over the pad and bobbing a little while it plays
        if (head != null) {
            val side = s * .56f
            val bob = if (running) sin(time * 7f) * exp(-time * 1.4f) * s * .03f else 0f
            rotate(if (running) sin(time * 5f) * 4f * exp(-time) else 0f, Offset(cx, top)) {
                drawImage(head, dstOffset = IntOffset((cx - side / 2f).roundToInt(), (top - side * .78f + bob).roundToInt()),
                    dstSize = IntSize(side.roundToInt(), side.roundToInt()), filterQuality = FilterQuality.High)
            }
        }
        // the pad: a soft candy pill with depth, then its lit front and a shine
        drawOval(Color(0x22352A24), Offset(left + s * .04f, top + h - s * .03f), Size(w - s * .08f, s * .1f))
        val round = CornerRadius(h / 2f)
        drawRoundRect(deep, Offset(left, top + s * .03f), Size(w, h), round)
        drawRoundRect(Brush.verticalGradient(listOf(lit, base), top, top + h), Offset(left, top), Size(w, h), round)
        drawRoundRect(Brush.linearGradient(listOf(Color.White.copy(alpha = .45f), Color.Transparent), Offset(left, top), Offset(left + w, top + h)),
            Offset(left + s * .006f, top + s * .006f), Size(w - s * .012f, h - s * .012f), round, style = Stroke(s * .01f))
        // the cross on the left
        val dx = left + w * .27f
        val dy = top + h * .52f
        val arm = s * .07f
        val thick = s * .055f
        drawRoundRect(padCream, Offset(dx - arm, dy - thick / 2f), Size(arm * 2f, thick), CornerRadius(thick * .3f))
        drawRoundRect(padCream, Offset(dx - thick / 2f, dy - arm), Size(thick, arm * 2f), CornerRadius(thick * .3f))
        drawCircle(padInk.copy(alpha = .18f), thick * .22f, Offset(dx, dy))
        // four round buttons on the right, each popping in turn as the splash starts
        val bx = left + w * .73f
        val gap = s * .068f
        val spots = listOf(Offset(bx, dy - gap), Offset(bx + gap, dy), Offset(bx, dy + gap), Offset(bx - gap, dy))
        spots.forEachIndexed { i, at ->
            val t = time - .15f - i * .14f
            val pop = if (!running) 1f else if (t <= 0f) 0f else 1f + .25f * exp(-t * 6f) * sin(t * 18f)
            if (pop <= 0f) return@forEachIndexed
            val r = s * .036f * pop
            drawCircle(buttonColours[i].mix(Color.Black, .25f), r, at + Offset(0f, s * .008f))
            drawCircle(buttonColours[i], r, at)
            drawCircle(Color.White.copy(alpha = .55f), r * .35f, at + Offset(-r * .3f, -r * .35f))
        }
    }
}
