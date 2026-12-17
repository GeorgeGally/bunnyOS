package com.bunnyos.friends

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import com.bunnyos.voice.VoiceState
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

private val CUE_CREAM = Color(0xf2fff6e8)
private val CUE_CORAL = Color(0xffe0485f)
private val CUE_PLUM = Color(0xff7a55c9)
private val CUE_TEAL = Color(0xff2fa59a)

/** Sideways offset, in screen fractions, of the quick shake after a hold that caught nothing; [t] is 0..1 through the shake. */
internal fun shakeOffset(t: Float): Float = if (t <= 0f || t >= 1f) 0f else (exp(-3.2f * t) * sin(t * 6f * PI.toFloat()) * .028f)

/**
 * What the child sees for each voice state, drawn over the Friend. Every mark has a cream halo under a coloured core so it
 * reads on any outfit colour and on the round 454 px screen. [t] runs 0..1 and repeats; [level] is the microphone (or the
 * mouth while she talks) in 0..1.
 */
internal fun DrawScope.voiceCue(state: VoiceState, t: Float, level: Float) {
    val edge = size.minDimension
    when (state) {
        VoiceState.LISTENING -> listeningCue(edge, t, level)
        VoiceState.THINKING -> thinkingCue(edge, t)
        VoiceState.SPEAKING -> speakingCue(edge, level)
        VoiceState.IDLE -> Unit
    }
}

private fun DrawScope.halo(color: Color, radius: Float, width: Float, alpha: Float = 1f) {
    drawCircle(CUE_CREAM.copy(alpha = CUE_CREAM.alpha * alpha), radius, center, style = Stroke(width * 1.7f))
    drawCircle(color.copy(alpha = alpha), radius, center, style = Stroke(width))
}

private fun DrawScope.listeningCue(edge: Float, t: Float, level: Float) {
    // a ring hugging the edge, thicker as the voice gets louder
    val width = edge * (.032f + .05f * level)
    val r = edge * .5f - width * 1.05f
    halo(CUE_CORAL, r, width)
    // two ripples drift inward from the ring
    for (k in 0..1) {
        val p = (t + k * .5f) % 1f
        drawCircle(CUE_CORAL.copy(alpha = (1f - p) * (.3f + .35f * level)), r - edge * .09f * p, center, style = Stroke(edge * .014f))
    }
    mic(edge, level)
}

private fun DrawScope.mic(edge: Float, level: Float) {
    val at = Offset(center.x, size.height - edge * .155f)
    val puff = 1f + .12f * level
    drawCircle(CUE_CREAM, edge * .085f * puff, at)
    drawCircle(CUE_CORAL, edge * .085f * puff, at, style = Stroke(edge * .01f))
    val w = edge * .05f
    val h = edge * .085f
    val top = at.y - h * .62f
    drawRoundRect(CUE_CORAL, Offset(at.x - w / 2, top), Size(w, h), CornerRadius(w / 2))
    drawArc(CUE_CORAL, 0f, 180f, false, Offset(at.x - w * .95f, top + h * .2f), Size(w * 1.9f, h * .85f), style = Stroke(edge * .009f, cap = StrokeCap.Round))
    drawLine(CUE_CORAL, Offset(at.x, top + h * 1.05f), Offset(at.x, top + h * 1.3f), edge * .009f, StrokeCap.Round)
}

private fun DrawScope.thinkingCue(edge: Float, t: Float) {
    // a slow arc circling the edge
    val width = edge * .032f
    val r = edge * .5f - width * 1.05f
    val box = Offset(center.x - r, center.y - r)
    val sweep = 110f
    drawArc(CUE_CREAM, t * 360f, sweep, false, box, Size(r * 2, r * 2), style = Stroke(width * 1.7f, cap = StrokeCap.Round))
    drawArc(CUE_PLUM, t * 360f, sweep, false, box, Size(r * 2, r * 2), style = Stroke(width, cap = StrokeCap.Round))
    // a thought bubble beside her head: two trailing puffs, then a cloud holding three bouncing dots
    val bubble = Offset(center.x + edge * .3f, center.y - edge * .25f)
    drawCircle(CUE_CREAM, edge * .018f, Offset(center.x + edge * .2f, center.y - edge * .12f))
    drawCircle(CUE_CREAM, edge * .03f, Offset(center.x + edge * .235f, center.y - edge * .17f))
    val w = edge * .22f
    val h = edge * .125f
    drawRoundRect(CUE_CREAM, Offset(bubble.x - w / 2, bubble.y - h / 2), Size(w, h), CornerRadius(h / 2))
    drawRoundRect(CUE_PLUM, Offset(bubble.x - w / 2, bubble.y - h / 2), Size(w, h), CornerRadius(h / 2), style = Stroke(edge * .008f))
    for (i in 0..2) {
        val phase = (t * 2.2f - i * .16f) % 1f
        val up = if (phase < .5f) sin(phase * 2f * PI.toFloat()) else 0f
        drawCircle(CUE_PLUM, edge * .019f, Offset(bubble.x + (i - 1) * edge * .055f, bubble.y - up * edge * .032f))
    }
}

private fun DrawScope.speakingCue(edge: Float, mouth: Float) {
    // the ring calms into a gentle glow that follows her mouth
    val base = edge * .5f
    for (i in 0..3) {
        val r = base - edge * (.012f + .017f * i)
        drawCircle(CUE_TEAL.copy(alpha = (.22f + .4f * mouth) * (1f - i * .2f)), r, center, style = Stroke(edge * (.05f - .009f * i)))
    }
    drawCircle(CUE_CREAM.copy(alpha = .8f), base - edge * .014f, center, style = Stroke(edge * .016f))
    drawCircle(CUE_TEAL.copy(alpha = .8f + .2f * mouth), base - edge * .014f, center, style = Stroke(edge * (.012f + .01f * mouth)))
}
