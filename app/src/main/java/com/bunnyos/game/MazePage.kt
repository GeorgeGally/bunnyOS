package com.bunnyos.game

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.bunnyos.pages.PageContext

internal object MazeWorld {
    val game = MazeGame()
    var revision by mutableIntStateOf(0)
        private set

    /** Counts rounds begun by hand, so each takes a fresh reading of "level". */
    var rounds = 0
        private set

    fun start() {
        rounds++
        game.start()
        revision++
    }

    /** Stage real moves so the preview uses the same board, collisions and trail as play. */
    fun debugStage(name: String) {
        when (name) {
            "home" -> game.home()
            "play", "won" -> {
                game.start(11L)
                val seen = mutableSetOf(game.cell)
                while (game.phase == MazePhase.SOLVING) {
                    val next = MazeWay.entries.filter { game.open(game.cell, it) }
                        .map { game.cell.neighbor(it) }.firstOrNull { it !in seen }
                        ?: game.trail.getOrNull(game.trail.lastIndex - 1) ?: break
                    seen.add(next)
                    game.rollTo(next)
                    game.update(0.2f)
                    if (name == "play" && game.trail.size >= 8) break
                }
            }
            else -> return
        }
        revision++
    }

    fun rollTo(target: MazeCell): Boolean {
        if (!game.rollTo(target)) return false
        revision++
        return true
    }
}

/** The pull across the screen since the watch was first held still for this round. */
private class Tilt {
    var x = 0f
    var y = 0f
}

/**
 * Reads gravity while the page is showing. The first reading of a round is "level", so the maze
 * starts at rest however the watch is being held.
 */
@Composable
private fun rememberTilt(active: Boolean): Tilt {
    val context = LocalContext.current
    val tilt = remember { Tilt() }
    LifecycleResumeEffect(active) {
        val sensors = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val sensor = sensors.getDefaultSensor(Sensor.TYPE_GRAVITY)
            ?: sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        var level: FloatArray? = null
        var seen = MazeWorld.rounds
        var since = 0L
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                if (seen != MazeWorld.rounds) { seen = MazeWorld.rounds; level = null; since = 0L }
                // the tap that starts a round knocks the watch, so wait for it to settle
                if (since == 0L) since = e.timestamp
                if (level == null && e.timestamp - since < 350_000_000L) return
                val base = level ?: floatArrayOf(e.values[0], e.values[1]).also { level = it }
                // the sensor reads the push back against gravity: downhill is -x, and +y on screen
                tilt.x = -(e.values[0] - base[0])
                tilt.y = e.values[1] - base[1]
            }
            override fun onAccuracyChanged(s: Sensor?, accuracy: Int) {}
        }
        if (active && sensor != null) sensors.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
        onPauseOrDispose {
            sensors.unregisterListener(listener)
            tilt.x = 0f
            tilt.y = 0f
        }
    }
    return tilt
}

@Composable
internal fun MazePage(ctx: PageContext) {
    val context = LocalContext.current
    val view = LocalView.current
    val game = MazeWorld.game
    val scene = remember { game.length = MazeDial::length; MazeScene(game, context) }
    val prefs = remember { context.getSharedPreferences("maze", Context.MODE_PRIVATE) }
    var best by remember { mutableIntStateOf(prefs.getInt("best", 0)) }
    var frame by remember { mutableIntStateOf(0) }
    val revision = MazeWorld.revision
    val playing = ctx.active && game.phase != MazePhase.HOME
    val tilt = rememberTilt(ctx.active)
    DisposableEffect(playing) {
        // tilting never touches the screen, so it must not go to sleep mid-maze
        view.keepScreenOn = playing
        onDispose { view.keepScreenOn = false }
    }
    LaunchedEffect(ctx.active, revision) {
        if (!ctx.active || game.phase == MazePhase.HOME) return@LaunchedEffect
        var previous = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val step = ((now - previous) / 1e9f).coerceAtMost(0.05f)
            val at = game.cell
            val rolled = game.roll(step, tilt.x, tilt.y, MazeDial::direction)
            if (game.cell != at) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            val moving = rolled || game.heading != null || game.phase == MazePhase.ARRIVED
            val solved = game.solved
            game.update(((now - previous) / 1e9f).coerceAtMost(0.1f))
            previous = now
            if (game.solved > solved) {
                // a little drum roll on the wrist: three taps and a long one
                context.getSystemService(Vibrator::class.java)?.vibrate(
                    VibrationEffect.createWaveform(longArrayOf(0, 60, 80, 60, 80, 60, 120, 260), -1))
                if (game.solved > best) {
                    best = game.solved
                    prefs.edit().putInt("best", best).apply()
                }
            }
            if (moving) frame++
        }
    }
    Canvas(Modifier.fillMaxSize()
        .semantics {
            contentDescription = "Maze. Tilt the watch, or tap a passage, to roll the marble to the smiling star."
            if (game.phase == MazePhase.HOME) onClick("Play Maze") { MazeWorld.start(); true }
        }
        .pointerInput(ctx.active) {
            if (!ctx.active) return@pointerInput
            detectTapGestures { pos ->
                if (game.phase == MazePhase.HOME) {
                    MazeWorld.start()
                } else {
                    val s = minOf(size.width, size.height)
                    val x = (pos.x - (size.width - s) / 2f) * MazeDial.SIZE / s
                    val y = (pos.y - (size.height - s) / 2f) * MazeDial.SIZE / s
                    if (MazeDial.hit(x, y)?.let(MazeWorld::rollTo) == true)
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
            }
        }) {
        @Suppress("UNUSED_EXPRESSION") frame
        @Suppress("UNUSED_EXPRESSION") revision
        drawIntoCanvas { scene.draw(it.nativeCanvas, size.width, size.height, best) }
    }
}
