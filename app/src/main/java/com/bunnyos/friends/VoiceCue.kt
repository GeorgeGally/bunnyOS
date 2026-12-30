package com.bunnyos.friends

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import com.bunnyos.friends.face.FaceState
import com.bunnyos.voice.VoiceState
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

private val CUE_CREAM = Color(0xf2fff6e8)
private val CUE_CORAL = Color(0xffe0485f)
private val CUE_PLUM = Color(0xff7a55c9)
private val CUE_TEAL = Color(0xff2fa59a)
/** The loader's rim, dark enough under cream to show on a pale system colour too. */
private val CUE_RIM = Color(0x8c1d1430)
private const val LOADER_SWEEP = 100f

/** Sideways offset, in screen fractions, of the quick shake after a hold that caught nothing; [t] is 0..1 through the shake. */
internal fun shakeOffset(t: Float): Float = if (t <= 0f || t >= 1f) 0f else (exp(-3.2f * t) * sin(t * 6f * PI.toFloat()) * .028f)

/**
 * The cue for [voice] while her face is in [face]. She has her answer before any sound of it has come over the
 * network, and that wait is still thinking: from the moment the finger lifts until she is heard, a loader runs round the edge.
 */
internal fun cueFor(voice: VoiceState, face: FaceState): VoiceState =
    if (voice == VoiceState.SPEAKING && face == FaceState.THINKING) VoiceState.THINKING else voice

/**
 * What the child sees for each voice state, drawn over the Friend. Every mark has a cream halo under a coloured core so it
 * reads on any outfit colour and on the round 454 px screen. [t] runs 0..1 and repeats; [level] is the microphone (or the
 * mouth while she talks) in 0..1.
 */
internal fun DrawScope.voiceCue(state: VoiceState, t: Float, level: Float, ready: Boolean = true) {
    val edge = size.minDimension
    when (state) {
        VoiceState.LISTENING -> if (ready) listeningCue(edge, t, level) else readyingCue(edge, t)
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

/** Held, the microphone not open yet: a thin ring breathing at the edge, no microphone, so "not yet" reads before "now". */
private fun DrawScope.readyingCue(edge: Float, t: Float) {
    val width = edge * .02f
    val breath = .45f + .35f * sin(t * 2f * PI.toFloat())
    halo(CUE_CORAL, edge * .5f - width * 1.6f, width, breath)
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
    // a loader round the very edge: a bright arc chasing round a faint track, cream on a dark rim so it reads on every system colour
    val width = edge * .036f
    val r = edge * .5f - width * 1.1f
    val box = Size(r * 2f, r * 2f)
    val corner = Offset(center.x - r, center.y - r)
    drawCircle(CUE_CREAM.copy(alpha = .28f), r, center, style = Stroke(width))
    val start = t * 360f - 90f
    drawArc(CUE_RIM, start, LOADER_SWEEP, false, corner, box, style = Stroke(width * 1.7f, cap = StrokeCap.Round))
    drawArc(CUE_CREAM.copy(alpha = 1f), start, LOADER_SWEEP, false, corner, box, style = Stroke(width, cap = StrokeCap.Round))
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
