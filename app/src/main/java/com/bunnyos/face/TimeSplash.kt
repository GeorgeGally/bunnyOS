package com.bunnyos.face

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.hypot

/**
 * The opening of the timer and the stopwatch: the cream dial with the starting time in big
 * accent numerals, the app's name beneath, and one round start button with space above it.
 *
 * It arrives with the page (the dial opens, the numerals and the button spring up) and stays
 * until it is touched. The button starts the clock and leaves; a tap anywhere else only leaves,
 * uncovering the app.
 *
 * @param shown the opening has not been dismissed yet
 * @param active the page is settled and visible; the entrance plays when this turns true
 * @param ring how full the ring round the bezel is: a whole ring for the timer, an empty track for the stopwatch
 */
@Composable
fun TimeSplash(
    name: String, numerals: String, ring: Float, shown: Boolean, active: Boolean,
    onOpen: (start: Boolean) -> Unit,
) {
    val dial = remember { ClockDial() }
    val disc = remember { Animatable(0f) }
    val parts = remember { List(3) { Animatable(0f) } }
    val press = remember { Animatable(0f) }
    val open by rememberUpdatedState(onOpen)

    LaunchedEffect(shown, active) {
        when {
            shown && active -> {
                launch { disc.animateTo(1f, tween(240)) }
                parts.forEachIndexed { i, part ->
                    launch { kotlinx.coroutines.delay(90L + 90L * i); part.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 260f)) }
                }
            }
            shown -> { parts.forEach { it.snapTo(0f) }; disc.snapTo(0f) }
            !active -> { parts.forEach { it.snapTo(0f) }; disc.snapTo(0f) }
            else -> {
                parts.forEachIndexed { i, part -> launch { kotlinx.coroutines.delay(40L * i); part.animateTo(0f, tween(170)) } }
                kotlinx.coroutines.delay(150L)
                disc.animateTo(0f, tween(280))
            }
        }
    }
    if (!shown && disc.value == 0f) return

    val ink = Color(ClockPalette.INK)
    Canvas(
        Modifier
            .fillMaxSize()
            .then(
                if (!shown) Modifier else Modifier
                    .pointerInput(Unit) {
                        detectTapGestures { pos ->
                            val r = size.width / 2f
                            val hit = hypot(pos.x - r, pos.y - (r + r * ClockScene.SPLASH_BTN_Y)) <= r * ClockScene.SPLASH_BTN_R * 1.35f
                            open(hit)
                        }
                    }
                    .semantics {
                        contentDescription = "Start $name"
                        role = Role.Button
                        onClick { open(true); true }
                    }
            )
    ) {
        val radius = size.maxDimension * 0.72f * disc.value
        val r = size.minDimension / 2f
        clipPath(Path().apply { addOval(Rect(center, radius)) }) {
            drawIntoCanvas { c ->
                val canvas = c.nativeCanvas
                val a = parts[0].value
                dial.drawDial(canvas, size.minDimension, 0f, 0f)
                dial.drawRing(canvas, size.minDimension, ring, a, 0f)
                // numerals: big, springing up from slightly below
                val e = parts[0].value
                canvas.save()
                canvas.translate(0f, (1f - e) * r * 0.12f)
                dial.drawPuffyText(canvas, size.minDimension, numerals, r, r - r * 0.27f, 0.8f, a, 1f, orange = true)
                canvas.restore()
                // the start button: pops with its own spring
                val b = parts[2].value
                val bx = r; val by = r + r * ClockScene.SPLASH_BTN_Y
                val br = r * ClockScene.SPLASH_BTN_R
                canvas.save()
                canvas.scale(0.4f + 0.6f * b, 0.4f + 0.6f * b, bx, by)
                dial.drawButton(canvas, size.minDimension, bx, by, br, true, ClockDial.ICON_PLAY, b)
                canvas.restore()
            }
        }
    }
    // the name sits under the numerals as a title, in the dial's ink
    BoxWithConstraints(Modifier.fillMaxSize()) {
        BasicText(
            name,
            Modifier
                .align(Alignment.Center)
                .graphicsLayer {
                    val v = parts[1].value
                    alpha = v.coerceIn(0f, 1f)
                    translationY = size.height * 0.1f + (1f - v) * 20.dp.toPx()
                },
            style = TextStyle(color = ink, fontSize = 20.sp, fontWeight = FontWeight.Bold),
        )
    }
}
