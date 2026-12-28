package com.bunnyos.heart

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.tween
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.focusable
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.bunnyos.R
import com.bunnyos.face.ClockPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.sin

private val ink = Color(ClockPalette.INK)
private val accent get() = Color(ClockPalette.ORANGE)
private const val permission = Manifest.permission.BODY_SENSORS
/** One point a second: the line shows the last minute. */
private const val POINTS = 60
private const val TURN = 6.2831855f
private const val KEEP_AWAKE_MS = 60_000L

/** The pulse, read from the wrist only while this screen is showing. Nothing is stored or sent. */
@Composable
internal fun HeartPage(active: Boolean, onPage: (Int) -> Unit = {}) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val view = LocalView.current
    fun hasPermission() = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    var allowed by remember { mutableStateOf(hasPermission()) }
    var requested by rememberSaveable { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    var pulse by remember { mutableStateOf(Pulse()) }
    val beats = pulse.beats
    var missing by remember { mutableStateOf(false) }

    LifecycleResumeEffect(active, allowed) {
        allowed = hasPermission()
        val sensors = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val sensor = if (active && allowed) sensors.getDefaultSensor(Sensor.TYPE_HEART_RATE) else null
        val body = if (sensor != null) sensors.getDefaultSensor(Sensor.TYPE_LOW_LATENCY_OFFBODY_DETECT, true) else null
        missing = active && allowed && sensor == null
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                val value = e.values.firstOrNull() ?: return
                pulse = if (e.sensor.type == Sensor.TYPE_HEART_RATE) pulse.heart(value, e.accuracy) else pulse.wrist(value)
            }
            override fun onAccuracyChanged(s: Sensor?, accuracy: Int) {
                if (s?.type == Sensor.TYPE_HEART_RATE) pulse = pulse.accuracy(accuracy)
            }
        }
        if (sensor != null) sensors.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL)
        if (body != null) sensors.registerListener(listener, body, SensorManager.SENSOR_DELAY_NORMAL)
        // a reading takes a while with nobody touching the screen, so it stays awake, but only for a minute
        val sleepAgain = Runnable { view.keepScreenOn = false }
        if (sensor != null) {
            view.keepScreenOn = true
            view.postDelayed(sleepAgain, KEEP_AWAKE_MS)
        }
        onPauseOrDispose {
            view.removeCallbacks(sleepAgain)
            if (sensor != null) {
                sensors.unregisterListener(listener)
                view.keepScreenOn = false
            }
            pulse = Pulse()
        }
    }

    // the sensor only speaks when the pulse changes, so take a point every second for an even line
    val trace = remember { mutableStateListOf<Int>() }
    LaunchedEffect(active) {
        trace.clear()
        while (active) {
            beats?.let {
                trace.add(it)
                if (trace.size > POINTS) trace.removeAt(0)
            }
            delay(1000)
        }
    }

    // the heart, and below it the graph: swipe up and down, or turn the crown, looping
    val pager = rememberPagerState(initialPage = 3000) { 6000 }
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    var rotary by remember { mutableFloatStateOf(0f) }
    val page = pager.currentPage.mod(2)
    SideEffect { if (active) onPage(page) }
    LaunchedEffect(active) { if (active) focus.requestFocus() }
    VerticalPager(pager, Modifier.fillMaxSize().onRotaryScrollEvent {
        if (!active || !allowed) return@onRotaryScrollEvent false
        rotary += it.verticalScrollPixels
        if (abs(rotary) >= 48f) {
            val next = (pager.targetPage + if (rotary > 0) 1 else -1).coerceIn(0, pager.pageCount - 1)
            rotary = 0f
            scope.launch { pager.animateScrollToPage(next) }
        }
        true
    }.focusRequester(focus).focusable(active), userScrollEnabled = allowed) { virtual ->
        if (virtual.mod(2) == 1 && allowed) {
            PulseScreen(trace)
        } else {
            HeartDial(active && page == 0, allowed, missing, pulse.offWrist, beats) {
                if (requested && activity?.shouldShowRequestPermissionRationale(permission) == false) {
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
                } else {
                    requested = true
                    request.launch(permission)
                }
            }
        }
    }
}

private val face = Color(0xFF3A1219)
private val cheekPink = Color(0xFFFF9FB4)

/** The clay dial both heart screens sit on, in the system colour: lit from the top left, with a pressed groove. */
private fun DrawScope.blushDial() {
    val r = size.minDimension / 2f
    val g = com.bunnyos.Accent.tints(com.bunnyos.Ground.colour)
    drawCircle(Brush.radialGradient(0f to Color(g.lit), 0.6f to Color(g.base), 1f to Color(g.shade),
        center = center - Offset(r * .35f, r * .45f), radius = r * 1.7f), r)
    drawCircle(Brush.radialGradient(0.88f to Color.Transparent, 1f to Color.Black.copy(alpha = .16f), radius = r), r)
    drawCircle(Color(g.shade).copy(alpha = .35f), r * .87f, style = Stroke(r * .035f))
    drawCircle(Color.White.copy(alpha = .35f), r * .87f, center + Offset(0f, r * .022f), style = Stroke(r * .012f))
}

/** Words on the dial, in the colour's own ink. */
private val heartInk get() = com.bunnyos.Ground.inkColor

@Composable
private fun HeartDial(active: Boolean, allowed: Boolean, missing: Boolean, offWrist: Boolean, beats: Int?, onEnable: () -> Unit) {
    val context = LocalContext.current
    val font = remember { FontFamily(Font("fonts/Fredoka.ttf", context.assets)) }
    val heart = remember { Heart3d() }
    val bunny = com.bunnyos.friends.rememberFriendFrames(com.bunnyos.friends.Figure.HEAD, 256)?.firstOrNull()
    val digits = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            typeface = android.graphics.Typeface.Builder(context.assets, "fonts/Fredoka.ttf")
                .setFontVariationSettings("'wght' 700").build()
            textAlign = android.graphics.Paint.Align.CENTER
            color = android.graphics.Color.WHITE
        }
    }
    val small = remember {
        Path().apply {
            Heart3d.OUTLINE.forEachIndexed { i, (x, y) -> if (i == 0) moveTo(x, y) else lineTo(x, y) }
            close()
        }
    }
    // a flick sets it spinning; it runs down and settles facing you
    var angle by remember { mutableFloatStateOf(0f) }
    var speed by remember { mutableFloatStateOf(0f) }
    var held by remember { mutableStateOf(false) }
    LaunchedEffect(active) {
        angle = 0f
        speed = 0f
        var last = withFrameNanos { it }
        while (active) {
            val now = withFrameNanos { it }
            val dt = ((now - last) / 1e9f).coerceAtMost(.05f)
            last = now
            if (held) continue
            if (abs(speed) > 2.5f) {
                angle += speed * dt
                speed *= exp(-1.1f * dt)
            } else {
                val front = round(angle / TURN) * TURN
                speed += ((front - angle) * 40f - speed * 9f) * dt
                angle += speed * dt
            }
        }
    }
    // the heart beats at the measured pace, and slowly while it is still listening
    val beatMs = 60_000 / (beats ?: 50).coerceIn(40, 200)
    // above nought it is squashed wide, below nought stretched tall and off the ground
    var squash = 0f
    var drift = 0f
    var blink = 1f
    if (active) {
        key(beatMs) {
            val beat by rememberInfiniteTransition(label = "heart").animateFloat(0f, 0f, infiniteRepeatable(keyframes {
                durationMillis = beatMs
                0f at 0
                .09f at beatMs / 8
                -.07f at beatMs / 4
                .035f at beatMs * 3 / 8
                0f at beatMs / 2
            }), label = "beat")
            squash = beat
        }
        val idle = rememberInfiniteTransition(label = "idle")
        val round by idle.animateFloat(0f, 1f, infiniteRepeatable(tween(4200, easing = LinearEasing)), label = "drift")
        val lids by idle.animateFloat(1f, 1f, infiniteRepeatable(keyframes {
            durationMillis = 3600
            1f at 3300
            .1f at 3400
            1f at 3500
        }), label = "blink")
        drift = round
        blink = lids
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.TopCenter) {
        val dial = minOf(maxWidth, maxHeight)
        val unit = with(LocalDensity.current) { dial.toSp() } / 200
        val reading = allowed && beats != null
        Canvas(Modifier.size(dial).semantics { if (reading) contentDescription = "$beats beats a minute" }) {
            val d = size.minDimension
            blushDial()
            val c = Offset(d * .48f, d * .47f)
            val w = d * .255f
            floatingHearts(small, drift, squash)

            // the shadow stays on the dial and spreads as the heart squashes onto it
            val floor = Offset(c.x + d * .03f, c.y + w * .99f)
            scale(1f, .16f, pivot = floor) {
                val spread = w * .95f * (1f + squash * 1.5f)
                drawCircle(Brush.radialGradient(listOf(Color.Black.copy(alpha = .24f), Color.Transparent), floor, spread), spread, floor)
            }

            val feet = c + Offset(0f, w * .86f)
            translate(top = minOf(squash, 0f) * w * .7f) {
                scale(1f + squash, 1f - squash, pivot = feet) {
                    peekingBunny(bunny, squash)
                    drawIntoCanvas { heart.draw(it.nativeCanvas, c.x, c.y, w, angle) }

                    /** A piece of the face at ([x], [y]) on the heart, narrowing as it turns away. */
                    fun on(x: Float, y: Float, draw: DrawScope.(Offset) -> Unit) {
                        val (px, py, facing) = heart.onFront(x, y, angle)
                        if (facing < .2f) return
                        val at = c + Offset(px * w, py * w)
                        scale(facing, 1f, pivot = at) { draw(at) }
                    }
                    val eyes = if (reading) -.36f else -.19f
                    for (side in listOf(-1f, 1f)) {
                        on(side * .35f, eyes) { eye ->
                            if (reading) {
                                // smiling shut, to leave the middle to the number
                                drawArc(face, 200f, 140f, false, eye - Offset(w * .1f, w * .04f), Size(w * .2f, w * .16f),
                                    style = Stroke(w * .05f, cap = StrokeCap.Round))
                            } else scale(1f, blink, pivot = eye) {
                                drawOval(face, eye - Offset(w * .11f, w * .13f), Size(w * .22f, w * .26f))
                                drawCircle(Color.White, w * .048f, eye - Offset(w * .03f, w * .05f))
                                drawCircle(Color.White, w * .022f, eye + Offset(w * .04f, w * .055f))
                            }
                        }
                        on(side * .6f, eyes + .21f) { cheek ->
                            scale(1f, .62f, pivot = cheek) {
                                drawCircle(Brush.radialGradient(0f to cheekPink, .55f to cheekPink.copy(alpha = .8f),
                                    1f to Color.Transparent, center = cheek, radius = w * .17f), w * .17f, cheek)
                            }
                        }
                    }
                    if (!reading) on(0f, .02f) { mouth ->
                        val box = Offset(mouth.x - w * .12f, mouth.y - w * .12f)
                        drawArc(face, 0f, 180f, true, box, Size(w * .24f, w * .24f))
                        drawArc(cheekPink, 30f, 120f, false, mouth - Offset(w * .065f, w * .03f), Size(w * .13f, w * .11f))
                    }
                    if (reading && heart.onFront(0f, 0f, angle).third > .15f) {
                        val (x, _, facing) = heart.onFront(0f, .2f, angle)
                        digits.textSize = w * .74f
                        digits.textScaleX = facing
                        drawIntoCanvas { it.nativeCanvas.drawText("$beats", c.x + x * w, c.y + w * .46f, digits) }
                    }
                    bunnyPaws()
                }
            }
        }

        // only the heart itself takes the finger: swipes that start outside it still change screen
        Box(Modifier.offset(x = -dial * .03f, y = dial * .25f).size(width = dial * .52f, height = dial * .44f)
            .pointerInput(Unit) {
                val tracker = VelocityTracker()
                val perPixel = TURN / (size.width * 1.6f)
                detectHorizontalDragGestures(
                    onDragStart = { held = true; speed = 0f; tracker.resetTracking() },
                    onDragEnd = { speed = (tracker.calculateVelocity().x * perPixel).coerceIn(-30f, 30f); held = false },
                    onDragCancel = { held = false },
                ) { change, dx ->
                    change.consume()
                    tracker.addPosition(change.uptimeMillis, change.position)
                    angle += dx * perPixel
                }
            })

        fun words(size: Int, color: Color = heartInk) = TextStyle(color = color, fontFamily = font,
            fontWeight = FontWeight.Bold, fontSize = unit * size)

        if (reading) {
            BasicText("beats a minute", Modifier.offset(y = dial * .765f), style = words(16))
        } else if (allowed) {
            BasicText(when { missing -> "No sensor here"; offWrist -> "Not on a wrist"; else -> "Hold still…" },
                Modifier.offset(y = dial * .755f), style = words(19))
        } else {
            Box(Modifier.offset(y = dial * .705f).sizeIn(minHeight = 48.dp).clickable(role = Role.Button, onClick = onEnable),
                contentAlignment = Alignment.Center) {
                BasicText("Allow sensor", Modifier.clip(CircleShape).background(com.bunnyos.Ground.candyColor)
                    .padding(horizontal = 16.dp, vertical = 6.dp), style = words(15, color = Color(com.bunnyos.Candy.ink(com.bunnyos.Ground.candy))))
            }
        }
    }
}

/** Brings the bunny's shaded cream up to the light of this dial. */
private val lift = ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
    1.1f, 0f, 0f, 0f, 10f,
    0f, 1.09f, 0f, 0f, 8f,
    0f, 0f, 1.08f, 0f, 8f,
    0f, 0f, 0f, 1f, 0f,
)))

/** The bunny's head, looking over the heart's right shoulder; the heart hides the rest. */
private fun DrawScope.peekingBunny(bunny: ImageBitmap?, squash: Float) {
    bunny ?: return
    val d = size.minDimension
    // the chosen Friend's head and ears; its middle sits just above the frame's centre
    val side = d * .232f
    val head = Offset(d * .65f, d * (.215f - squash * .12f))
    rotate(15f - squash * 50f, pivot = head) {
        drawImage(bunny, dstOffset = IntOffset((head.x - side / 2f).roundToInt(), (head.y - side * .561f).roundToInt()),
            dstSize = IntSize(side.roundToInt(), side.roundToInt()), filterQuality = FilterQuality.High)
    }
}

/** Its two paws, holding on over the top of the heart. */
private fun DrawScope.bunnyPaws() {
    val d = size.minDimension
    for ((x, y, lean) in PAWS) {
        val at = Offset(d * x, d * y)
        rotate(lean, pivot = at) {
            val box = Size(d * .048f, d * .062f)
            drawOval(face.copy(alpha = .16f), at - Offset(box.width / 2f, box.height / 2f - d * .007f), box)
            drawOval(Brush.radialGradient(0f to Color(0xFFF6F0E8), 1f to Color(0xFFC9BFB4),
                center = at - Offset(box.width * .2f, box.height * .25f), radius = box.height * .85f),
                at - Offset(box.width / 2f, box.height / 2f), box)
        }
    }
}

private val PAWS = listOf(Triple(.588f, .283f, -8f), Triple(.705f, .3f, 34f))

/** Little clay hearts bobbing round the big one, each puffing up on the beat. */
private fun DrawScope.floatingHearts(shape: Path, drift: Float, squash: Float) {
    val d = size.minDimension
    for ((i, spot) in FLOATERS.withIndex()) {
        val (x, y, big) = spot
        val phase = (drift + i * .27f) * TURN
        val at = Offset(d * x, d * (y + .014f * sin(phase)))
        val half = d * big * (1f + abs(squash) * 2f)
        translate(at.x, at.y) {
            rotate((if (x < .5f) -16f else 16f) + 5f * cos(phase), pivot = Offset.Zero) {
                scale(half, pivot = Offset.Zero) {
                    drawPath(shape, Brush.radialGradient(0f to Color(0xFFFFB9BE), 1f to Color(0xFFF07C8C),
                        center = Offset(-.45f, -.5f), radius = 1.7f))
                    drawCircle(Color.White.copy(alpha = .65f), .16f, Offset(-.55f, -.42f))
                }
            }
        }
    }
}

/** Where the little hearts sit, and their half-widths, as parts of the dial. */
private val FLOATERS = listOf(
    Triple(.13f, .41f, .048f),
    Triple(.22f, .66f, .03f),
    Triple(.28f, .17f, .036f),
    Triple(.835f, .59f, .04f),
)

/** Below the heart: the last minute as a line, with its lowest and highest. */
@Composable
private fun PulseScreen(trace: List<Int>) {
    val context = LocalContext.current
    val font = remember { FontFamily(Font("fonts/Fredoka.ttf", context.assets)) }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.TopCenter) {
        val dial = minOf(maxWidth, maxHeight)
        val unit = with(LocalDensity.current) { dial.toSp() } / 200
        fun words(size: Int, bold: Boolean = false) = TextStyle(color = heartInk, fontFamily = font,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, fontSize = unit * size)
        Canvas(Modifier.size(dial)) { blushDial() }
        BasicText("Last minute", Modifier.offset(y = dial * .15f), style = words(17, bold = true))
        PulseLine(trace, Modifier.offset(y = dial * .33f).size(width = dial * .76f, height = dial * .34f))
        BasicText(if (trace.isEmpty()) "Listening…" else "${trace.min()} low   ${trace.max()} high",
            Modifier.offset(y = dial * .73f), style = words(15))
    }
}

/** The last minute of the pulse, newest at the right. */
@Composable
private fun PulseLine(trace: List<Int>, modifier: Modifier) {
    Canvas(modifier.semantics { contentDescription = "Pulse over the last minute" }) {
        val thick = size.height * .05f
        drawLine(ink.copy(alpha = .10f), Offset(0f, size.height), Offset(size.width, size.height), thick / 2, StrokeCap.Round)
        if (trace.isEmpty()) return@Canvas
        // at least 20 beats from top to bottom, so a steady pulse does not look like a mountain range
        val low = trace.min()
        val high = trace.max()
        val span = maxOf(20, high - low + 6).toFloat()
        val base = (low + high) / 2f - span / 2f
        fun point(i: Int) = Offset(
            size.width - (trace.lastIndex - i) * size.width / (POINTS - 1),
            size.height - (trace[i] - base) / span * size.height,
        )
        val line = Path().apply {
            moveTo(point(0).x, point(0).y)
            for (i in 1..trace.lastIndex) lineTo(point(i).x, point(i).y)
        }
        val fill = Path().apply {
            addPath(line)
            lineTo(size.width, size.height)
            lineTo(point(0).x, size.height)
            close()
        }
        // the line is in the Friend's candy, so it shows on every system colour (a red line vanished on Cherry)
        val pen = com.bunnyos.Ground.candyColor
        drawPath(fill, Brush.verticalGradient(listOf(pen.copy(alpha = .35f), Color.Transparent)))
        drawPath(line, pen, style = Stroke(thick, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(pen, thick * 1.3f, point(trace.lastIndex))
        drawCircle(Color.White, thick * .5f, point(trace.lastIndex))
    }
}
