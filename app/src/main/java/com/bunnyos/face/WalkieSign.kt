package com.bunnyos.face

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.bunnyos.talk.TalkStore
import com.bunnyos.talk.TalkUnread
import kotlin.math.sin

private val cream = Color(0xFFFAF3E8)
private val edge = Color(0xFFE6D8C3)
private val ink = Color(0xFF40373E)
private val rose = Color(0xFFE9A9C2)
private val paw = Color(0xFFE9C4D7)

/**
 * Friend holds up a little cream card with the walkie icon and a heart while a parent's message
 * is unread. It wobbles, a tap opens the walkie page and plays the message, and it goes away as
 * soon as the message has been listened to.
 */
@Composable
internal fun BoxScope.WalkieSign(width: Float = 0.34f, bottom: androidx.compose.ui.unit.Dp = 22.dp) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { TalkUnread.ensureLoaded(TalkStore(context.applicationContext)) }
    val unread by TalkUnread.ids.collectAsState()
    if (unread.isEmpty()) return
    val t = rememberInfiniteTransition(label = "walkie-sign")
    val phase by t.animateFloat(0f, (2 * Math.PI).toFloat(), infiniteRepeatable(tween(2200, easing = LinearEasing), RepeatMode.Restart), label = "wobble")
    Canvas(
        Modifier
            .align(Alignment.BottomCenter)
            .padding(bottom = bottom)
            .fillMaxWidth(width)
            .aspectRatio(1.2f)
            .semantics { contentDescription = "New walkie message. Tap to listen" }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {
                TalkUnread.playFirst.value = true
                (context as? com.bunnyos.MainActivity)?.openWalkie()
            })
    ) {
        val bounce = sin(phase * 2f) * size.height * 0.025f
        rotate(sin(phase) * 4f, Offset(size.width / 2f, size.height)) {
            drawSign(bounce)
        }
    }
}

private fun DrawScope.drawSign(bounce: Float) {
    val w = size.width
    val h = size.height
    val top = h * 0.14f + bounce
    val card = Size(w * 0.84f, h * 0.76f)
    val left = (w - card.width) / 2f
    drawRoundRect(edge, Offset(left, top + h * 0.02f), card, CornerRadius(w * 0.14f))
    drawRoundRect(cream, Offset(left, top), card, CornerRadius(w * 0.14f))
    // walkie-talkie
    val bx = left + card.width * 0.20f
    val by = top + card.height * 0.20f
    val bw = card.width * 0.26f
    val bh = card.height * 0.62f
    drawRoundRect(ink, Offset(bx + bw * 0.12f, by - card.height * 0.12f), Size(bw * 0.16f, card.height * 0.16f), CornerRadius(bw * 0.06f))
    drawRoundRect(ink, Offset(bx, by), Size(bw, bh), CornerRadius(bw * 0.22f))
    drawRoundRect(cream, Offset(bx + bw * 0.18f, by + bh * 0.12f), Size(bw * 0.64f, bh * 0.2f), CornerRadius(bw * 0.06f))
    for (i in 0..1) drawLine(cream, Offset(bx + bw * 0.22f, by + bh * (0.5f + i * 0.14f)), Offset(bx + bw * 0.78f, by + bh * (0.5f + i * 0.14f)), bw * 0.07f)
    // sound waves
    val wx = bx + bw * 1.18f
    val wy = by + bh * 0.22f
    for (i in 0..1) {
        val r = bw * (0.28f + i * 0.26f)
        drawArc(rose, -50f, 100f, false, Offset(wx - r, wy - r), Size(r * 2, r * 2), style = Stroke(bw * 0.07f, cap = androidx.compose.ui.graphics.StrokeCap.Round))
    }
    // heart
    val cx = left + card.width * 0.72f
    val cy = top + card.height * 0.58f
    val s = card.width * 0.17f
    val heart = Path().apply {
        moveTo(cx, cy + s * 0.9f)
        cubicTo(cx - s * 1.6f, cy - s * 0.1f, cx - s * 0.7f, cy - s * 1.3f, cx, cy - s * 0.45f)
        cubicTo(cx + s * 0.7f, cy - s * 1.3f, cx + s * 1.6f, cy - s * 0.1f, cx, cy + s * 0.9f)
        close()
    }
    drawPath(heart, rose)
    // paws holding the lower corners
    val pr = w * 0.085f
    drawCircle(paw, pr, Offset(left + card.width * 0.10f, top + card.height * 0.97f))
    drawCircle(paw, pr, Offset(left + card.width * 0.90f, top + card.height * 0.97f))
}

/**
 * The dim always-on clock's version of the sign: a small walkie outline under the hands while a message waits, in
 * the same thin bright lines as the sleeping dial and moved with it, so nothing stays lit in one place.
 */
internal fun DrawScope.drawAmbientWalkie(driftX: Float, driftY: Float) {
    val d = size.minDimension
    val w = d * 0.07f
    val h = w * 1.5f
    val left = d / 2f - w / 2f + driftX
    val top = d * 0.76f + driftY
    val line = Stroke(d * 0.008f)
    val grey = Color(0xFFBDBDBD)
    drawRoundRect(grey, Offset(left, top), Size(w, h), CornerRadius(w * 0.22f), style = line)
    drawLine(grey, Offset(left + w * 0.25f, top), Offset(left + w * 0.25f, top - h * 0.3f), d * 0.008f)
    drawRoundRect(grey, Offset(left + w * 0.2f, top + h * 0.16f), Size(w * 0.6f, h * 0.22f), CornerRadius(w * 0.08f), style = line)
    drawCircle(rose, d * 0.012f, Offset(left + w * 1.35f, top + h * 0.2f))
}
