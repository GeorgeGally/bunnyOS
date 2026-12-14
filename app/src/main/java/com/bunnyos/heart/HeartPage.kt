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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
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
import kotlin.math.roundToInt

private val ink = Color(ClockPalette.INK)
private val accent = Color(ClockPalette.ORANGE)
private const val permission = Manifest.permission.BODY_SENSORS

/** The pulse, read from the wrist only while this screen is showing. Nothing is stored or sent. */
@Composable
internal fun HeartPage(active: Boolean) {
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

    HeartDial(active, allowed, missing, beats) {
        if (requested && activity?.shouldShowRequestPermissionRationale(permission) == false) {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
        } else {
            requested = true
            request.launch(permission)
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
