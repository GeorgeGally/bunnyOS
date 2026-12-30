package com.bunnyos.game

import android.content.Context
import android.content.SharedPreferences
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import com.bunnyos.face.rememberFrames
import com.bunnyos.pages.PageContext

/** The race's state, shared so the crown can steer it and a run survives the page leaving. */
internal object RaceWorld {
    val game = RaceGame()
    val scene = RaceScene(game)
    private var store: SharedPreferences? = null
    private var lastPhase = CircuitPhase.HOME

    fun init(context: Context) {
        if (store != null) return
        val prefs = context.applicationContext.getSharedPreferences("race", Context.MODE_PRIVATE)
        scene.loadArt(context.resources)
        store = prefs
        // Previous records used 60 points per screen. The new scale awards 2.5.
        scene.best = prefs.getInt(BEST, prefs.getInt("best", 0) / 24)
        scene.onStart = { game.start() }
    }

    fun update(dt: Float) {
        game.update(dt)
        if (game.phase == CircuitPhase.CRASHED && lastPhase != CircuitPhase.CRASHED) {
            scene.crash()
            bank(game.score)
        }
        lastPhase = game.phase
        scene.update()
    }

    /** Out of the race mid-run: what she scored still counts for the best, then back to the start. */
    fun quit() {
        if (game.phase == CircuitPhase.PLAYING) bank(game.score)
        game.quit()
        lastPhase = game.phase
    }

    private fun bank(score: Int) {
        if (score > scene.best) {
            scene.best = score
            store?.edit()?.putInt(BEST, score)?.apply()
        }
    }

    fun scroll(dir: Int) = scene.scroll(dir)

    /** Debug staging for screenshots: `--es race home|play|crash`. */
    fun debugStage(name: String) {
        when (name) {
            "home" -> game.home()
            "play" -> {
                game.start(7L)
                game.ghost = true
                var t = 0f
                while (t < 21f) {
                    game.steerTo(0.5f + 0.13f * kotlin.math.sin(t * 0.9f))
                    game.update(0.016f)
                    scene.update()
                    t += 0.016f
                }
            }
            "crash" -> {
                game.start(7L)
                game.ghost = true
                var t = 0f
                while (t < 6f) {
                    game.steerTo(0.5f + 0.1f * kotlin.math.sin(t))
                    game.update(0.016f)
                    scene.update()
                    t += 0.016f
                }
                game.forceCrash()
                repeat(30) { game.update(0.016f); scene.update() }
            }
            else -> return
        }
        lastPhase = game.phase
    }

    private const val BEST = "best_ten_metres"
}

@Composable
internal fun RacePage(ctx: PageContext) {
    val context = LocalContext.current
    val view = LocalView.current
    RaceWorld.init(context)
    val scene = RaceWorld.scene
    scene.haptic = { strong ->
        view.performHapticFeedback(if (strong) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.CLOCK_TICK)
    }

    val tilt = rememberTilt(ctx.active) { RaceWorld.game.seed }
    DisposableEffect(ctx.active) {
        onDispose {
            view.keepScreenOn = false
            // the captain: "hard to go out of it unless u crash". Off screen mid-run (the crown pressed, another
            // page) the run ends, so the race never waits frozen with the stack locked
            if (ctx.active) RaceWorld.quit()
        }
    }
    val frame = rememberFrames(ctx.active) { dt ->
        RaceWorld.game.tilt(tilt.x, dt)
        RaceWorld.update(dt)
        // tilting never touches the screen, so it must not go to sleep mid-run
        view.keepScreenOn = RaceWorld.game.phase == CircuitPhase.PLAYING
    }
    Canvas(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val width = size.width.toFloat()
                    val driving = RaceWorld.game.phase == CircuitPhase.PLAYING
                    val from = RaceWorld.game.targetX
                    var tap = true
                    var last = down.position
                    do {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        val d = change.position - down.position
                        if (change.position.x != last.x && driving) {
                            scene.drag(from + d.x / width)
                            change.consume()
                        }
                        last = change.position
                        // a swipe any way is never a tap: after a crash a swipe up or down pages the stack, not a restart
                        if (kotlin.math.hypot(d.x, d.y) > width * 0.04f) tap = false
                        if (!change.pressed) {
                            if (tap && !driving) scene.tap()
                            // while driving, a clear swipe up or down leaves the race for the next game
                            if (driving && RaceExit.isExit(d.x, d.y, width)) {
                                RaceWorld.quit()
                                GamesWorld.scroll(if (d.y < 0) 1 else -1, fromSwipe = true)
                            }
                        }
                    } while (change.pressed)
                }
            }
    ) {
        @Suppress("UNUSED_EXPRESSION") frame
        scene.draw(this)
    }
}

/** A swipe that leaves the race while steering: mostly up or down and long enough not to be a wobbly steer. */
internal object RaceExit {
    /** In screen widths. */
    const val FAR = 0.2f

    fun isExit(dx: Float, dy: Float, width: Float) = kotlin.math.abs(dy) > width * FAR && kotlin.math.abs(dy) > 2f * kotlin.math.abs(dx)
}
