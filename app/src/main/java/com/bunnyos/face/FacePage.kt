package com.bunnyos.face

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import android.content.pm.ApplicationInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import com.bunnyos.location.rememberResumed
import com.bunnyos.pages.PageContext
import java.time.LocalTime

/**
 * Process-wide creature, so it keeps its mood while moving between apps.
 * `hourOverride` lets adb stage a time of day for screenshots (see MainActivity).
 */
object FaceWorld {
    val brain = FaceBrain()
    val tilt = TiltEyes()
    val renderer = FaceRenderer()
    var hourOverride: Float? = null

    fun hourNow(): Float = hourOverride ?: LocalTime.now().let { it.hour + it.minute / 60f }
}

/** A frame clock for a page: ticks the creature while the page is active and returns the frame time. */
@Composable
internal fun rememberFrames(active: Boolean, onFrame: (dt: Float) -> Unit): Long {
    var frame by remember { mutableLongStateOf(0L) }
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                val dt = if (last == 0L) 0.016f else ((now - last) / 1e9f).coerceAtMost(0.05f)
                last = now
                onFrame(dt)
                frame = now
            }
        }
    }
    return frame
}

/**
 * The home face. Taps, double taps, long presses and a finger to follow are the page's own;
 * crown and vertical swipes step through expressions (wired by the page registry).
 */
@Composable
fun FacePage(ctx: PageContext) {
    val brain = FaceWorld.brain
    val tilt = FaceWorld.tilt
    TiltSensor(ctx.active && rememberResumed())
    val frame = rememberFrames(ctx.active) { dt ->
        brain.hour = FaceWorld.hourNow()
        tilt.step(dt)
        brain.tilt(tilt.x, tilt.y)
        brain.update(dt)
    }

    Canvas(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                // Eyes follow the finger. Observe only; never consume, so swipes still work.
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent(PointerEventPass.Initial)
                        val p = e.changes.firstOrNull() ?: continue
                        if (p.pressed) brain.touch(p.position.x / size.width * 2f - 1f, p.position.y / size.height * 2f - 1f)
                        else brain.release()
                    }
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        tryAwaitRelease()
                        brain.longPressEnd()
                    },
                    onTap = { pos ->
                        val nx = pos.x / size.width * 2f - 1f
                        val ny = pos.y / size.height * 2f - 1f
                        brain.tap(brain.eyeAt(nx, ny, FaceWorld.renderer.scene.layout))
                    },
                    onDoubleTap = { brain.doubleTap() },
                    onLongPress = { brain.longPressStart() },
                )
            }
    ) {
        @Suppress("UNUSED_EXPRESSION") frame
        drawIntoCanvas { c -> FaceWorld.renderer.draw(c.nativeCanvas, size.minDimension, brain) }
    }
}

/**
 * The accelerometer behind the eyes, at game rate, registered only while the face page is the
 * visible page and the app is in front. Ambient mode swaps the pages for the low-power clock,
 * which disposes this, so the sleeping watch face never runs the sensor.
 */
@Composable
private fun TiltSensor(on: Boolean) {
    val context = LocalContext.current
    DisposableEffect(on) {
        val sm = context.getSystemService(SensorManager::class.java)
        val sensor = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (!on || sm == null || sensor == null) return@DisposableEffect onDispose {}
        val tilt = FaceWorld.tilt
        val brain = FaceWorld.brain
        val debug = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        val listener = object : SensorEventListener {
            private var last = 0L
            private var logged = 0L
            override fun onSensorChanged(e: SensorEvent) {
                val dt = if (last == 0L) 0.02f else ((e.timestamp - last) / 1e9f).coerceIn(0.001f, 0.2f)
                last = e.timestamp
                when (tilt.sample(e.values[0], e.values[1], e.values[2], dt)) {
                    TiltEyes.Event.JOLT -> { brain.jolt(); Log.i(TAG, "jolt") }
                    TiltEyes.Event.SHAKE -> { brain.shake(); Log.i(TAG, "shake") }
                    TiltEyes.Event.NONE -> Unit
                }
                if (debug && e.timestamp - logged > 500_000_000L) {
                    logged = e.timestamp
                    Log.d(TAG, "accel=(%.2f, %.2f, %.2f) pull=(%.2f, %.2f) eyes=(%.2f, %.2f) gaze=(%.2f, %.2f)".format(
                        e.values[0], e.values[1], e.values[2], tilt.pullX, tilt.pullY, tilt.x, tilt.y, brain.gazeX, brain.gazeY))
                }
            }
            override fun onAccuracyChanged(s: Sensor?, accuracy: Int) {}
        }
        sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
        Log.i(TAG, "accelerometer on")
        onDispose {
            sm.unregisterListener(listener)
            tilt.reset()
            brain.tilt(0f, 0f)
            Log.i(TAG, "accelerometer off")
        }
    }
}

private const val TAG = "bunnyOS.tilt"
