package com.bunnyos.volume

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.bunnyos.Accent
import com.bunnyos.Candy
import com.bunnyos.Ground
import com.bunnyos.friends.rememberLoudFriend
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

/** Soft shadows under the Friend and the buttons. */
private val ink = Color(0xFF3A2A26)
// the page stands on the system colour; the bubbles, rings and live buttons wear the Friend's candy
private val ground get() = Accent.tints(Ground.colour)
private val candy get() = Accent.tints(Ground.candy)
private val skyTop get() = Color(ground.lit)
private val skyBottom get() = Color(ground.base)
private val hillTop get() = Color(ground.soft)
private val hillBottom get() = Color(ground.glint)
private const val FRIEND_SIDE = 256

/** Seconds that only run while [on], for motion that should rest when the page is away. */
@Composable
private fun seconds(on: Boolean): State<Float> {
    val t = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(on) {
        if (!on) return@LaunchedEffect
        var last = 0L
        while (true) withFrameNanos { now ->
            if (last != 0L) t.floatValue += ((now - last) / 1e9f).coerceAtMost(.05f)
            last = now
        }
    }
    return t
}

/** Goes to 1 and springs back every time the volume is shown, for a bounce. */
@Composable
private fun bounce(): Animatable<Float, *> {
    val bounce = remember { Animatable(0f) }
    val stamp = Volume.shown
    LaunchedEffect(stamp) {
        if (stamp == 0L) return@LaunchedEffect
        bounce.snapTo(1f)
        bounce.animateTo(0f, spring(dampingRatio = .28f, stiffness = 240f))
    }
    return bounce
}

/** How lit each of the five bubbles is; a bubble springs past full as it lights. */
@Composable
private fun bubbleGlow(level: Int): List<State<Float>> = List(VolumeLogic.STEPS) { i ->
    animateFloatAsState(if (i < level) 1f else 0f, spring(dampingRatio = .38f, stiffness = 320f), label = "VolumeBubble")
}

/** One bubble of the meter: a pale dimple that fills with the system colour by [glow]. */
private fun DrawScope.bubble(c: Offset, r: Float, glow: Float, alpha: Float = 1f) {
    val on = glow.coerceIn(0f, 1f)
    // empty, it is a soft dent waiting to be filled
    drawCircle(Color(ground.shade).copy(alpha = .4f * alpha), r, c)
    drawCircle(Color.White.copy(alpha = .55f * alpha), r * .8f, c + Offset(0f, r * .14f))
    if (on <= 0f) return
    val rr = r * (.55f + .45f * glow)
    drawCircle(Color(candy.shade).copy(alpha = on * alpha), rr, c + Offset(0f, r * .1f))
    drawCircle(
        Brush.radialGradient(listOf(Color(candy.lit), Color(candy.base)), c - Offset(rr * .3f, rr * .4f), rr * 1.5f),
        rr, c, alpha = on * alpha,
    )
    drawCircle(Color.White.copy(alpha = .7f * on * alpha), rr * .2f, c - Offset(rr * .34f, rr * .4f))
}

/** The Friend at [level], standing with its feet at [feet], [side] tall; louder steps hop, the quietest sways. */
private fun DrawScope.friend(picture: ImageBitmap?, level: Int, feet: Offset, side: Float, t: Float, bounce: Float, hops: Boolean = true) {
    if (picture == null) return
    val hop = if (!hops) 0f else when (level) {
        5 -> abs(sin(t * 6.2f)) * .06f
        4 -> abs(sin(t * 4.4f)) * .025f
        else -> 0f
    }
    val sway = if (level == 1) sin(t * 1.5f) * 2.2f else 0f
    val breath = 1f + sin(t * 2.3f) * .008f
    drawOval(ink.copy(alpha = .13f * (1f - hop * 5f)), feet - Offset(side * .2f, side * .025f), Size(side * .4f, side * .07f))
    withTransform({
        translate(0f, -hop * side)
        rotate(sway, feet)
        scale(1f - .07f * bounce, (1f + .11f * bounce) * breath, feet)
    }) {
        // the picture has a little air under the feet
        val top = feet.y - side * .935f
        drawImage(
            picture, dstOffset = IntOffset((feet.x - side / 2f).roundToInt(), top.roundToInt()),
            dstSize = IntSize(side.roundToInt(), side.roundToInt()),
        )
    }
}

/** Rings of sound spreading from [c]: wider, bolder and quicker the louder it is. */
private fun DrawScope.soundRings(c: Offset, s: Float, level: Int, t: Float) {
    val reach = .03f + .04f * level
    val speed = .22f + .1f * level
    for (k in 0 until 3) {
        val phase = (t * speed + k / 3f) % 1f
        drawCircle(
            Color(candy.base).copy(alpha = (1f - phase) * (.22f + .06f * level)), s * (.21f + reach * phase), c,
            style = Stroke(s * (.01f + .003f * level)),
        )
    }
}

/** The small friendly pop-up: the Friend peeking over a hill of bubbles for [Volume.SHOW_MS] after every change, then gone. */
@Composable
fun VolumeIndicator() {
    val stamp = Volume.shown
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(stamp) {
        if (stamp == 0L) return@LaunchedEffect
        visible = true; delay(Volume.SHOW_MS); visible = false
    }
    val show by animateFloatAsState(
        if (visible) 1f else 0f, if (visible) spring(dampingRatio = .5f, stiffness = 420f) else tween(200), label = "VolumeShow",
    )
    // drawn ahead of time, so the Friend is there the first time the pop-up is
    val level = Volume.level
    val picture = rememberLoudFriend(level, FRIEND_SIDE)
    if (show <= .01f || Volume.onPage) return
    val glow = bubbleGlow(level)
    val bounce = bounce()
    val t by seconds(true)
    Canvas(Modifier.fillMaxSize().semantics { contentDescription = "Volume" }) {
        val s = size.minDimension
        val c = center
        val alpha = show.coerceIn(0f, 1f)
        // small, so the page stays in sight around it; it never takes a touch
        val r = s * .2f * (.7f + .3f * show)
        val u = r / .3f
        drawCircle(Brush.radialGradient(listOf(ink.copy(alpha = .3f * alpha), Color.Transparent), c + Offset(0f, r * .06f), r * 1.14f), r * 1.14f, c + Offset(0f, r * .06f))
        val disc = Path().apply { addOval(androidx.compose.ui.geometry.Rect(c - Offset(r, r), Size(r * 2f, r * 2f))) }
        clipPath(disc) {
            drawRect(Brush.verticalGradient(listOf(skyTop, skyBottom), c.y - r, c.y + r), alpha = alpha)
            soundRings(c - Offset(0f, u * .08f), u * .62f, level, t)
            drawIntoCanvas { it.saveLayer(androidx.compose.ui.geometry.Rect(Offset.Zero, size), androidx.compose.ui.graphics.Paint().apply { this.alpha = alpha }) }
            friend(picture, level, c + Offset(0f, u * .37f), u * .7f, t, bounce.value * .6f, hops = false)
            drawIntoCanvas { it.restore() }
            // the hill it peeks over, holding the bubbles
            val crest = c.y + u * .115f
            drawCircle(Brush.verticalGradient(listOf(hillTop, hillBottom), crest, c.y + r * 1.05f), u * .8f, Offset(c.x, crest + u * .8f), alpha = alpha)
            drawCircle(Color(ground.shade).copy(alpha = .5f * alpha), u * .8f, Offset(c.x, crest + u * .8f), style = Stroke(u * .008f))
        }
        drawCircle(Color.White.copy(alpha = alpha), r, c, style = Stroke(u * .014f))
        var x = c.x - u * .176f
        for (i in 0 until VolumeLogic.STEPS) {
            val br = u * (.022f + .0045f * i)
            x += br
            bubble(Offset(x, c.y + u * .2f - br * .35f), br, glow[i].value, alpha)
            x += br + u * .012f
        }
    }
}

@Composable
private fun RoundButton(label: String, enabled: Boolean, plus: Boolean, modifier: Modifier, radius: Float, onClick: () -> Unit) {
    val touch = remember { MutableInteractionSource() }
    val down by touch.collectIsPressedAsState()
    val press by animateFloatAsState(if (down) 1f else 0f, spring(dampingRatio = .45f, stiffness = 600f), label = "VolumePress")
    val live by animateFloatAsState(if (enabled) 1f else 0f, label = "VolumeLive")
    Canvas(
        modifier.semantics { contentDescription = label }
            .clickable(touch, null, enabled = enabled, role = Role.Button, onClick = onClick)
    ) {
        val r = size.minDimension * radius * (1f - .1f * press)
        val sink = r * .1f * (1f - press)
        val shadow = center + Offset(0f, r * .2f)
        drawCircle(Brush.radialGradient(listOf(ink.copy(alpha = .28f), Color.Transparent), shadow, r * 1.25f), r * 1.25f, shadow)
        // a resting button is pale and flat, so the one that still works stands out
        drawCircle(Color(ground.shade), r, center + Offset(0f, sink))
        drawCircle(Color(ground.lit), r, center)
        if (live > 0f) {
            drawCircle(Color(candy.shade), r, center + Offset(0f, sink), alpha = live)
            drawCircle(Brush.radialGradient(listOf(Color(candy.lit), Color(candy.base)), center - Offset(r * .3f, r * .45f), r * 1.5f), r, center, alpha = live)
            drawArc(
                Color.White.copy(alpha = .38f * live), 205f, 70f, false, center - Offset(r * .72f, r * .72f), Size(r * 1.44f, r * 1.44f),
                style = Stroke(r * .11f, cap = StrokeCap.Round),
            )
        }
        val on = if (enabled) Color(Candy.ink(Ground.candy)) else Ground.inkColor.copy(alpha = .35f)
        val a = r * .4f; val w = r * .24f
        drawLine(on, center - Offset(a, 0f), center + Offset(a, 0f), w, StrokeCap.Round)
        if (plus) drawLine(on, center - Offset(0f, a), center + Offset(0f, a), w, StrokeCap.Round)
    }
}

/**
 * The Friend in headphones between a big quieter and a big louder, over a smile of five bubbles
 * that fill as it gets louder. The Friend hushes at the bottom step and cheers at the top one,
 * and each change plays a little note at the new volume. The crown works here too.
 */
@Composable
fun VolumePage(active: Boolean) {
    val level = Volume.level
    DisposableEffect(active) { Volume.onPage = active; onDispose { Volume.onPage = false } }
    val context = LocalContext.current
    val title = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = runCatching {
                Typeface.Builder(context.assets, "fonts/Fredoka.ttf").setFontVariationSettings("'wght' 700, 'wdth' 100").build()
            }.getOrDefault(Typeface.DEFAULT_BOLD)
        }
    }
    val picture = rememberLoudFriend(level, FRIEND_SIDE)
    val glow = bubbleGlow(level)
    val bounce = bounce()
    val t by seconds(active)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val s = if (maxWidth < maxHeight) maxWidth else maxHeight
        val left = (maxWidth - s) / 2; val top = (maxHeight - s) / 2
        Canvas(Modifier.fillMaxSize().semantics { contentDescription = "Volume" }) {
            val d = size.minDimension
            val o = Offset((size.width - d) / 2f, (size.height - d) / 2f)
            fun at(x: Float, y: Float) = o + Offset(d * x, d * y)
            drawRect(Brush.verticalGradient(listOf(skyTop, skyBottom)))
            drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = .3f), Color.Transparent), at(.5f, .5f), d * .42f), d * .42f, at(.5f, .5f))
            soundRings(at(.5f, .47f), d, level, t)
            // a soft hill in the system colour's palest wash, for the Friend to stand on
            drawCircle(Brush.verticalGradient(listOf(hillTop, hillBottom), o.y + d * .68f, o.y + d * 1.02f), d * 1.1f, at(.5f, 1.78f))
            drawCircle(Color(ground.shade).copy(alpha = .5f), d * 1.1f, at(.5f, 1.78f), style = Stroke(d * .006f))
            friend(picture, level, at(.5f, .715f), d * .5f, t, bounce.value)
            for (i in 0 until VolumeLogic.STEPS) {
                val (x, y, r) = VolumeLayout.bubble(i)
                // at the top step the whole row dances
                val dance = if (level == VolumeLogic.STEPS) 1f + .06f * sin(t * 6.2f - i * .9f) else 1f
                bubble(at(x, y), d * r * dance, glow[i].value)
            }
            drawIntoCanvas {
                title.textSize = d * .108f
                val x = o.x + d * .5f; val y = o.y + d * .205f
                // the title is in the colour's ink, with a soft drop away from it
                title.color = if (Ground.dark) 0xFF000000.toInt() else android.graphics.Color.WHITE; title.alpha = if (Ground.dark) 70 else 150
                it.nativeCanvas.drawText("Volume", x + d * .003f, y + d * .007f, title)
                title.color = Ground.ink; title.alpha = 255
                it.nativeCanvas.drawText("Volume", x, y, title)
            }
        }
        // a tap on the Friend hears the step again
        Box(
            Modifier.offset(left + s * .34f, top + s * .26f).size(s * .32f, s * .46f)
                .clickable(remember { MutableInteractionSource() }, null) { Volume.sample() }
        )
        // each button answers a touch well beyond its own circle
        val w = s * .3f; val h = s * .4f
        val radius = VolumeLayout.BUTTON_R / .3f
        RoundButton(
            "Quieter", level > VolumeLogic.MIN_LEVEL, plus = false, radius = radius,
            modifier = Modifier.offset(left + s * VolumeLayout.QUIETER_X - w / 2, top + s * VolumeLayout.BUTTON_Y - h / 2).size(w, h),
        ) { Volume.step(-1, test = true) }
        RoundButton(
            "Louder", level < VolumeLogic.STEPS, plus = true, radius = radius,
            modifier = Modifier.offset(left + s * VolumeLayout.LOUDER_X - w / 2, top + s * VolumeLayout.BUTTON_Y - h / 2).size(w, h),
        ) { Volume.step(1, test = true) }
    }
}
