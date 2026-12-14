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
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.bunnyos.R
import com.bunnyos.face.ClockDial
import com.bunnyos.face.ClockPalette
import com.bunnyos.steps.drawStepNumber
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private val ink = Color(ClockPalette.INK)
private val accent = Color(ClockPalette.ORANGE)
private const val permission = Manifest.permission.BODY_SENSORS
/** One point a second: the line shows the last minute. */
private const val POINTS = 60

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

@Composable
private fun HeartDial(active: Boolean, allowed: Boolean, missing: Boolean, beats: Int?, onEnable: () -> Unit) {
    val context = LocalContext.current
    val font = remember { FontFamily(Font("fonts/Fredoka.ttf", context.assets)) }
    val clock = remember { ClockDial() }
    val puffy = ImageBitmap.imageResource(R.drawable.heart_puffy)
    // the heart beats at the measured pace, and slowly while it is still listening
    val beatMs = 60_000 / (beats ?: 50).coerceIn(40, 200)
    val pulse = if (active) {
        val moving by key(beatMs) {
            rememberInfiniteTransition(label = "heart").animateFloat(1f, 1f, infiniteRepeatable(keyframes {
                durationMillis = beatMs
                1f at 0 using LinearEasing
                1.14f at beatMs / 7
                1f at beatMs * 2 / 7
                1.07f at beatMs * 3 / 7
                1f at beatMs * 4 / 7
            }), label = "beat")
        }
        moving
    } else 1f

    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.TopCenter) {
        val dial = minOf(maxWidth, maxHeight)
        val unit = with(LocalDensity.current) { dial.toSp() } / 200
        Canvas(Modifier.size(dial)) {
            val d = size.minDimension
            drawIntoCanvas { clock.drawDial(it.nativeCanvas, d, 0f, 0f) }
            val c = Offset(d * .5f, d * .31f)
            val w = d * .17f
            // the shadow stays on the dial and tightens as the heart swells towards you
            val floor = Offset(c.x, c.y + w * 1.08f)
            scale(1f, .2f, pivot = floor) {
                val spread = w * .95f * (2f - pulse)
                drawCircle(Brush.radialGradient(listOf(ink.copy(alpha = .28f), Color.Transparent), floor, spread), spread, floor)
            }
            scale(pulse, pivot = c) {
                // the picture is 420 square, with the heart's centre at (210, 205) and 168 to one w
                val px = w / 168f
                drawImage(puffy, dstOffset = IntOffset((c.x - 210 * px).roundToInt(), (c.y - 205 * px).roundToInt()),
                    dstSize = IntSize((420 * px).roundToInt(), (420 * px).roundToInt()))
                for (side in listOf(-1f, 1f)) {
                    val eye = c + Offset(side * w * .36f, w * .02f)
                    drawCircle(Color(0xFF8E1420).copy(alpha = .35f), w * .13f, eye + Offset(0f, w * .015f))
                    drawCircle(ink, w * .105f, eye)
                    drawCircle(Color.White, w * .04f, eye - Offset(w * .03f, w * .035f))
                }
            }
        }

        fun words(size: Int, bold: Boolean = false) = TextStyle(color = ink, fontFamily = font,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, fontSize = unit * size)

        if (allowed && beats != null) {
            Canvas(Modifier.offset(y = dial * .51f).fillMaxWidth().height(dial * .25f)
                .semantics { contentDescription = "$beats beats a minute" }) {
                drawStepNumber(clock, dial.toPx(), beats.toString(), 1f)
            }
            BasicText("beats a minute", Modifier.offset(y = dial * .77f), style = words(13))
        } else {
            Column(Modifier.offset(y = dial * .55f).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                BasicText("Heart rate", style = words(20, bold = true))
                if (allowed) {
                    BasicText(if (missing) "No sensor here" else "Hold still…", style = words(15))
                } else {
                    Box(Modifier.sizeIn(minHeight = 48.dp).clickable(role = Role.Button, onClick = onEnable),
                        contentAlignment = Alignment.Center) {
                        BasicText("Allow sensor", Modifier.clip(CircleShape).background(accent)
                            .padding(horizontal = 18.dp, vertical = 8.dp), style = words(19, bold = true))
                    }
                }
            }
        }
    }
}

/** Below the heart: the last minute as a line, with its lowest and highest. */
@Composable
private fun PulseScreen(trace: List<Int>) {
    val context = LocalContext.current
    val font = remember { FontFamily(Font("fonts/Fredoka.ttf", context.assets)) }
    val clock = remember { ClockDial() }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.TopCenter) {
        val dial = minOf(maxWidth, maxHeight)
        val unit = with(LocalDensity.current) { dial.toSp() } / 200
        fun words(size: Int, bold: Boolean = false) = TextStyle(color = ink, fontFamily = font,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, fontSize = unit * size)
        Canvas(Modifier.size(dial)) { drawIntoCanvas { clock.drawDial(it.nativeCanvas, size.minDimension, 0f, 0f) } }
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
