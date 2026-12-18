package com.bunnyos.talk

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import com.bunnyos.music.MusicType
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal val toyOrange get() = Color(com.bunnyos.Accent.base)
private val orangeLight get() = Color(com.bunnyos.Accent.lit)
private val orangeDeep get() = Color(com.bunnyos.Accent.shade)
private val creamHi = Color(0xFFFCF7EE)
private val creamMid = Color(0xFFF4EBDD)
private val creamEdge = Color(0xFFE5D9C8)
private val dotInk = Color(0xFF2B2427)
private val greyDot = Color(0xFFA79D95)
private val shade = Color(0xFF603844)

/** The disc and its grille cached as bitmaps, rebuilt only when the screen size changes. */
private class GrilleBitmaps {
    private var size = 0
    var base: ImageBitmap? = null
    var full: ImageBitmap? = null

    fun ensure(scope: DrawScope) {
        val side = scope.size.minDimension.toInt().coerceAtLeast(1)
        if (side == size && base != null) return
        size = side
        base = paint(scope, side) { paintBase() }
        full = paint(scope, side) { paintBase(); paintDots(center, 1f, 0, emptyList(), 0f, 1f, 0f, 1f, 0f, false) }
    }

    private fun paint(scope: DrawScope, side: Int, art: DrawScope.() -> Unit): ImageBitmap {
        val image = ImageBitmap(side, side)
        CanvasDrawScope().draw(scope, scope.layoutDirection, androidx.compose.ui.graphics.Canvas(image), Size(side.toFloat(), side.toFloat()), art)
        return image
    }
}

private fun DrawScope.grilleRadius() = size.minDimension * .27f
private fun DrawScope.dotRadius() = size.minDimension * .0078f

/** The cream disc: lit from the top left, a soft inner shadow at the rim and a sunken grille well. */
private fun DrawScope.paintBase() {
    val d = size.minDimension; val c = center; val r = d / 2
    drawRect(Brush.radialGradient(listOf(creamHi, creamMid, creamEdge), c - Offset(r * .16f, r * .22f), r * 1.18f), size = size)
    drawCircle(Brush.radialGradient(0f to Color.Transparent, .86f to Color.Transparent, 1f to shade.copy(alpha = .16f), center = c, radius = r), r, c)
    val rim = r * .965f
    drawCircle(Brush.linearGradient(listOf(Color.White.copy(alpha = .75f), Color.Transparent, shade.copy(alpha = .14f)), Offset(c.x - r, c.y - r), Offset(c.x + r, c.y + r)), rim, c, style = Stroke(d * .012f))
    val well = grilleRadius() * 1.2f
    drawCircle(Brush.linearGradient(listOf(shade.copy(alpha = .045f), Color.Transparent), Offset(c.x, c.y - well), Offset(c.x, c.y + well)), well, c)
    drawCircle(Brush.linearGradient(listOf(Color.Transparent, Color.White.copy(alpha = .5f)), Offset(c.x, c.y - well), Offset(c.x, c.y + well)), well, c, style = Stroke(d * .005f))
}

/**
 * Every dot of the grille, pressed into the disc: a light lip below and the dark hole above.
 * [mode] 0 plain, 1 voice ripple from [levels], 2 outward pulse at [front]. [clearR] keeps the
 * middle free for the microphone.
 */
private fun DrawScope.paintDots(c: Offset, alpha: Float, mode: Int, levels: List<Float>, front: Float, breath: Float, clearR: Float, inkAlpha: Float, lipAlpha: Float, ambientLook: Boolean) {
    val gR = grilleRadius(); val dr = dotRadius()
    val ink = if (ambientLook) Color(0xFFD9CDBF) else dotInk
    val hole = ink.copy(alpha = alpha * inkAlpha)
    val lip = Color.White.copy(alpha = .85f * alpha * (1f - lipAlpha))
    val n = Grille.total
    for (i in 0 until n) {
        if (clearR > 0f && !Grille.clearOf(i, clearR)) continue
        val ring = Grille.ring[i]
        var k = 1f
        if (mode == 1) k = Grille.rippleScale(Grille.levelAt(levels, ring)) else if (mode == 2) k = Grille.pulseScale(ring, front)
        val rr = dr * k * breath
        val p = Offset(c.x + Grille.x[i] * gR, c.y + Grille.y[i] * gR)
        if (lipAlpha < 1f && !ambientLook) drawCircle(lip, rr * 1.05f, p + Offset(dr * .22f, dr * .38f))
        drawCircle(hole, rr, p)
    }
}

private fun DrawScope.micGlyph(c: Offset, r: Float, color: Color) {
    drawRoundRect(color, c + Offset(-r * .22f, -r * .5f), Size(r * .44f, r * .72f), androidx.compose.ui.geometry.CornerRadius(r * .22f))
    drawArc(color, 10f, 160f, false, c + Offset(-r * .42f, -r * .3f), Size(r * .84f, r * .8f), style = Stroke(r * .11f, cap = StrokeCap.Round))
    drawLine(color, c + Offset(0f, r * .5f), c + Offset(0f, r * .66f), r * .11f, StrokeCap.Round)
    drawLine(color, c + Offset(-r * .2f, r * .66f), c + Offset(r * .2f, r * .66f), r * .11f, StrokeCap.Round)
}

/** A curved undo arrow: three quarters of a circle running clockwise, the head at its upper-left start. */
private fun DrawScope.undoGlyph(c: Offset, r: Float, color: Color) {
    val R = r * .5f; val w = r * .13f
    drawArc(color, 225f, 270f, false, c - Offset(R, R), Size(R * 2, R * 2), style = Stroke(w, cap = StrokeCap.Round))
    val a = 225f * PI.toFloat() / 180f
    val tip = c + Offset(cos(a) * R, sin(a) * R)
    val back = Offset(-sin(a), cos(a)) * -1f // the way the arc was travelling, reversed: pointing on past the tip
    val len = r * .32f
    for (s in listOf(-1f, 1f)) {
        val b = PI.toFloat() * .19f * s
        val dir = Offset(-(back.x * cos(b) - back.y * sin(b)), -(back.x * sin(b) + back.y * cos(b)))
        drawLine(color, tip, tip + dir * len, w, StrokeCap.Round)
    }
}

/** A solid cream speech bubble with a smile cut out in the button's orange: "say hi to family". Uses the 32 x 30 grid of [msgBubble]. */
private fun DrawScope.smileBubbleGlyph(c: Offset, r: Float, color: Color, smile: Color) {
    val k = r * .075f
    withTransform({ translate(c.x - 16f * k, c.y - 15f * k + r * .04f); scale(k, k, Offset.Zero) }) {
        drawPath(msgBubble, color)
        drawArc(smile, 25f, 130f, false, Offset(10.6f, 7.6f), Size(10.8f, 10.8f), style = Stroke(2.1f, cap = StrokeCap.Round))
    }
}

/** The big orange button of the reference: raised, lit from above, with a glyph painted on it. */
private fun DrawScope.orangeDisc(c: Offset, r: Float, flat: Boolean) {
    if (r <= 0f) return
    val body = if (flat) Color(0xFFB4A99F) else orangeDeep
    val top = if (flat) Color(0xFFCDC4BA) else orangeLight
    drawCircle(Brush.radialGradient(listOf(shade.copy(alpha = .30f), Color.Transparent), c + Offset(0f, r * .08f), r * 1.12f), r * 1.12f, c + Offset(0f, r * .08f))
    drawCircle(Brush.verticalGradient(listOf(top, body), c.y - r, c.y + r), r, c)
    drawCircle(Brush.linearGradient(listOf(Color.White.copy(alpha = .5f), Color.Transparent), Offset(c.x - r, c.y - r), Offset(c.x + r, c.y + r)), r * .985f, c, style = Stroke(r * .02f))
}

@Composable
internal fun GrilleFace(ui: TalkUi, t: Float, modifier: Modifier = Modifier, extras: DrawScope.(Offset, Float) -> Unit = { _, _ -> }) {
    val bitmaps = remember { GrilleBitmaps() }
    val sending = ui.sentAgo >= 0f && !ui.recording
    val grow by animateFloatAsState(if (ui.recording || sending) 1f else 0f, spring(.62f, Spring.StiffnessMediumLow), label = "MicGrow")
    val bump by animateFloatAsState(if (ui.away) .82f else 1f, spring(.7f, Spring.StiffnessMedium), label = "AwayShrink")
    Canvas(modifier) {
        val d = size.minDimension; val c = center; val r = d / 2
        if (ui.ambient) {
            drawRect(Color(0xFF0E0C0B), size = size)
            paintDots(c, .42f, 0, emptyList(), 0f, 1f, 0f, 1f, 1f, true)
            return@Canvas
        }
        bitmaps.ensure(this)
        val live = ui.recording || grow > .01f || sending || ui.unread != null || ui.playing || ui.progress >= 0f
        if (!live) drawImage(bitmaps.full!!) else {
            drawImage(bitmaps.base!!)
            val front = if (sending) (ui.sentAgo / .9f) else 0f
            val voice = ui.recording || ui.playing
            val mode = if (voice) 1 else if (sending && front < 1f) 2 else 0
            val breath = if (ui.unread != null && !voice) Grille.breathScale(t) else 1f
            val circleR = d * .39f * grow * bump
            if (grow > .01f) orangeDisc(c, circleR, ui.away)
            val onOrange = grow > .5f
            paintDots(c, 1f, mode, ui.levels, front, breath, if (onOrange) .45f else 0f, if (onOrange) .78f else 1f, if (onOrange) 1f else 0f, false)
            if (grow > .01f) {
                val ink = Color(0xFFFFF7EC).copy(alpha = grow.coerceIn(0f, 1f))
                if (sending) {
                    val ringR = circleR + d * .035f
                    val left = (1f - ui.sentAgo / 5f).coerceIn(0f, 1f)
                    drawArc(toyOrange, -90f, 360f * left, false, c - Offset(ringR, ringR), Size(ringR * 2, ringR * 2), style = Stroke(d * .008f, cap = StrokeCap.Round))
                    undoGlyph(c, d * .2f * grow, ink)
                } else drawIntoCanvas { micGlyph(c, d * .2f * grow, ink) }
            }
        }
        if (ui.progress >= 0f) {
            val ringR = r * .955f
            drawArc(toyOrange.copy(alpha = .16f), -90f, 360f, false, c - Offset(ringR, ringR), Size(ringR * 2, ringR * 2), style = Stroke(d * .007f))
            drawArc(toyOrange, -90f, 360f * ui.progress, false, c - Offset(ringR, ringR), Size(ringR * 2, ringR * 2), style = Stroke(d * .007f, cap = StrokeCap.Round))
        }
        // the status dot only has a job on the home screen: pairing and setup have nothing to report
        if (ui.mode == TalkMode.HOME) {
            val tint = if (ui.error) greyDot else toyOrange
            // status dot at the top: pulses for a waiting note, blinks once a note is sent
            val top = Offset(c.x, c.y - r * .84f)
            val dr = d * .017f
            val pulse = if (ui.unread != null) 1f + .38f * (.5f + .5f * sin(t * 5f)) else 1f
            if (ui.unread != null) drawCircle(tint.copy(alpha = .22f * (1.4f - (pulse - 1f) * 2f).coerceIn(0f, 1f)), dr * pulse * 2.1f, top)
            drawCircle(tint.copy(alpha = Grille.blink(if (sending) ui.sentAgo else -1f)), dr * pulse, top)
            if (ui.pending > 0 && !ui.error) drawCircle(tint.copy(alpha = .55f), dr * 1.9f, top, style = Stroke(d * .004f))
            // one small dot per waiting note
            val waiting = ui.unreadCount.coerceAtMost(5)
            for (k in 0 until waiting) drawCircle(tint, d * .0085f, Offset(c.x + (k - (waiting - 1) / 2f) * d * .034f, top.y + d * .068f))
        }
        if (ui.progress >= 0f && ui.wave.isNotEmpty()) playWave(c, d, ui.wave, ui.progress)
        extras(c, d)
    }
}

/** The six pairing digits as big soft numerals on a plate over the grille; the ring around the edge counts the time down. */
internal fun DrawScope.codeNumerals(code: String, left: Float) {
    val d = size.minDimension; val c = center; val rr = d / 2 - d * .035f
    drawArc(toyOrange.copy(alpha = .18f), -90f, 360f, false, c - Offset(rr, rr), Size(rr * 2, rr * 2), style = Stroke(d * .012f, cap = StrokeCap.Round))
    drawArc(toyOrange, -90f, 360f * left, false, c - Offset(rr, rr), Size(rr * 2, rr * 2), style = Stroke(d * .012f, cap = StrokeCap.Round))
    val plate = d * .27f
    drawCircle(Brush.radialGradient(listOf(creamHi.copy(alpha = .8f), creamMid.copy(alpha = .8f)), c - Offset(plate * .3f, plate * .4f), plate * 1.5f), plate * 1.02f, c + Offset(0f, plate * .03f))
    drawCircle(Color.White.copy(alpha = .7f), plate, c, style = Stroke(d * .004f))
    if (code.length == 6) drawIntoCanvas { cv ->
        val big = d * .2f
        // two rows of numerals as one block: a gap of .15 of the digit height, measured from the glyphs and not the font box
        val digit = MusicType.digitHeight(big)
        val pitch = CodeLayout.pitch(digit)
        MusicType.draw(cv.nativeCanvas, code.substring(0, 3), c.x, MusicType.cyForGlyphCentre(c.y - pitch / 2, big), big, MusicType.Tone.INK, 1f)
        MusicType.draw(cv.nativeCanvas, code.substring(3), c.x, MusicType.cyForGlyphCentre(c.y + pitch / 2, big), big, MusicType.Tone.INK, 1f)
    }
}

internal fun DrawScope.pairButton(busy: Boolean, t: Float) {
    val d = size.minDimension; val c = center
    val r = d * .17f * (if (busy) 1f + .05f * sin(t * 6f) else 1f)
    orangeDisc(c, r, false)
    smileBubbleGlyph(c, r, Color(0xFFFFF7EC), orangeDeep)
}
