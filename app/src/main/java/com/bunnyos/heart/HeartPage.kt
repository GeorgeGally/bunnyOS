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
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.scale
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
import com.bunnyos.face.ClockPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.round
import kotlin.math.roundToInt

private val ink = Color(ClockPalette.INK)
private val accent = Color(ClockPalette.ORANGE)
private const val permission = Manifest.permission.BODY_SENSORS
/** One point a second: the line shows the last minute. */
private const val POINTS = 60
private const val TURN = 6.2831855f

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
    var beats by remember { mutableStateOf<Int?>(null) }
    var missing by remember { mutableStateOf(false) }

    LifecycleResumeEffect(active, allowed) {
        allowed = hasPermission()
        val sensors = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val sensor = if (active && allowed) sensors.getDefaultSensor(Sensor.TYPE_HEART_RATE) else null
        missing = active && allowed && sensor == null
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                // no contact and unreliable readings come through as numbers too
                val good = e.accuracy > SensorManager.SENSOR_STATUS_UNRELIABLE && e.values[0] > 0f
                beats = if (good) e.values[0].roundToInt() else null
            }
            override fun onAccuracyChanged(s: Sensor?, accuracy: Int) {
                if (accuracy <= SensorManager.SENSOR_STATUS_UNRELIABLE) beats = null
            }
        }
        if (sensor != null) sensors.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL)
        // a reading takes a while with nobody touching the screen, so it must stay awake
        if (sensor != null) view.keepScreenOn = true
        onPauseOrDispose {
            if (sensor != null) {
                sensors.unregisterListener(listener)
                view.keepScreenOn = false
            }
            beats = null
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
            HeartDial(active && page == 0, allowed, missing, beats) {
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

private val plum = Color(0xFF6E2531)
private val blush = Color(0xFFFFF1EC)
private val rose = Color(0xFFF7C6C4)

/** The pink clay dial both heart screens sit on: lit from the top left, with a pressed groove. */
private fun DrawScope.blushDial() {
    val r = size.minDimension / 2f
    drawCircle(Brush.radialGradient(0f to blush, 0.6f to Color(0xFFFCE0DC), 1f to rose,
        center = center - Offset(r * .35f, r * .45f), radius = r * 1.7f), r)
    drawCircle(Brush.radialGradient(0.88f to Color.Transparent, 1f to plum.copy(alpha = .22f), radius = r), r)
    drawCircle(plum.copy(alpha = .07f), r * .87f, style = Stroke(r * .035f))
    drawCircle(Color.White.copy(alpha = .75f), r * .87f, center + Offset(0f, r * .022f), style = Stroke(r * .012f))
}

@Composable
private fun HeartDial(active: Boolean, allowed: Boolean, missing: Boolean, beats: Int?, onEnable: () -> Unit) {
    val context = LocalContext.current
    val font = remember { FontFamily(Font("fonts/Fredoka.ttf", context.assets)) }
    val heart = remember { Heart3d() }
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
    var pulse = 1f
    var ripple = 0f
    if (active) key(beatMs) {
        val moving = rememberInfiniteTransition(label = "heart")
        val beat by moving.animateFloat(1f, 1f, infiniteRepeatable(keyframes {
            durationMillis = beatMs
            1f at 0 using LinearEasing
            1.08f at beatMs / 7
            1f at beatMs * 2 / 7
            1.04f at beatMs * 3 / 7
            1f at beatMs * 4 / 7
        }), label = "beat")
        val spread by moving.animateFloat(0f, 1f, infiniteRepeatable(tween(beatMs * 3, easing = LinearEasing)), label = "ripple")
        pulse = beat
        ripple = spread
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.TopCenter) {
        val dial = minOf(maxWidth, maxHeight)
        val unit = with(LocalDensity.current) { dial.toSp() } / 200
        Canvas(Modifier.size(dial)) {
            val d = size.minDimension
            blushDial()
            val c = Offset(d * .5f, d * .435f)
            val w = d * .27f
            // soft rings leave the heart, one for each beat
            if (active) repeat(3) { i ->
                val t = (ripple + i / 3f) % 1f
                drawCircle(Color(0xFFE8566A).copy(alpha = .22f * (1f - t)), d * (.2f + .24f * t), c, style = Stroke(d * .018f * (1f - t * .5f)))
            }
            // the shadow stays on the dial and tightens as the heart swells towards you
            val floor = Offset(c.x, c.y + w * 1.04f)
            scale(1f, .18f, pivot = floor) {
                val spread = w * .85f * (2f - pulse)
                drawCircle(Brush.radialGradient(listOf(plum.copy(alpha = .34f), Color.Transparent), floor, spread), spread, floor)
            }
            scale(pulse, pivot = c) {
                drawIntoCanvas { heart.draw(it.nativeCanvas, c.x, c.y, w, angle) }
                // a face while it listens; the number takes its place
                if (beats == null) {
                    for (side in listOf(-1f, 1f)) {
                        val (x, y, facing) = heart.onFront(side * .34f, -.05f, angle)
                        if (facing < .2f) continue
                        val eye = c + Offset(x * w, y * w)
                        scale(facing, 1f, pivot = eye) {
                            drawCircle(ink, w * .085f, eye)
                            drawCircle(Color.White, w * .032f, eye - Offset(w * .025f, w * .028f))
                        }
                    }
                    val (x, y, facing) = heart.onFront(0f, .08f, angle)
                    if (facing >= .2f) {
                        val mouth = c + Offset(x * w, y * w)
                        scale(facing, 1f, pivot = mouth) {
                            drawArc(ink, 25f, 130f, false, mouth - Offset(w * .13f, w * .1f), Size(w * .26f, w * .2f),
                                style = Stroke(w * .045f, cap = StrokeCap.Round))
                        }
                    }
                }
            }
        }

        // only the heart itself takes the finger: swipes that start outside it still change screen
        Box(Modifier.offset(y = dial * .22f).size(width = dial * .52f, height = dial * .44f)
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

        fun words(size: Int, bold: Boolean = false, color: Color = plum) = TextStyle(color = color, fontFamily = font,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, fontSize = unit * size)

        if (allowed && beats != null) {
            Box(Modifier.offset(y = dial * .245f).fillMaxWidth().height(dial * .34f)
                .graphicsLayer {
                    val (x, _, facing) = heart.onFront(0f, 0f, angle)
                    scaleX = pulse * facing.coerceAtLeast(0f)
                    scaleY = pulse
                    translationX = x * dial.toPx() * .27f
                    alpha = ((facing - .15f) * 3f).coerceIn(0f, 1f)
                }, contentAlignment = Alignment.Center) {
                BasicText("$beats", Modifier.semantics { contentDescription = "$beats beats a minute" },
                    style = words(50, bold = true, color = Color.White).copy(
                        shadow = Shadow(Color(0xFF8E1420).copy(alpha = .55f), Offset(0f, 5f), 10f)))
            }
            BasicText("beats a minute", Modifier.offset(y = dial * .765f), style = words(16, bold = true))
        } else if (allowed) {
            BasicText(if (missing) "No sensor here" else "Hold still…",
                Modifier.offset(y = dial * .755f), style = words(19, bold = true))
        } else {
            Box(Modifier.offset(y = dial * .72f).sizeIn(minHeight = 48.dp).clickable(role = Role.Button, onClick = onEnable),
                contentAlignment = Alignment.Center) {
                BasicText("Allow sensor", Modifier.clip(CircleShape).background(plum)
                    .padding(horizontal = 18.dp, vertical = 8.dp), style = words(18, bold = true, color = blush))
            }
        }
    }
}

/** Below the heart: the last minute as a line, with its lowest and highest. */
@Composable
private fun PulseScreen(trace: List<Int>) {
    val context = LocalContext.current
    val font = remember { FontFamily(Font("fonts/Fredoka.ttf", context.assets)) }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.TopCenter) {
        val dial = minOf(maxWidth, maxHeight)
        val unit = with(LocalDensity.current) { dial.toSp() } / 200
        fun words(size: Int, bold: Boolean = false) = TextStyle(color = plum, fontFamily = font,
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
        drawPath(fill, Brush.verticalGradient(listOf(Color(0xFFE8433B).copy(alpha = .28f), Color.Transparent)))
        drawPath(line, Color(0xFFE8433B), style = Stroke(thick, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(Color(0xFFE8433B), thick * 1.3f, point(trace.lastIndex))
        drawCircle(Color.White, thick * .5f, point(trace.lastIndex))
    }
}
