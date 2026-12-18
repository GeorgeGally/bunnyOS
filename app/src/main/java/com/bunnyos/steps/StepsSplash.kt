package com.bunnyos.steps

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import com.bunnyos.alarms.brass
import com.bunnyos.alarms.brassDeep
import com.bunnyos.alarms.brassLit
import com.bunnyos.alarms.heroTime
import com.bunnyos.alarms.mix
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin

private val sole = Color(0xFFFFFDFA)
private val soleDeep = Color(0xFFE9D6CC)
private val shadow = Color(0xFF352A24).copy(alpha = .13f)

/**
 * A trainer in the system colour for the steps splash, the alarm clock's sibling: it takes two
 * springy steps on the spot, heel up then down, with a puff of dust behind each landing.
 */
@Composable
internal fun TrainerHero(modifier: Modifier = Modifier, running: Boolean) {
    val body = Color(com.bunnyos.Accent.base)
    val time by heroTime(running)
    Canvas(modifier) {
        val s = size.minDimension
        val ox = (size.width - s) / 2f
        val oy = (size.height - s) / 2f + s * .04f
        fun x(v: Float) = ox + s * v
        fun y(v: Float) = oy + s * v
        // one step every .55 s; at rest (time 0) the shoe stands flat, so the still icon reads too
        val beat = time / .55f
        val swing = if (running) max(0f, sin(beat * PI.toFloat())) * (if (beat < 2f) 1f else 0f) else 0f
        val lift = swing * s * .09f
        val land = if (running && beat < 2.6f) (beat % 1f).let { if (beat >= 1f) it else 2f } else 2f
        drawOval(shadow, Offset(x(.12f + .06f * swing), y(.8f)), Size(s * (.78f - .12f * swing), s * .085f))
        // dust behind the heel just after each landing
        if (land < .45f) {
            val k = land / .45f
            for ((i, dx) in listOf(.0f, .055f, .1f).withIndex()) {
                drawCircle(soleDeep.copy(alpha = (1f - k) * .9f), s * (.03f - .006f * i) * (.6f + k),
                    Offset(x(.1f - dx - .05f * k), y(.76f - .03f * i - .04f * k)))
            }
        }
        translate(0f, -lift) {
            rotate(-11f * swing, Offset(x(.84f), y(.78f))) {
                // sole: its depth, then the lit rubber, a little turned up at the toe
                val tread = Path().apply {
                    moveTo(x(.1f), y(.68f))
                    lineTo(x(.86f), y(.66f))
                    cubicTo(x(.95f), y(.66f), x(.97f), y(.76f), x(.9f), y(.79f))
                    lineTo(x(.16f), y(.8f))
                    cubicTo(x(.07f), y(.8f), x(.06f), y(.7f), x(.1f), y(.68f))
                    close()
                }
                translate(s * .012f, s * .02f) { drawPath(tread, body.mix(Color.Black, .35f)) }
                drawPath(tread, Brush.verticalGradient(listOf(sole, soleDeep), y(.66f), y(.82f)))
                // upper: heel, collar, tongue, then the slope down to the toe
                val upper = Path().apply {
                    moveTo(x(.11f), y(.7f))
                    cubicTo(x(.07f), y(.56f), x(.09f), y(.4f), x(.17f), y(.34f))
                    cubicTo(x(.23f), y(.3f), x(.28f), y(.37f), x(.33f), y(.41f))
                    cubicTo(x(.39f), y(.45f), x(.43f), y(.37f), x(.49f), y(.33f))
                    cubicTo(x(.56f), y(.31f), x(.6f), y(.42f), x(.68f), y(.5f))
                    cubicTo(x(.76f), y(.56f), x(.9f), y(.56f), x(.93f), y(.68f))
                    cubicTo(x(.94f), y(.71f), x(.92f), y(.72f), x(.9f), y(.72f))
                    lineTo(x(.11f), y(.72f))
                    close()
                }
                drawPath(upper, Brush.radialGradient(listOf(body.mix(Color.White, .38f), body, body.mix(Color.Black, .2f)),
                    Offset(x(.3f), y(.36f)), s * .8f))
                // toe cap and heel tab in a lighter tone
                val toe = Path().apply {
                    moveTo(x(.74f), y(.545f))
                    cubicTo(x(.86f), y(.56f), x(.92f), y(.6f), x(.93f), y(.68f))
                    cubicTo(x(.94f), y(.71f), x(.92f), y(.72f), x(.9f), y(.72f))
                    lineTo(x(.7f), y(.72f))
                    cubicTo(x(.68f), y(.64f), x(.7f), y(.58f), x(.74f), y(.545f))
                    close()
                }
                drawPath(toe, body.mix(Color.White, .55f))
                drawRoundRect(body.mix(Color.White, .55f), Offset(x(.105f), y(.4f)), Size(s * .07f, s * .2f), CornerRadius(s * .035f))
                // a brass flash along the side
                drawPath(Path().apply {
                    moveTo(x(.22f), y(.64f))
                    cubicTo(x(.38f), y(.66f), x(.5f), y(.6f), x(.6f), y(.5f))
                }, Brush.horizontalGradient(listOf(brassDeep, brass, brassLit), x(.22f), x(.6f)), style = Stroke(s * .06f, cap = StrokeCap.Round))
                // laces
                for (i in 0..2) {
                    val k = i / 2f
                    drawLine(sole, Offset(x(.47f + .09f * k), y(.42f + .07f * k)), Offset(x(.56f + .09f * k), y(.37f + .07f * k)),
                        s * .034f, StrokeCap.Round)
                }
                // the shine on the heel
                drawLine(Color.White.copy(alpha = .5f), Offset(x(.2f), y(.4f)), Offset(x(.25f), y(.44f)), s * .03f, StrokeCap.Round)
            }
        }
    }
}
