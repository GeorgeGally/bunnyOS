package com.bunnyos.occasions

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.bunnyos.Accent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalTime
import kotlin.math.roundToInt

private const val SETTLE_MS = 2600
private const val SPLASH_MS = 1800L
private const val BURST_MS = 2000

/** Silent ringer or Do Not Disturb: the day is still shown, but nothing plays and she does not speak up. */
internal fun quiet(context: Context): Boolean {
    val filter = context.getSystemService(android.app.NotificationManager::class.java).currentInterruptionFilter
    return filter > android.app.NotificationManager.INTERRUPTION_FILTER_ALL ||
        context.getSystemService(android.media.AudioManager::class.java).ringerMode != android.media.AudioManager.RINGER_MODE_NORMAL
}

/**
 * How far the decoration has settled, 0..1. It runs once each time the page comes to the front and then rests at 1, so a
 * still page draws nothing new.
 */
@Composable
internal fun rememberSettle(live: Boolean, moment: Moment?, eggs: EggHunt.State): State<Float> {
    val settle = remember { Animatable(1f) }
    LaunchedEffect(live, moment?.occasion, eggs.on) {
        if (live && (moment != null || eggs.on)) {
            settle.snapTo(0f)
            settle.animateTo(1f, tween(SETTLE_MS, easing = LinearEasing))
        } else settle.snapTo(1f)
    }
    return settle.asState()
}

/**
 * Everything of a special day that happens in front of the Friend: the once-a-day splash and tune, her greeting, the
 * surprise that flies out of her hat, and New Year's last ten seconds.
 *
 * @param say speaks a line in her own voice
 * @param name what the parent lets her call the child, or null; read off the main thread
 * @param show puts a short line in her bubble
 */
@Composable
internal fun OccasionFront(live: Boolean, say: (String) -> Unit, name: () -> String?, show: (String) -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext
    val view = LocalView.current
    val moment = OccasionWorld.moment
    var splash by remember { mutableStateOf<Moment?>(null) }
    var skipped by remember { mutableStateOf(false) }
    var bursts by remember { mutableIntStateOf(0) }
    val burst = remember { Animatable(1f) }
    val fade = remember { Animatable(0f) }

    // the day itself may have turned over, or a parent changed something, while the watch was dark
    LaunchedEffect(live) { if (live) withContext(Dispatchers.IO) { OccasionWorld.refresh(app) } }

    // once on the day: the splash with its tune, then she says it herself
    LaunchedEffect(live, moment) {
        val m = moment ?: return@LaunchedEffect
        if (!live || OccasionLines.headline(m) == null) return@LaunchedEffect
        if (!withContext(Dispatchers.IO) { OccasionWorld.due(app, GREETED) }) return@LaunchedEffect
        delay(600)
        val hush = quiet(app)
        try {
            skipped = false
            splash = m
            fade.snapTo(0f)
            if (!hush) OccasionSounds.play(m.occasion)
            view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
            bursts++
            // a tap takes it away at once, even while it is still fading in
            withTimeoutOrNull(SPLASH_MS) {
                val fadeIn = launch { fade.animateTo(1f, tween(200, easing = FastOutSlowInEasing)) }
                snapshotFlow { skipped }.first { it }
                fadeIn.cancel()
            }
            if (skipped) fade.snapTo(0f) else fade.animateTo(0f, tween(160))
        } finally {
            splash = null
        }
        // only a splash seen to its end counts: a screen that went dark half-way shows it again
        withContext(Dispatchers.IO) { OccasionWorld.done(app, GREETED) }
        if (hush) return@LaunchedEffect
        OccasionLines.greeting(m, withContext(Dispatchers.IO) { name() })?.let(say)
    }

    // the hidden surprise: three taps on her hat
    var seen by remember { mutableIntStateOf(OccasionWorld.surprise) }
    LaunchedEffect(OccasionWorld.surprise) {
        if (OccasionWorld.surprise == seen) return@LaunchedEffect
        seen = OccasionWorld.surprise
        val m = moment ?: return@LaunchedEffect
        view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        if (!quiet(app)) OccasionSounds.play(m.occasion)
        OccasionLines.secret(m, LocalTime.now())?.let(show)
        bursts++
    }
    LaunchedEffect(bursts) {
        if (bursts == 0) return@LaunchedEffect
        burst.snapTo(0f)
        burst.animateTo(1f, tween(BURST_MS, easing = LinearEasing))
    }

    // every egg found: she says so, once
    val eggs = OccasionWorld.eggs
    LaunchedEffect(live, eggs.all) {
        if (!live || !eggs.all) return@LaunchedEffect
        if (!withContext(Dispatchers.IO) { OccasionWorld.due(app, CHEERED) }) return@LaunchedEffect
        delay(900)
        withContext(Dispatchers.IO) { OccasionWorld.done(app, CHEERED) }
        bursts++
        if (!quiet(app)) say(OccasionLines.ALL_EGGS)
    }

    // New Year's Eve: the last ten seconds are counted aloud on the screen, then the new day begins
    LaunchedEffect(live, moment) {
        val m = moment ?: return@LaunchedEffect
        if (!live || !m.isNewYearsEve || OccasionWorld.dateOverride != null) return@LaunchedEffect
        while (true) {
            val left = 24 * 3600 - LocalTime.now().toSecondOfDay()
            if (left > 10) { delay(((left - 10) * 1000L).coerceAtMost(30_000L)); continue }
            for (s in left downTo 1) { show("$s"); delay(1000) }
            withContext(Dispatchers.IO) { OccasionWorld.refresh(app) }
            break
        }
    }

    val shown = splash
    val occasion = (shown ?: moment)?.occasion ?: if (eggs.on) Occasion.EASTER else null
    if (occasion != null && burst.value < 1f) {
        val accent = Accent.base
        Canvas(Modifier.fillMaxSize()) { occasionBurst(occasion, burst.value, accent) }
    }
    if (shown != null) Splash(shown, fade.value, burst.value) { skipped = true }
}

private const val GREETED = "greet"
private const val CHEERED = "eggs"

/** The day's big hello: its words, and on a birthday with a known year the age in the middle of everything. */
@Composable
private fun Splash(moment: Moment, alpha: Float, burst: Float, onSkip: () -> Unit) {
    val context = LocalContext.current
    val face = remember {
        runCatching { Typeface.Builder(context.assets, "fonts/Fredoka.ttf").setFontVariationSettings("'wght' 700").build() }.getOrNull() ?: Typeface.DEFAULT_BOLD
    }
    val headline = OccasionLines.headline(moment) ?: return
    val accent = Accent.base
    Canvas(
        Modifier.fillMaxSize().semantics { contentDescription = headline }
            .pointerInput(Unit) { detectTapGestures { onSkip() } },
    ) {
        val radius = size.minDimension / 2f
        drawRect(Color(0xfffff6e8).copy(alpha = .97f * alpha))
        val ink = FestiveInk.ink(accent)
        // the day's decoration frames the words
        if (alpha > .6f) occasionBackdrop(moment, EggHunt.NONE, 1f, accent)
        occasionBurst(moment.occasion, burst, accent)
        // a clear patch in the middle, so nothing falling crosses the words
        drawCircle(
            androidx.compose.ui.graphics.Brush.radialGradient(
                listOf(Color(0xfffff6e8).copy(alpha = alpha), Color(0xfffff6e8).copy(alpha = alpha), Color(0x00fff6e8)),
                center = Offset(center.x, center.y + if (moment.age != null) radius * .1f else 0f), radius = radius * .62f,
            ),
            radius = radius * .62f, center = Offset(center.x, center.y + if (moment.age != null) radius * .1f else 0f),
        )
        // one or two lines, never wider than the round dial lets them be
        val words = headline.split(' ')
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = face; textAlign = Paint.Align.CENTER }
        paint.textSize = radius * (if (moment.age != null) .2f else .3f)
        // the words stay between the balloons and under the lights: two lines when one would reach the sides
        val room = radius * (if (moment.age != null) 1.25f else 1.06f)
        val lines = if (words.size < 2 || paint.measureText(headline) <= room) listOf(headline)
        else listOf(words.dropLast(words.size / 2).joinToString(" "), words.takeLast(words.size / 2).joinToString(" "))
        drawIntoCanvas { c ->
            val native = c.nativeCanvas
            var y = center.y
            moment.age?.let { age ->
                paint.color = ink
                paint.alpha = (255 * alpha).roundToInt()
                paint.textSize = radius * .78f
                native.drawText("$age", center.x, center.y + radius * .08f, paint)
                y = center.y + radius * .42f
            }
            paint.color = 0xff5a3340.toInt()
            paint.alpha = (255 * alpha).roundToInt()
            val widest = lines.maxOf { paint.measureText(it) }
            if (widest > room) paint.textSize *= room / widest
            val step = paint.textSize * 1.08f
            val first = y - (lines.size - 1) * step / 2f + paint.textSize * .34f
            for ((i, line) in lines.withIndex()) native.drawText(line, center.x, first + i * step, paint)
        }
    }
}

/** Where the egg hides on each page, as fractions of the page; chosen where the page itself has nothing to press. */
private val EGG_AT = mapOf(
    "friend" to Offset(.13f, .6f),
    "clock" to Offset(.3f, .72f),
    "weather" to Offset(.15f, .5f),
    "steps" to Offset(.14f, .4f),
    "heart" to Offset(.85f, .36f),
)

/**
 * The egg hidden on [page] during Easter week, if it has not been found today. A tap finds it: it hops, shines, and is
 * kept in the grass on the home page. Nothing moves until then.
 */
internal object Eggs {
@Composable
fun BoxScope.Spot(page: String, active: Boolean) {
    val eggs = OccasionWorld.eggs
    val at = EGG_AT[page] ?: return
    var popping by remember { mutableStateOf(false) }
    if (!eggs.hides(page) && !popping) return
    val context = LocalContext.current
    val view = LocalView.current
    val pop = remember { Animatable(0f) }
    LaunchedEffect(popping) {
        if (!popping) return@LaunchedEffect
        view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        if (!quiet(context)) OccasionSounds.found()
        OccasionWorld.foundEgg(context, page)
        pop.animateTo(1f, tween(900, easing = LinearEasing))
        popping = false
        pop.snapTo(0f)
    }
    val accent = Accent.base
    val kind = EggHunt.PAGES.indexOf(page)
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val box = 56.dp
        Box(
            Modifier.align(Alignment.TopStart)
                .offset { IntOffset((w * at.x - box.toPx() / 2f).roundToInt(), (h * at.y - box.toPx() / 2f).roundToInt()) }
                .size(box)
                .semantics { contentDescription = "A hidden egg" }
                .pointerInput(active) { if (active) detectTapGestures { if (!popping) popping = true } },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val t = pop.value
                val ink = Color(FestiveInk.ink(accent))
                val s = size.minDimension * .2f
                if (t <= 0f) { egg(center, s, kind, ink); return@Canvas }
                // a hop, then a ring of sparkles as it goes
                val hop = kotlin.math.sin(t * Math.PI.toFloat()) * s * 1.2f
                egg(Offset(center.x, center.y - hop), s * (1f + .5f * t), kind, ink, (1f - t * t))
                for (k in 0 until 6) {
                    val a = k * Math.PI.toFloat() / 3f
                    val d = size.minDimension * .42f * t
                    sparkle(Offset(center.x + d * kotlin.math.sin(a), center.y - hop * .5f - d * kotlin.math.cos(a)), s * .32f, Color(FestiveInk.GOLD), 1f - t)
                }
            }
        }
    }
}
}
