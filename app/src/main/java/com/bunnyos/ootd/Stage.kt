package com.bunnyos.ootd

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** A small turntable with full-size touch targets around the outside of the dial. */
@Composable
fun StageScreen(st: DressUpState, family: androidx.compose.ui.text.font.FontFamily, active: Boolean) {
    val view = LocalView.current
    val shutter = remember { Shutter() }
    DisposableEffect(Unit) { onDispose { shutter.release() } }
    val turn = remember { Animatable(REST_ANGLE.toFloat()) }
    var drag by remember { mutableStateOf<Float?>(null) }
    var released by remember { mutableIntStateOf(0) }
    val ready = st.poses.isNotEmpty()
    LaunchedEffect(ready, released, active) {
        if (!ready || !active) return@LaunchedEffect
        if (drag != null) {
            turn.snapTo(drag!!)
            drag = null
        } else {
            turn.animateTo(-15f, tween(390))
        }
        turn.animateTo(REST_ANGLE.toFloat(), tween(360))
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Pal.stage)) {
        val s = minOf(maxWidth, maxHeight)
        val btn = s * .204f
        val figH = s * .931f
        val figW = figH * st.m.canvasW / st.m.canvasH
        Box(Modifier.fillMaxSize().drawWithCache {
            // the gradients are built once per size, not on every draw
            val d = size.minDimension
            val wash = Brush.radialGradient(
                listOf(Color(0xFFFFFCF7), Color(0xFFF6EFE9), Color(0xFFE0D5D3)),
                Offset(d * .32f, d * .43f), radius = d * .77f,
            )
            val foot = Offset(d * .51f, d * .952f)
            val under = Brush.radialGradient(listOf(Color(0x67573C38), Color.Transparent), foot, d * .209f)
            val soles = listOf(-1, 1).map { side ->
                val p = foot + Offset(side * .063f * d, -.004f * d)
                p to Brush.radialGradient(listOf(Color(0x88452B28), Color.Transparent), p, d * .088f)
            }
            onDrawBehind {
                drawRect(wash)
                scale(1f, .13f, pivot = foot) { drawCircle(under, d * .209f, foot) }
                for ((p, shoe) in soles) scale(1f, .18f, pivot = p) { drawCircle(shoe, d * .088f, p) }
            }
        })

        Box(
            Modifier.align(Alignment.TopCenter).offset(y = s * .028f).size(figW, figH)
                .pointerInput(Unit) {
                    detectTapGestures { if (st.colourable()) st.go(Screen.Colours) }
                }
                .pointerInput(Unit) {
                    var dx = 0f
                    var dy = 0f
                    var start = 0f
                    detectDragGestures(
                        onDragStart = {
                            dx = 0f
                            dy = 0f
                            start = turn.value
                        },
                        onDragCancel = { drag = null },
                        onDragEnd = {
                            val t = SWIPE.toPx()
                            // a swipe to the right never ends here: the page takes it as the way out
                            if (abs(dx) > abs(dy)) { if (dx < -t) st.category(1) }
                            else if (abs(dy) > t) st.step(if (dy < 0) 1 else -1)
                            if (drag != null) released++
                        },
                    ) { _, d ->
                        dx += d.x
                        dy += d.y
                        if (abs(dx) > abs(dy) && st.poses.isNotEmpty()) {
                            drag = (start + 40f * dx / 57.dp.toPx()).coerceIn(-20f, 20f)
                        }
                    }
                },
        ) {
            Pose(st) { drag ?: turn.value }
        }

        fun at(x: Float, y: Float) = Modifier.align(Alignment.Center).offset(s * x, s * y)
        IconButton(st.cat.icon, btn, st.cat.id, at(-.354f, -.18f), Pal.ink, Color.White, .725f) {
            st.category(1)
        }
        IconButton("closet", btn, "closet", at(.354f, -.18f), faceScale = .725f) { st.go(Screen.Closet) }
        IconButton("left", btn, "previous", at(-.39f, .025f), faceScale = .66f) { st.step(-1) }
        IconButton("right", btn, "next", at(.39f, .025f), faceScale = .66f) { st.step(1) }
        if (st.colourable()) {
            val current = when (st.cat.id) {
                "hair" -> st.outfit.hairColour
                "face" -> st.m.skins[st.outfit.skin.coerceIn(st.m.skins.indices)]
                else -> st.activeWorn?.main
            }
            RoundButton(btn, "colours", at(-.288f, .268f), faceScale = .725f,
                onClick = { st.go(Screen.Colours) }) { diameter ->
                val dyes = listOf(current ?: st.outfit.hairColour, st.m.swatches[5], st.m.swatches[2])
                dyes.forEachIndexed { i, dye ->
                    val a = i * 2 * Math.PI / 3 - Math.PI / 2
                    val c = center + Offset(cos(a).toFloat(), sin(a).toFloat()) * (diameter * .155f)
                    drawCircle(Color(dye), diameter * .173f, c)
                    drawCircle(Pal.ink.copy(alpha = .12f), diameter * .173f, c, style = Stroke(1f))
                }
            }
        }
        IconButton("camera", btn, "save outfit of the day", at(.288f, .268f), Pal.ok, Color.White, .76f) {
            view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
            shutter.click()
            st.save()
        }
        Cue(st, s)
        Flash(st)
        Burst(st, s, family)
    }
}

/** The figure at the turntable angle; reading the angle here keeps a turn from recomposing the stage. */
@Composable
private fun Pose(st: DressUpState, angle: () -> Float) {
    val frame by remember { derivedStateOf { st.m.angles.minBy { abs(angle() - it) } } }
    (st.poses[frame] ?: st.image)?.let {
        Image(it, st.outfit.name, Modifier.fillMaxSize(), contentScale = ContentScale.Fit,
            filterQuality = FilterQuality.Medium)
    }
}

/** A big "nothing" mark that fades out when a step lands on no item. */
@Composable
private fun Cue(st: DressUpState, s: androidx.compose.ui.unit.Dp) {
    val a = remember { Animatable(0f) }
    LaunchedEffect(st.flash) {
        a.snapTo(0f)
        if (st.flash > 0 && st.flashKind == 2) {
            a.snapTo(1f)
            a.animateTo(0f, tween(700, 150))
        }
    }
    if (a.value > 0f) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(s * 0.22f).graphicsLayer { alpha = a.value * 0.55f; scaleX = 0.8f + 0.2f * a.value; scaleY = scaleX }) {
                icon("none", Pal.ink, size.minDimension)
            }
        }
    }
}

/** The camera's flash: one short white blink over the stage. */
@Composable
private fun Flash(st: DressUpState) {
    val a = remember { Animatable(0f) }
    LaunchedEffect(st.flash) {
        a.snapTo(0f)
        if (st.flash > 0 && st.flashKind == 3) {
            a.snapTo(.85f)
            a.animateTo(0f, tween(260))
        }
    }
    Canvas(Modifier.fillMaxSize()) { if (a.value > 0f) drawRect(Color.White, alpha = a.value) }
}

/** Confetti ring when the outfit is saved. */
@Composable
private fun Burst(st: DressUpState, s: androidx.compose.ui.unit.Dp, family: androidx.compose.ui.text.font.FontFamily) {
    val t = remember { Animatable(1f) }
    LaunchedEffect(st.flash) {
        t.snapTo(1f)
        if (st.flash > 0 && st.flashKind == 3) {
            t.snapTo(0f)
            t.animateTo(1f, tween(900, easing = FastOutSlowInEasing))
        }
    }
    if (t.value < 1f) {
        // her name pops up over the stage for a moment: that is Pim's look for today, kept
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = (1f - ((t.value - 0.55f) / 0.45f).coerceIn(0f, 1f)) }, contentAlignment = Alignment.Center) {
            Box(Modifier.graphicsLayer { val k = 0.7f + 0.3f * minOf(1f, t.value * 4f); scaleX = k; scaleY = k }) {
                Label(st.outfit.name, family, 40)
            }
        }
        Canvas(Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2, size.height * 0.5f)
            val r = size.minDimension * (0.12f + 0.4f * t.value)
            val colours = listOf(Color(0xFFF3D36B), Color(0xFFEE8FA7), Color(0xFF8EC5E8), Color(0xFFB7A1DB), Color(0xFFA9C9A0), Color(0xFFF2A98B))
            for (i in 0 until 18) {
                val a = i * 2 * Math.PI / 18 + t.value * 0.6
                val p = c + Offset((r * cos(a)).toFloat(), (r * sin(a)).toFloat())
                val alpha = (1f - t.value).coerceIn(0f, 1f)
                val size0 = size.minDimension * (0.028f + 0.012f * (i % 3))
                drawCircle(colours[i % colours.size].copy(alpha = alpha), size0 * (1f - 0.4f * t.value), p)
            }
        }
    }
}
