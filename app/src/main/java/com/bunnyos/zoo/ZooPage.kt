package com.bunnyos.zoo

import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Column
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.bunnyos.face.ClockPalette
import com.bunnyos.pages.PageContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

private val Ink = Color(ClockPalette.INK)
private val Cream = Color(ClockPalette.DIAL_LIT)
private val Good = Color(0xFF3E9B4F)
private val Low = Color(0xFFE89A1C)
private val Bad = Color(0xFFD8402A)

/** How far apart two animals stand while sliding, in screen widths: close enough to show the next one at once. */
private const val APART = 0.72f

/** Where a mess lands, as parts of the screen. */
private val MESS = listOf(0.20f to 0.53f, 0.80f to 0.50f, 0.21f to 0.34f, 0.77f to 0.33f)

/** The Zoo game: five animals, one on show; the crown or a sideways swipe moves along them. */
@Composable
fun ZooPage(ctx: PageContext) {
    val context = LocalContext.current
    val zoo = remember { ZooWorld.zoo(context) }
    val pictures = remember { ZooWorld.pictures(context) }
    val font = remember { FontFamily(Font("fonts/Fredoka.ttf", context.assets)) }
    CompositionLocalProvider(LocalZooFont provides font) { ZooScreen(zoo, pictures, ctx.active) }
}

@Composable
private fun ZooScreen(zoo: Zoo, pictures: Pictures, active: Boolean) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val owner = LocalLifecycleOwner.current
    // Time only runs while the section is on screen; what was missed is made up on return.
    LaunchedEffect(zoo, owner, active) {
        if (!active) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            zoo.wake()
            try {
                var last = System.currentTimeMillis()
                while (true) {
                    withFrameMillis { }
                    val time = System.currentTimeMillis()
                    if (time - now >= 66) {
                        zoo.pass((time - last) / 1000.0)
                        last = time
                        now = time
                    }
                }
            } finally {
                zoo.save()
            }
        }
    }

    // Reading the version redraws the screen when a pet changes.
    zoo.version
    val pet = zoo.pet
    val kind = zoo.current
    val doing = zoo.doing
    val night = isNight(hourAt(now))

    // How far the animals are slid, in screen widths: below zero the next one is coming in from the right.
    val slide = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val coming by remember { derivedStateOf { if (slide.value < 0f) 1 else if (slide.value > 0f) -1 else 0 } }
    var settling by remember { mutableStateOf(false) }
    var stats by remember { mutableStateOf(false) }
    // Animals passed since opening, so the land carries on from where it was.
    var travel by remember { mutableIntStateOf(0) }
    fun settle(by: Int) {
        if (settling) return
        settling = true
        scope.launch {
            slide.animateTo(-by * APART, tween(220))
            if (by != 0) {
                zoo.step(by)
                travel += by
            }
            slide.snapTo(0f)
            settling = false
        }
    }
    // The crown is routed here by the games stack.
    val request = ZooWorld.request
    var handled by remember { mutableIntStateOf(request.seq) }
    LaunchedEffect(request.seq) {
        if (request.seq == handled) return@LaunchedEffect
        handled = request.seq
        if (active && !stats) settle(request.by)
    }
    // The neighbours are decoded ahead, off the drawing thread.
    LaunchedEffect(kind) {
        withContext(Dispatchers.Default) {
            listOf(1, -1).forEach { by ->
                val other = zoo.along(by)
                pictures.clip(other, pose(zoo.petOf(other), null, System.currentTimeMillis()))
            }
        }
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(zoo) {
                detectTapGestures { at ->
                    // A tap on the animal itself is a stroke.
                    if (at.x > size.width * 0.26f && at.x < size.width * 0.74f && at.y > size.height * 0.24f && at.y < size.height * 0.66f) zoo.act(Act.LOVE)
                }
            }
            .pointerInput(zoo) {
                var total = 0f
                detectHorizontalDragGestures(
                    onDragStart = { total = 0f },
                    onDragEnd = { if (abs(total) > 18.dp.toPx()) ZooWorld.scroll(if (total < 0) 1 else -1) },
                ) { change, dx -> change.consume(); total += dx }
            },
    ) {
        val wide = maxWidth
        val tall = maxHeight
        Scenery(pictures.land, night) { slide.value - travel * APART }
        Scene(zoo, pictures, kind, pet, doing, now, wide, tall, Modifier.graphicsLayer { translationX = slide.value * size.width }) { stats = true }
        if (coming != 0) {
            val other = zoo.along(coming)
            Scene(zoo, pictures, other, zoo.petOf(other), null, now, wide, tall, Modifier.graphicsLayer { translationX = (slide.value + coming * APART) * size.width }) {}
        }

        val words = when {
            !pet.alive -> "${kind.title} has died"
            doing == Seen.FULL -> "Too full!"
            doing == Seen.ANGRY -> "Angry!"
            doing == Seen.GRUMPY -> "Not now"
            doing == Seen.MEDICINE -> "Yuck"
            doing == Seen.POO || (doing == null && pet.poo >= 2) -> "Tap the mess"
            else -> null
        }
        words?.let {
            BasicText(
                it,
                Modifier.align(Alignment.TopCenter).offset(y = tall * 0.615f).clip(RoundedCornerShape(50)).background(Cream).padding(horizontal = 10.dp, vertical = 3.dp),
                style = type(13, bold = true),
            )
        }

        if (!pet.alive) {
            RoundButton("Start again", 1f, Good, Modifier.align(Alignment.BottomCenter).padding(bottom = 32.dp), { again() }) { zoo.restart() }
        } else {
            // Each button does one thing and its ring says how much the animal needs it.
            val food = (pet.calories / 100).toFloat()
            val fun_ = (pet.happy / 100).toFloat()
            val health = (pet.health / 100).toFloat()
            val ill = pet.health < 25
            Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 32.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                RoundButton("Feed", food, level(food), Modifier, { bowl() }) { zoo.act(Act.FEED) }
                RoundButton("Play", fun_, level(fun_), Modifier.offset(y = 5.dp), { ball() }) { zoo.act(Act.PLAY) }
                RoundButton(if (ill) "Medicine" else "Cuddle", health, level(health), Modifier, { if (ill) medicine() else heart(Offset(size.width / 2, size.height / 2), size.width * 0.5f) }) {
                    zoo.act(if (ill) Act.MEDICINE else Act.LOVE)
                }
            }
        }
        // Back closes the figures first, then returns to the splash.
        BackHandler(enabled = active) { if (stats) stats = false else ZooWorld.leave() }
        if (stats) {
            Stats(kind.title, pet.age, pet.weight, (pet.calories / 100).toFloat(), (pet.happy / 100).toFloat(), (pet.health / 100).toFloat()) { stats = false }
        }
    }
}

private val LocalZooFont = staticCompositionLocalOf<FontFamily> { FontFamily.Default }

@Composable
private fun type(size: Int, bold: Boolean = false, align: TextAlign = TextAlign.Unspecified) =
    TextStyle(Ink, size.sp, if (bold) FontWeight.Bold else FontWeight.Normal, fontFamily = LocalZooFont.current, textAlign = align)

private fun level(value: Float) = if (value < 0.25f) Bad else if (value < 0.5f) Low else Good

/** What an animal is doing, as the name of its clip. A healthy one mostly stands, with a short walk now and then. */
private fun pose(pet: Pet, doing: Seen?, now: Long) = when {
    !pet.alive -> "dead"
    doing == Seen.EAT || doing == Seen.FULL -> "eat"
    doing == Seen.PLAY -> "play"
    doing == Seen.LOVE || doing == Seen.HAPPY || doing == Seen.SCOOP -> "love"
    doing == Seen.GRUMPY || doing == Seen.ANGRY || doing == Seen.MEDICINE -> "sad"
    pet.sleeping -> "sleep"
    pet.health < 25 || pet.happy < 20 -> "sad"
    now / 1000 % 11 >= 8 -> "walk"
    else -> "idle"
}

/** One animal with its name, mess and signs: everything that slides when the animal changes. */
@Composable
private fun Scene(zoo: Zoo, pictures: Pictures, kind: Animal, pet: Pet, doing: Seen?, now: Long, wide: Dp, tall: Dp, modifier: Modifier, onStats: () -> Unit) {
    val name = pose(pet, doing, now)
    val clip = pictures.clip(kind, name)
    Box(modifier.fillMaxSize()) {
        Image(clip[((now / if (name == "sleep") 280 else 100) % clip.size).toInt()], contentDescription = "${kind.title}, $name", Modifier.fillMaxSize())

        MESS.forEachIndexed { spot, (x, y) ->
            key(kind, spot) {
                Mess(pet.alive && pet.messAt(spot), Modifier.offset(wide * x - 22.dp, tall * y - 22.dp)) { zoo.scoop(spot) }
            }
        }

        if (pet.alive) Signs(doing, pet.sleeping && doing == null, now - zoo.startedAt, now)

        // The name opens the animal's figures; the mark beside it says there is something to open.
        Row(
            Modifier.align(Alignment.TopCenter).padding(top = 7.dp).clip(RoundedCornerShape(50)).background(Cream.copy(alpha = 0.9f))
                .clickable(onClick = onStats).padding(start = 10.dp, end = 5.dp, top = 2.dp, bottom = 2.dp)
                .semantics { contentDescription = "${kind.title} stats" },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            BasicText(kind.title, style = type(15, bold = true))
            Canvas(Modifier.size(16.dp)) {
                drawCircle(Ink)
                drawCircle(Cream, size.width * 0.09f, Offset(center.x, size.height * 0.27f))
                drawLine(Cream, Offset(center.x, size.height * 0.46f), Offset(center.x, size.height * 0.76f), size.width * 0.15f, StrokeCap.Round)
            }
        }
    }
}

/** One mess. A tap picks up this one alone: it hops, shrinks away and leaves a ring of sparkles. */
@Composable
private fun Mess(there: Boolean, modifier: Modifier, onScoop: () -> Unit) {
    val gone = remember { Animatable(if (there) 0f else 1f) }
    val view = LocalView.current
    LaunchedEffect(there) { if (there) gone.snapTo(0f) else gone.animateTo(1f, tween(450)) }
    if (!there && gone.value == 1f) return
    val tap = if (!there) Modifier else Modifier
        .clickable(interactionSource = null, indication = null) {
            view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
            onScoop()
        }
        .semantics { contentDescription = "Clean up" }
    Canvas(modifier.size(44.dp).then(tap)) {
        val t = gone.value
        if (t > 0f) repeat(6) { index ->
            val angle = index * PI.toFloat() / 3 + 0.3f
            val far = size.width * (0.16f + 0.30f * t)
            drawCircle(Cream, size.width * 0.06f * (1 - t), center + Offset(cos(angle) * far, sin(angle) * far))
        }
        translate(top = -size.height * 0.28f * t) { scale(1 - t) { mess() } }
    }
}

/** How one animal is doing, in figures. A tap anywhere goes back. */
@Composable
private fun Stats(name: String, age: Double, weight: Double, food: Float, joy: Float, health: Float, onClose: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .background(Cream)
            // Swipes stop here, so the animals do not change behind the card.
            .pointerInput(Unit) { detectDragGestures { change, _ -> change.consume() } }
            .clickable(interactionSource = null, indication = null, onClick = onClose),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        BasicText(name, style = type(18, bold = true))
        val months = (age * 12).toInt().coerceAtLeast(1)
        val years = if (age >= 1) "%.1f years".format(age) else if (months == 1) "1 month" else "$months months"
        val kilos = if (weight < 100) "%.1f kg".format(weight) else "${weight.toInt()} kg"
        BasicText("$years old, $kilos", Modifier.padding(bottom = 8.dp), style = type(13))
        Figure("Food", food) { bowl() }
        Figure("Happy", joy) { ball() }
        Figure("Health", health) { heart(center, size.width) }
        Canvas(
            Modifier.padding(top = 8.dp).size(34.dp).clip(CircleShape).background(Ink.copy(alpha = 0.1f))
                .clickable(onClick = onClose).semantics { contentDescription = "Close" },
        ) {
            val a = size.width * 0.34f
            val z = size.width * 0.66f
            drawLine(Ink, Offset(a, a), Offset(z, z), 3.dp.toPx(), StrokeCap.Round)
            drawLine(Ink, Offset(z, a), Offset(a, z), 3.dp.toPx(), StrokeCap.Round)
        }
    }
}

@Composable
private fun Figure(label: String, value: Float, icon: DrawScope.() -> Unit) {
    val shown = value.coerceIn(0f, 1f)
    Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(Modifier.size(17.dp)) { icon() }
        BasicText(label, Modifier.width(48.dp), style = type(13, bold = true))
        Box(Modifier.width(52.dp).height(8.dp).clip(CircleShape).background(Ink.copy(alpha = 0.14f))) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(shown).background(level(shown)))
        }
        BasicText("${(shown * 100).toInt()}", Modifier.width(24.dp), style = type(13, align = TextAlign.End))
    }
}

@Composable
private fun RoundButton(label: String, ring: Float, colour: Color, modifier: Modifier, icon: DrawScope.() -> Unit, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Box(
        modifier
            .size(44.dp)
            .scale(if (pressed) 0.9f else 1f)
            .clip(CircleShape)
            .background(Cream)
            .clickable(source, indication = null, onClick = onClick)
            .semantics { contentDescription = label },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 4.dp.toPx()
            val inset = Size(size.width - stroke, size.height - stroke)
            val corner = Offset(stroke / 2, stroke / 2)
            drawArc(Ink.copy(alpha = 0.14f), 0f, 360f, false, corner, inset, style = Stroke(stroke))
            drawArc(colour, -90f, 360f * ring.coerceIn(0.03f, 1f), false, corner, inset, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        Canvas(Modifier.fillMaxSize().padding(12.dp)) { icon() }
    }
}

/** Hearts, sleep and cross marks rising from the animal. */
@Composable
private fun Signs(doing: Seen?, asleep: Boolean, since: Long, now: Long) {
    Canvas(Modifier.fillMaxSize()) {
        val kind = when {
            asleep -> 'z'
            doing == Seen.LOVE || doing == Seen.EAT || doing == Seen.HAPPY -> 'h'
            doing == Seen.ANGRY -> '!'
            else -> return@Canvas
        }
        repeat(3) { index ->
            val age = (((if (asleep) now / 2 else since) + index * 420L) % 1260) / 1260f
            val at = Offset(size.width * (0.64f + 0.05f * index) + sin(age * 6f) * 6.dp.toPx(), size.height * (0.40f - 0.17f * age))
            val big = (7 + 5 * age).dp.toPx()
            when (kind) {
                'h' -> heart(at, big)
                'z' -> {
                    val z = Path().apply { moveTo(at.x - big / 2, at.y - big / 2); lineTo(at.x + big / 2, at.y - big / 2); lineTo(at.x - big / 2, at.y + big / 2); lineTo(at.x + big / 2, at.y + big / 2) }
                    drawPath(z, Color(0xFF4D5FB0), style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
                }
                else -> {
                    drawLine(Bad, Offset(at.x, at.y - big / 2), Offset(at.x, at.y + big / 6), 3.dp.toPx(), StrokeCap.Round)
                    drawCircle(Bad, 2.dp.toPx(), Offset(at.x, at.y + big / 2))
                }
            }
        }
    }
}

private fun DrawScope.heart(at: Offset, width: Float) {
    val w = width / 2
    val path = Path().apply {
        moveTo(at.x, at.y + w * 0.9f)
        cubicTo(at.x - w * 1.7f, at.y - w * 0.2f, at.x - w * 0.8f, at.y - w * 1.4f, at.x, at.y - w * 0.4f)
        cubicTo(at.x + w * 0.8f, at.y - w * 1.4f, at.x + w * 1.7f, at.y - w * 0.2f, at.x, at.y + w * 0.9f)
    }
    drawPath(path, Color(0xFFE8456B))
}

private fun DrawScope.bowl() {
    val w = size.width
    drawCircle(Color(0xFF8A4B2A), w * 0.2f, Offset(w * 0.36f, w * 0.46f))
    drawCircle(Color(0xFF8A4B2A), w * 0.23f, Offset(w * 0.62f, w * 0.42f))
    drawArc(Color(0xFFC95A36), 0f, 180f, true, Offset(0f, w * 0.14f), Size(w, w * 0.78f))
}

private fun DrawScope.ball() {
    val r = size.width * 0.46f
    drawCircle(Color(0xFFE2452F), r)
    drawArc(Cream, 200f, 140f, false, Offset(center.x - r, center.y - r * 0.3f), Size(r * 2, r * 1.2f), style = Stroke(r * 0.18f))
    drawCircle(Color.White.copy(alpha = 0.6f), r * 0.18f, Offset(center.x - r * 0.35f, center.y - r * 0.45f))
}

private fun DrawScope.medicine() {
    val w = size.width
    drawRect(Bad, Offset(w * 0.36f, w * 0.06f), Size(w * 0.28f, w * 0.88f))
    drawRect(Bad, Offset(w * 0.06f, w * 0.36f), Size(w * 0.88f, w * 0.28f))
}

private fun DrawScope.again() {
    val w = size.width
    drawArc(Good, -40f, 290f, false, Offset(w * 0.1f, w * 0.1f), Size(w * 0.8f, w * 0.8f), style = Stroke(w * 0.13f, cap = StrokeCap.Round))
    val tip = Path().apply { moveTo(w * 0.66f, w * 0.04f); lineTo(w * 0.98f, w * 0.14f); lineTo(w * 0.72f, w * 0.38f); close() }
    drawPath(tip, Good)
}

private fun DrawScope.mess() {
    val w = size.width
    val piles = listOf(0.22f to 0.66f, 0.30f to 0.51f, 0.40f to 0.38f)
    // A pale rim lifts it off the ground by day and by night.
    for ((colour, rim) in listOf(Cream to w * 0.035f, Color(0xFF6B4324) to 0f)) piles.forEach { (left, top) ->
        drawOval(colour, Offset(w * left - rim, w * top - rim), Size(w * (1 - 2 * left) + 2 * rim, w * 0.2f + 2 * rim))
    }
}
