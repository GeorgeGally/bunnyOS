package com.bunnyos.zoo

import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.bunnyos.Ground
import com.bunnyos.face.ClockPalette
import com.bunnyos.pages.PageContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

private val Ink = Color(ClockPalette.INK)
private val Cream = Color(ClockPalette.DIAL_LIT)
private val Good = Color(0xFF3E9B4F)
private val Low = Color(0xFFE89A1C)
private val Soft = Color(0xFFE5674F)
private val Night = Color(0xFF4D5FB0)

/** How far apart two animals stand while sliding, in screen widths: close enough to show the next one at once. */
private const val APART = 0.72f

/**
 * Where things sit, as parts of the screen, measured from its top left. The four care buttons stand on one ring
 * round the bottom, clear of each other; the messes lie either side of the animal, clear of the buttons.
 */
internal object ZooLayout {
    const val RING = 0.37f
    val BUTTON = 42.dp
    val HIT = 48.dp
    val MESS_HIT = 44.dp

    /** Feed, play, wash and sleep, left to right round the bottom, in degrees from the top. */
    val CARE = listOf(Act.FEED to -115f, Act.PLAY to -155f, Act.WASH to 155f, Act.SLEEP to 115f).map { (act, deg) ->
        val rad = Math.toRadians(deg.toDouble())
        act to (0.5f + RING * sin(rad).toFloat() to 0.5f - RING * cos(rad).toFloat())
    }

    val MESS = listOf(0.17f to 0.40f, 0.83f to 0.40f)

    /** What the animal wants floats here, by its head. */
    val WANT = 0.64f to 0.20f

    /** A tap in here is a cuddle. */
    fun onAnimal(x: Float, y: Float) = x in 0.27f..0.73f && y in 0.24f..0.62f
}

/** The Zoo game: five animals to look after, one on show; the crown or a sideways swipe moves along them. */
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
    // Needs change while the Zoo is shut too: what was missed is lived through on return.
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
            .background(Ground.color)
            .pointerInput(zoo) {
                detectTapGestures { at -> if (ZooLayout.onAnimal(at.x / size.width, at.y / size.height)) zoo.act(Act.CUDDLE) }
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

        words(doing, pet)?.let {
            BasicText(
                it,
                Modifier.align(Alignment.TopCenter).offset(y = tall * 0.17f).clip(RoundedCornerShape(50)).background(Cream).padding(horizontal = 10.dp, vertical = 3.dp),
                style = type(14, bold = true),
            )
        }

        // Each button does one thing and its ring says how full that need is.
        for ((act, at) in ZooLayout.CARE) {
            val need = when (act) {
                Act.FEED -> Need.FOOD
                Act.PLAY -> Need.PLAY
                Act.WASH -> Need.CLEAN
                else -> Need.REST
            }
            val full = pet.level(need).toFloat()
            val label = if (act == Act.SLEEP && pet.sleeping) "Wake up" else need.word
            CareButton(
                label, full, level(full),
                Modifier.offset(wide * at.first - ZooLayout.HIT / 2, tall * at.second - ZooLayout.HIT / 2),
                {
                    when (act) {
                        Act.FEED -> bowl()
                        Act.PLAY -> ball()
                        Act.WASH -> drop()
                        else -> if (pet.sleeping) sun() else moon()
                    }
                },
            ) { zoo.act(act) }
        }
        // Back closes the figures first, then returns to the splash.
        BackHandler(enabled = active) { if (stats) stats = false else ZooWorld.leave() }
        if (stats) Stats(kind.title, pet) { stats = false }
    }
}

/** A few short words for what just happened, or none. */
private fun words(doing: Seen?, pet: Pet) = when (doing) {
    Seen.FULL -> "Full!"
    Seen.SLEEPY -> "Sleepy"
    Seen.EAT -> "Yum!"
    Seen.WASH -> "Splash!"
    Seen.PLAY -> "Wheee!"
    Seen.GROW -> if (pet.stage == Stage.GROWN) "All grown!" else "Bigger!"
    Seen.WAKE -> "Hello!"
    else -> null
}

private val LocalZooFont = staticCompositionLocalOf<FontFamily> { FontFamily.Default }

@Composable
private fun type(size: Int, bold: Boolean = false, align: TextAlign = TextAlign.Unspecified, colour: Color = Ink) =
    TextStyle(colour, size.sp, if (bold) FontWeight.Bold else FontWeight.Normal, fontFamily = LocalZooFont.current, textAlign = align)

private fun level(value: Float) = if (value < 0.2f) Soft else if (value < 0.5f) Low else Good

/** What an animal is doing, as the name of its clip. A happy one hops now and then; a very hungry or tired one droops. */
private fun pose(pet: Pet, doing: Seen?, now: Long) = when {
    doing == Seen.EAT -> "eat"
    doing == Seen.PLAY -> "play"
    doing == Seen.LOVE || doing == Seen.WASH || doing == Seen.SCOOP || doing == Seen.GROW || doing == Seen.WAKE -> "love"
    doing == Seen.SLEEPY || pet.sleeping -> "sleep"
    pet.low -> "sad"
    pet.content && now / 1000 % 9 >= 7 -> "love"
    now / 1000 % 11 >= 8 -> "walk"
    else -> "idle"
}

/** One animal with its name, mess and signs: everything that slides when the animal changes. */
@Composable
private fun Scene(zoo: Zoo, pictures: Pictures, kind: Animal, pet: Pet, doing: Seen?, now: Long, wide: Dp, tall: Dp, modifier: Modifier, onStats: () -> Unit) {
    val name = pose(pet, doing, now)
    val clip = pictures.clip(kind, name)
    // A young animal is smaller, standing on the same spot.
    val grown = pet.stage.size * if (doing == Seen.GROW) 1f + 0.06f * sin((now - zoo.startedAt) / 90f) else 1f
    Box(modifier.fillMaxSize()) {
        // lights low while it sleeps
        if (pet.sleeping) Box(Modifier.fillMaxSize().background(Color(0xFF0E1430).copy(alpha = 0.34f)))
        Image(
            clip[((now / if (name == "sleep") 280 else 100) % clip.size).toInt()], contentDescription = "${kind.title}, $name",
            Modifier.fillMaxSize().graphicsLayer { scaleX = grown; scaleY = grown; transformOrigin = TransformOrigin(0.5f, 0.66f) },
        )

        ZooLayout.MESS.forEachIndexed { spot, (x, y) ->
            key(kind, spot) {
                Mess(pet.messAt(spot), Modifier.offset(wide * x - ZooLayout.MESS_HIT / 2, tall * y - ZooLayout.MESS_HIT / 2)) { zoo.scoop(spot) }
            }
        }

        if (doing == null) pet.wants?.let { Want(it, now, Modifier.offset(wide * ZooLayout.WANT.first - 20.dp, tall * ZooLayout.WANT.second - 20.dp)) }
        Signs(doing, pet.sleeping && doing == null, now - zoo.startedAt, now)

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

/** A thought bubble with the one thing the animal wants, bobbing gently by its head. */
@Composable
private fun Want(need: Need, now: Long, modifier: Modifier) {
    Canvas(modifier.size(40.dp).semantics { contentDescription = "Wants ${need.word.lowercase()}" }) {
        val bob = sin(now / 420f) * 2.dp.toPx()
        translate(top = bob) {
            drawCircle(Cream, size.width * 0.07f, Offset(size.width * 0.08f, size.height * 0.96f))
            drawCircle(Cream, size.width * 0.11f, Offset(size.width * 0.2f, size.height * 0.8f))
            drawCircle(Cream, size.width * 0.42f, Offset(size.width * 0.56f, size.height * 0.44f))
            translate(size.width * 0.31f, size.height * 0.19f) {
                scale(0.5f, Offset.Zero) {
                    when (need) {
                        Need.FOOD -> bowl()
                        Need.PLAY -> ball()
                        Need.CLEAN -> drop()
                        Need.REST -> moon()
                    }
                }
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
    Canvas(modifier.size(ZooLayout.MESS_HIT).then(tap)) {
        val t = gone.value
        if (t > 0f) repeat(6) { index ->
            val angle = index * PI.toFloat() / 3 + 0.3f
            val far = size.width * (0.16f + 0.30f * t)
            drawCircle(Cream, size.width * 0.06f * (1 - t), center + Offset(cos(angle) * far, sin(angle) * far))
        }
        translate(top = -size.height * 0.28f * t) { scale(1 - t) { mess() } }
    }
}

/** How one animal is doing and how far it has grown. A tap anywhere goes back. */
@Composable
private fun Stats(name: String, pet: Pet, onClose: () -> Unit) {
    val ink = Ground.inkColor
    Column(
        Modifier
            .fillMaxSize()
            .background(Ground.color)
            // Swipes stop here, so the animals do not change behind the card.
            .pointerInput(Unit) { detectDragGestures { change, _ -> change.consume() } }
            .clickable(interactionSource = null, indication = null, onClick = onClose)
            .semantics { contentDescription = "Close" },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        BasicText(name, style = type(18, bold = true, colour = ink))
        val stage = pet.stage
        Row(Modifier.padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            BasicText(stage.word, style = type(14, colour = ink))
            // one dot for each day of care until the next size; a grown animal shows a full row
            val next = stage.next
            val dots = (next?.from ?: (stage.from + 3)) - stage.from
            val filled = if (next == null) dots else pet.careDays - stage.from
            Canvas(Modifier.size(width = (dots * 11).dp, height = 10.dp)) {
                repeat(dots) { index ->
                    val at = Offset(size.height / 2 + index * 11.dp.toPx(), center.y)
                    if (index < filled) drawCircle(Good, size.height * 0.42f, at)
                    else drawCircle(ink.copy(alpha = 0.3f), size.height * 0.36f, at, style = Stroke(1.5.dp.toPx()))
                }
            }
        }
        for (need in Need.entries) Figure(need.word, pet.level(need).toFloat(), ink) {
            when (need) {
                Need.FOOD -> bowl()
                Need.PLAY -> ball()
                Need.CLEAN -> drop()
                Need.REST -> moon()
            }
        }
    }
}

@Composable
private fun Figure(label: String, value: Float, ink: Color, icon: DrawScope.() -> Unit) {
    val shown = value.coerceIn(0f, 1f)
    Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        // icons and bars sit on cream, so they read on every watch colour
        Box(Modifier.size(22.dp).clip(CircleShape).background(Cream).padding(3.dp)) { Canvas(Modifier.fillMaxSize()) { icon() } }
        BasicText(label, Modifier.width(44.dp), style = type(13, bold = true, colour = ink))
        Box(Modifier.width(56.dp).height(9.dp).clip(CircleShape).background(Cream)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(shown).background(level(shown)))
        }
    }
}

/** A care button: the whole [ZooLayout.HIT] square takes the press, and only the drawn button squashes. */
@Composable
private fun CareButton(label: String, ring: Float, colour: Color, modifier: Modifier, icon: DrawScope.() -> Unit, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val view = LocalView.current
    Box(
        modifier
            .size(ZooLayout.HIT)
            .clickable(source, indication = null) {
                view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                onClick()
            }
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(ZooLayout.BUTTON).scale(if (pressed) 0.88f else 1f).clip(CircleShape).background(Cream)) {
            Canvas(Modifier.fillMaxSize()) {
                val stroke = 4.dp.toPx()
                val inset = Size(size.width - stroke, size.height - stroke)
                val corner = Offset(stroke / 2, stroke / 2)
                drawArc(Ink.copy(alpha = 0.14f), 0f, 360f, false, corner, inset, style = Stroke(stroke))
                drawArc(colour, -90f, 360f * ring.coerceIn(0.03f, 1f), false, corner, inset, style = Stroke(stroke, cap = StrokeCap.Round))
            }
            Canvas(Modifier.fillMaxSize().padding(11.dp)) { icon() }
        }
    }
}

/** Hearts, sleep marks, bath bubbles and growing stars rising from the animal. */
@Composable
private fun Signs(doing: Seen?, asleep: Boolean, since: Long, now: Long) {
    Canvas(Modifier.fillMaxSize()) {
        val kind = when {
            asleep -> 'z'
            doing == Seen.LOVE || doing == Seen.EAT || doing == Seen.WAKE -> 'h'
            doing == Seen.WASH || doing == Seen.SCOOP -> 'o'
            doing == Seen.GROW -> '*'
            else -> return@Canvas
        }
        val many = if (kind == 'o' || kind == '*') 6 else 3
        repeat(many) { index ->
            val age = (((if (asleep) now / 2 else since) + index * (1260L / many)) % 1260) / 1260f
            val across = if (many == 3) 0.64f + 0.05f * index else 0.3f + 0.08f * index
            val at = Offset(size.width * across + sin(age * 6f + index) * 6.dp.toPx(), size.height * (0.46f - 0.22f * age))
            val big = (7 + 5 * age).dp.toPx()
            when (kind) {
                'h' -> heart(at, big)
                'z' -> {
                    val z = Path().apply { moveTo(at.x - big / 2, at.y - big / 2); lineTo(at.x + big / 2, at.y - big / 2); lineTo(at.x - big / 2, at.y + big / 2); lineTo(at.x + big / 2, at.y + big / 2) }
                    // a cream edge keeps them clear on a dark night as on a bright day
                    drawPath(z, Cream, style = Stroke(5.dp.toPx(), cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
                    drawPath(z, Night, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
                }
                'o' -> {
                    drawCircle(Color.White.copy(alpha = 0.8f * (1 - age * 0.5f)), big * 0.6f, at)
                    drawCircle(Color(0xFF3A9BE0).copy(alpha = 1 - age * 0.5f), big * 0.6f, at, style = Stroke(1.8.dp.toPx()))
                    drawCircle(Color.White, big * 0.14f, at + Offset(-big * 0.2f, -big * 0.2f))
                }
                else -> star(at, big * 0.8f, Color(0xFFFFC93C).copy(alpha = 1 - age * 0.6f))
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

private fun DrawScope.star(at: Offset, r: Float, colour: Color) {
    val path = Path().apply {
        repeat(10) { i ->
            val a = -PI.toFloat() / 2 + i * PI.toFloat() / 5
            val far = if (i % 2 == 0) r else r * 0.45f
            val p = Offset(at.x + cos(a) * far, at.y + sin(a) * far)
            if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y)
        }
        close()
    }
    drawPath(path, colour)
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

/** A water drop, for a wash. */
private fun DrawScope.drop() {
    val w = size.width
    val path = Path().apply {
        moveTo(w * 0.5f, w * 0.02f)
        cubicTo(w * 0.62f, w * 0.26f, w * 0.88f, w * 0.48f, w * 0.88f, w * 0.64f)
        cubicTo(w * 0.88f, w * 0.86f, w * 0.7f, w, w * 0.5f, w)
        cubicTo(w * 0.3f, w, w * 0.12f, w * 0.86f, w * 0.12f, w * 0.64f)
        cubicTo(w * 0.12f, w * 0.48f, w * 0.38f, w * 0.26f, w * 0.5f, w * 0.02f)
        close()
    }
    drawPath(path, Color(0xFF3A9BE0))
    drawCircle(Color.White.copy(alpha = 0.7f), w * 0.08f, Offset(w * 0.36f, w * 0.66f))
}

private fun DrawScope.moon() {
    val w = size.width
    val path = Path().apply {
        addOval(androidx.compose.ui.geometry.Rect(Offset(w * 0.08f, w * 0.08f), Size(w * 0.84f, w * 0.84f)))
    }
    val bite = Path().apply {
        addOval(androidx.compose.ui.geometry.Rect(Offset(w * 0.34f, -w * 0.06f), Size(w * 0.8f, w * 0.8f)))
    }
    drawPath(Path.combine(androidx.compose.ui.graphics.PathOperation.Difference, path, bite), Night)
}

private fun DrawScope.sun() {
    val w = size.width
    val sun = Color(0xFFF2A81D)
    repeat(8) { i ->
        val a = i * PI.toFloat() / 4
        drawLine(sun, center + Offset(cos(a), sin(a)) * (w * 0.32f), center + Offset(cos(a), sin(a)) * (w * 0.48f), w * 0.1f, StrokeCap.Round)
    }
    drawCircle(sun, w * 0.24f)
}

private fun DrawScope.mess() {
    val w = size.width
    val piles = listOf(0.22f to 0.66f, 0.30f to 0.51f, 0.40f to 0.38f)
    // A pale rim lifts it off the ground by day and by night.
    for ((colour, rim) in listOf(Cream to w * 0.035f, Color(0xFF6B4324) to 0f)) piles.forEach { (left, top) ->
        drawOval(colour, Offset(w * left - rim, w * top - rim), Size(w * (1 - 2 * left) + 2 * rim, w * 0.2f + 2 * rim))
    }
}
