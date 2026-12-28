package com.bunnyos.steps

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.bunnyos.alarms.heroTime
import com.bunnyos.face.ClockDial
import com.bunnyos.face.ClockPalette
import com.bunnyos.friends.friendRewardPicture
import com.bunnyos.ootd.outfitRewardPicture
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** How long the badge has the screen to itself before the reward it unlocked comes up. */
private const val AFTER_BADGE_MS = 1500L
/** How long a reward stays up before it makes way by itself; a tap hurries it. */
private const val SHOWN_MS = 4200L

/**
 * The one-time moment for a new reward: its picture on a bright disc, its medal pinned to it and
 * "You unlocked ...!" underneath, with confetti in the metal's colours. It is shown once per reward.
 */
@Composable
internal fun UnlockCelebration(reward: Reward, onDone: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val picture by produceState<ImageBitmap?>(null, reward) {
        value = if (reward.kind == RewardKind.OUTFIT) outfitRewardPicture(context, reward) else friendRewardPicture(reward)
    }
    val show = remember(reward) { Animatable(0f) }
    LaunchedEffect(reward) {
        delay(AFTER_BADGE_MS)
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        show.animateTo(1f, spring(dampingRatio = .55f, stiffness = 220f))
        delay(SHOWN_MS)
        show.animateTo(0f, tween(220))
        onDone()
    }
    if (show.value <= 0f) return
    val time by heroTime(true)
    val font = remember { FontFamily(Font("fonts/Fredoka.ttf", context.assets)) }
    val clock = remember { ClockDial() }
    val ground = Color(com.bunnyos.Accent.base)
    val ink = Color(com.bunnyos.Ground.ink)
    val accent = Color(com.bunnyos.Candy.behind(com.bunnyos.Accent.base))
    val metal = reward.badge.metal
    val line = "You unlocked ${reward.label}!"
    BoxWithConstraints(
        Modifier.fillMaxSize().graphicsLayer { alpha = show.value.coerceIn(0f, 1f) }
            .semantics { contentDescription = line }
            .clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = onDone),
        contentAlignment = Alignment.TopCenter,
    ) {
        val d = minOf(maxWidth, maxHeight)
        val unit = with(LocalDensity.current) { d.toSp() } / 200
        Canvas(Modifier.size(d)) {
            val s = size.minDimension
            drawRect(ground)
            // confetti: small strips falling from the top, each with its own speed and turn
            val colours = listOf(metal.base, accent, metal.lit, Color(0xFFFF8FB3), Color(0xFF6FD3C4))
            for (i in 0 until 26) {
                val seed = i * 37 % 101 / 101f
                val fall = ((time * (.16f + .1f * seed) + seed * 1.7f) % 1.25f) - .1f
                val x = s * (.12f + .76f * ((i * 61 % 97) / 97f)) + sin(time * 2f + i) * s * .012f
                val y = s * fall
                // keep them inside the round dial
                val dx = x / s - .5f
                val dy = y / s - .5f
                if (dx * dx + dy * dy > .21f) continue
                rotate(time * 140f * (if (i % 2 == 0) 1f else -1f) + i * 30f, Offset(x, y)) {
                    drawRoundRect(colours[i % colours.size].copy(alpha = .9f), Offset(x - s * .012f, y - s * .006f),
                        androidx.compose.ui.geometry.Size(s * .024f, s * .012f), androidx.compose.ui.geometry.CornerRadius(s * .004f))
                }
            }
            // the disc the reward sits on, grown in with the spring
            val grow = show.value
            val c = Offset(s * .5f, s * .37f)
            val r = s * .235f * grow
            drawCircle(Color(0xFF3B2A22).copy(alpha = .16f), r, c + Offset(r * .03f, r * .09f))
            drawCircle(Brush.radialGradient(listOf(Color.White, Color(0xFFFFF9F3), Color(0xFFF5E3DF)), c - Offset(r * .34f, r * .42f), r * 1.6f), r, c)
            picture?.let { p ->
                val box = (r * 1.62f).roundToInt()
                val w: Int
                val h: Int
                if (p.width >= p.height) { w = box; h = box * p.height / p.width } else { h = box; w = box * p.width / p.height }
                drawImage(p, dstOffset = IntOffset((c.x - w / 2f).roundToInt(), (c.y - h / 2f).roundToInt()), dstSize = IntSize(w, h))
            }
            // the medal that earned it, pinned to the disc's lower right
            val pin = PI.toFloat() * .25f
            drawMedal(reward.badge, c + Offset(cos(pin) * r * 1.02f, sin(pin) * r * 1.02f), s * .062f * grow)
        }
        Box(Modifier.offset(y = d * .655f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            BasicText(line, Modifier.fillMaxWidth(.62f),
                style = TextStyle(color = ink, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = unit * 17,
                    lineHeight = unit * 20, textAlign = TextAlign.Center))
        }
    }
}
