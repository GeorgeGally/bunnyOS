package com.bunnyos.ootd

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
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
import kotlinx.coroutines.launch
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

    // her answer to a tap: a hop, a giggle (a quick wobble) or a twirl (the turntable swings round and back)
    val hop = remember { Animatable(0f) }
    val wobble = remember { Animatable(0f) }
    var twirls by remember { mutableIntStateOf(0) }
    var hops by remember { mutableIntStateOf(0) }
    var giggles by remember { mutableIntStateOf(0) }
    LaunchedEffect(hops) { if (hops > 0) { hop.animateTo(1f, tween(140)); hop.animateTo(0f, spring(dampingRatio = .4f, stiffness = 500f)) } }
    LaunchedEffect(giggles) {
        if (giggles == 0) return@LaunchedEffect
        for (t in listOf(1f, -1f, .6f, -.4f)) wobble.animateTo(t, tween(70))
        wobble.animateTo(0f, tween(90))
    }
    // the main screen's moves, one per tap, in turn: a twirl, a big jump, a wiggle, a sway and a bounce
    val lean = remember { Animatable(0f) }
    val squash = remember { Animatable(0f) }
    var moves by remember { mutableIntStateOf(0) }
    LaunchedEffect(moves) {
        if (moves == 0) return@LaunchedEffect
        when ((moves - 1) % MOVES) {
            0 -> twirls++
            1 -> {
                // crouch, spring up high, land with a little squash
                squash.animateTo(1f, tween(110))
                launch { squash.animateTo(-.6f, tween(160)); squash.animateTo(0f, tween(220)) }
                hop.animateTo(2.6f, tween(260, easing = FastOutSlowInEasing))
                hop.animateTo(0f, tween(280))
                squash.animateTo(.7f, tween(80)); squash.animateTo(0f, spring(dampingRatio = .35f, stiffness = 600f))
            }
            2 -> giggles++
            3 -> for (t in listOf(8f, -8f, 6f, -4f, 0f)) lean.animateTo(t, tween(260))
            else -> repeat(2) {
                hop.animateTo(1.1f, tween(130)); hop.animateTo(0f, tween(150))
                lean.animateTo(if (it == 0) 5f else -5f, tween(90))
            }.also { lean.animateTo(0f, tween(140)) }
        }
    }
    LaunchedEffect(twirls) {
        if (twirls == 0 || !ready) return@LaunchedEffect
        turn.animateTo(-20f, tween(260))
        turn.animateTo(20f, tween(420))
        turn.animateTo(REST_ANGLE.toFloat(), tween(300))
    }
    val zoom by androidx.compose.animation.core.animateFloatAsState(if (st.zoomed) 1f else 0f, tween(380, easing = FastOutSlowInEasing), label = "zoom")
    // 0: all of her, big, with one button under her; 1: changing, where she stands a little smaller above the pieces
    val edit by androidx.compose.animation.core.animateFloatAsState(if (st.changing) 1f else 0f, tween(320, easing = FastOutSlowInEasing), label = "edit")

    BoxWithConstraints(Modifier.fillMaxSize().background(Pal.stage)) {
        val s = minOf(maxWidth, maxHeight)
        val tall = VIEW_FIGURE + (EDIT_FIGURE - VIEW_FIGURE) * edit
        val top = VIEW_TOP + (EDIT_TOP - VIEW_TOP) * edit
        val figH = s * tall
        val figW = figH * st.m.canvasW / st.m.canvasH
        Box(Modifier.fillMaxSize().drawWithCache {
            // the gradients are built once per size, not on every draw
            val d = size.minDimension
            // the system colour, a little lighter where the light falls and deeper at the rim
            val ground = Pal.stage
            val wash = Brush.radialGradient(
                listOf(androidx.compose.ui.graphics.lerp(ground, Color.White, .22f), ground, androidx.compose.ui.graphics.lerp(ground, Color.Black, .14f)),
                Offset(d * .32f, d * .43f), radius = d * .77f,
            )
            val foot = Offset(d * .51f, d * (top + tall * .985f))
            val under = Brush.radialGradient(listOf(Color(0x67573C38), Color.Transparent), foot, d * .209f * tall)
            val soles = listOf(-1, 1).map { side ->
                val p = foot + Offset(side * .063f * tall * d, -.004f * d)
                p to Brush.radialGradient(listOf(Color(0x88452B28), Color.Transparent), p, d * .088f * tall)
            }
            onDrawBehind {
                drawRect(wash)
                // her shadow on the floor, gone while her head is close up
                val seen = 1f - zoom
                if (seen > 0f) {
                    scale(1f, .13f, pivot = foot) { drawCircle(under, d * .209f * tall, foot, alpha = seen) }
                    for ((p, shoe) in soles) scale(1f, .18f, pivot = p) { drawCircle(shoe, d * .088f * tall, p, alpha = seen) }
                }
            }
        })

        Box(
            Modifier.align(Alignment.TopCenter).offset(y = s * top).size(figW, figH)
                .graphicsLayer {
                    // changing something on her head brings her head closer, still clear of every control
                    val k = 1f + (HEAD_ZOOM - 1f) * zoom
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(.5f, HEAD_Y)
                    translationY = zoom * (HEAD_AT - top - tall * HEAD_Y) * s.toPx() - hop.value * s.toPx() * .045f
                    rotationZ = wobble.value * 4f + lean.value
                    // squashed down (positive) or stretched up (negative), from her feet
                    scaleY = k * (1f - squash.value * .08f)
                    scaleX = k * (1f + squash.value * .05f)
                }
                .pointerInput(Unit) {
                    detectTapGestures { at ->
                        val kind = BodyMap.kindAt(at.x / size.width * st.m.canvasW, at.y / size.height * st.m.canvasH, "dress" in st.outfit.worn)
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        // the captain: "when u click on the OOTD character she should change pose"
                        if (!st.changing) moves++
                        else when (BodyMap.reaction(kind)) {
                            Reaction.HOP -> hops++
                            Reaction.GIGGLE -> giggles++
                            Reaction.TWIRL -> twirls++
                        }
                        // on the main screen she only reacts; in changing, the part tapped is the one to change
                        if (kind != null) st.touched(kind)
                    }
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
                            // a swipe to the right never ends here: the page takes it as the way out, and swipes up and
                            // down are the page scrolling to the changing and back (see DressUp)
                            if (st.changing && abs(dx) > abs(dy) && dx < -t) st.category(1)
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

        fun at(spot: StageSpot) = Modifier.align(Alignment.Center).offset(s * spot.x, s * spot.y)
        val btn = s * STAGE_BUTTON
        if (!st.changing) {
            // the captain: "ootd -> see character. no need for settings. scroll down see settings." Nothing but her: a
            // small chevron under her feet bobs to say there is more below, and a swipe up (or the crown) scrolls to it
            ScrollHint(s, at(StageSpot.HINT)) { st.startChanging() }
        } else Box(Modifier.fillMaxSize().graphicsLayer {
            // the changing rises from below as if the page scrolled down to it
            translationY = (1f - edit) * s.toPx() * .3f
            alpha = edit
        }) {
            // close up, her body runs down behind the pieces: the system colour rises from the bottom so they stand on it
            if (zoom > 0f) Box(
                Modifier.align(Alignment.BottomCenter).size(s, s * .3f).graphicsLayer { alpha = zoom }
                    .background(Brush.verticalGradient(listOf(Pal.stage.copy(alpha = 0f), Pal.stage.copy(alpha = .9f), Pal.stage))),
            )
            // the pieces of the kind being changed, under her feet, never over her
            ItemStrip(st, s)
            // four small buttons beside her, two a side, clear of her and of the screen's edge strip
            IconButton("left", btn, "done", at(StageSpot.BACK), faceScale = .66f, hit = s * SIDE_HIT) { st.back() }
            IconButton("closet", btn, "closet", at(StageSpot.CLOSET), faceScale = .725f, hit = s * SIDE_HIT) { st.go(Screen.Closet) }
            RoundButton(btn, "colours", at(StageSpot.COLOURS), faceScale = .8f, hit = s * SIDE_HIT, onClick = {
                if (st.colourable()) st.go(Screen.Colours)
            }) { d ->
                val c = Offset(d / 2f, d / 2f)
                listOf(Color(0xFFFF5C8A), Color(0xFFFFC24B), Color(0xFF4FA7FF)).forEachIndexed { i, colour ->
                    val a = Math.toRadians(-90.0 + i * 120.0)
                    drawCircle(colour, d * .17f, c + Offset((d * .17f * cos(a)).toFloat(), (d * .17f * sin(a)).toFloat()))
                }
            }
            IconButton("camera", btn, "save outfit of the day", at(StageSpot.CAMERA), Pal.ok, Color.White, .76f, hit = s * SIDE_HIT) {
                view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                shutter.click()
                st.save()
            }
            // the kind being changed, by name, over her head, or for a moment after a locked piece is tapped, what it needs
            var need by remember { mutableStateOf<com.bunnyos.steps.Reward?>(null) }
            LaunchedEffect(st.noticeSeq) {
                need = st.notice
                if (need != null) { kotlinx.coroutines.delay(2200); need = null }
            }
            val title = need?.need() ?: kindName(st.cat.id)
            Box(Modifier.align(Alignment.TopCenter).offset(y = s * .005f)) { Label(title, family, if (title.length > 12) 11 else 14, Pal.stageInk) }
        }
        Cue(st, s)
        Flash(st)
        Burst(st, s, family)
    }
}

/** A small chevron that bobs up now and then: more below, a swipe up away. A tap on it scrolls there too. */
@Composable
private fun ScrollHint(s: androidx.compose.ui.unit.Dp, modifier: Modifier, onClick: () -> Unit) {
    val bob = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(1200)
        while (true) {
            repeat(2) { bob.animateTo(1f, tween(220, easing = FastOutSlowInEasing)); bob.animateTo(0f, tween(260)) }
            kotlinx.coroutines.delay(2600)
        }
    }
    val view = LocalView.current
    Box(
        modifier.size(s * HINT_HIT).pointerInput(Unit) {
            detectTapGestures { view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); onClick() }
        },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(s * HINT_SIZE).graphicsLayer { translationY = -bob.value * size.height * .35f }) {
            val w = size.width
            val path = androidx.compose.ui.graphics.Path().apply {
                moveTo(w * .14f, w * .66f); lineTo(w * .5f, w * .3f); lineTo(w * .86f, w * .66f)
            }
            drawPath(path, Pal.stageInk.copy(alpha = .7f), style = Stroke(w * .15f, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
        }
    }
}

/**
 * Where the stage's buttons stand, in dial widths from the middle. On the main screen only a small chevron stands
 * under her feet ([HINT]); in changing, four small ones stand beside her, two a side ([BACK] and [CLOSET] on the left, [COLOURS]
 * and [CAMERA] on the right), clear of her, of the strip of pieces under her and of Wear's edge strip.
 */
internal enum class StageSpot(val x: Float, val y: Float) {
    HINT(0f, .43f),
    BACK(side(-68f).first, side(-68f).second),
    CLOSET(side(-104f).first, side(-104f).second),
    COLOURS(side(68f).first, side(68f).second),
    CAMERA(side(104f).first, side(104f).second),
}

private fun side(deg: Float): Pair<Float, Float> {
    val a = Math.toRadians(deg.toDouble())
    return (SIDE_RING * sin(a)).toFloat() to (-SIDE_RING * cos(a)).toFloat()
}

/** How far the side buttons stand from the middle, in dial widths. */
internal const val SIDE_RING = .34f
/** The drawn size of a side button and the circle it answers to, in dial widths: half the gap to its neighbour. */
internal const val STAGE_BUTTON = .135f
internal const val SIDE_HIT = .19f
/** The chevron under her: drawn size and the square it answers to, which stops short of her shoes. */
internal const val HINT_SIZE = .07f
internal const val HINT_HIT = .12f
/**
 * Her height and how far down she stands: big and in the middle of the round screen on the main screen, a little
 * smaller in changing to leave room for the name over her head and the pieces under her feet.
 */
internal const val VIEW_FIGURE = .74f
internal const val VIEW_TOP = .075f
internal const val EDIT_FIGURE = .58f
internal const val EDIT_TOP = .1f
/** Her head's middle, as a share of the figure's height, how close a head kind brings it, and where it then sits on the dial. */
internal const val HEAD_Y = .22f
/** How many moves a tap on her goes round on the main screen. */
private const val MOVES = 5
internal const val HEAD_ZOOM = 1.45f
internal const val HEAD_AT = .37f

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

/** What each kind is called over her head: plain words a child knows. */
internal fun kindName(id: String): String = when (id) {
    "hair" -> "Hair"
    "face" -> "Face"
    "tops" -> "Shirts"
    "bottoms" -> "Skirts"
    "socks" -> "Socks"
    "shoes" -> "Shoes"
    "glasses" -> "Glasses"
    "head" -> "Hats"
    "ears" -> "Earrings"
    "bag" -> "Bags"
    else -> id.replaceFirstChar { it.uppercase() }
}
