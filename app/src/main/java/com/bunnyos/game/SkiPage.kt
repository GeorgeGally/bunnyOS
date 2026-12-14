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
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import com.bunnyos.face.rememberFrames
import com.bunnyos.pages.PageContext
import kotlin.math.sin

/** The best downhill so far, kept on the watch. Nothing leaves it. */
internal class SkiStore(context: Context) {
    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences("ski", Context.MODE_PRIVATE)

    var best: Int
        get() = prefs.getInt(BEST, 0)
        set(v) { prefs.edit().putInt(BEST, v.coerceAtLeast(0)).apply() }

    private companion object {
        const val BEST = "best"
    }
}

/**
 * The downhill's state, shared so the crown can steer it from the pager and a run survives the page
 * leaving composition. A crash banks the score as the best.
 */
internal object SkiWorld {
    val game = SkiGame()
    val scene = SkiScene(game)
    private var store: SkiStore? = null
    private var lastPhase = SkiPhase.HOME

    fun init(context: Context) {
        if (store != null) return
        val s = SkiStore(context)
        store = s
        scene.loadArt(context.resources)
        scene.best = s.best
        scene.onStart = { game.start() }
    }

    fun update(dt: Float) {
        game.update(dt)
        if (game.phase == SkiPhase.CRASHED && lastPhase != SkiPhase.CRASHED) {
            scene.haptic(true)
            scene.burst(game.x)
            val best = store?.best ?: 0
            if (game.score > best) {
                store?.best = game.score
                scene.best = game.score
            }
        }
        lastPhase = game.phase
        scene.update(dt)
    }

    fun scroll(dir: Int) = scene.scroll(dir)

    /** Debug staging for screenshots: `--es ski home|play|crash`. */
    fun debugStage(name: String) {
        if (name == "home") { game.goHome(); lastPhase = SkiPhase.HOME; return }
        game.start(7L)
        game.godMode = name == "play"
        var t = 0f
        while (t < 12f && game.phase == SkiPhase.PLAYING) {
            game.steerTo(0.5f + 0.26f * sin(t * 0.85f))
            game.update(0.016f)
            scene.update(0.016f)
            t += 0.016f
        }
        if (name == "crash") {
            game.godMode = false
            game.trees.add(SkiTree(game.x, game.distance + 0.001f, 1f))
            var burn = 0f
            while (game.crashT < 1.5f && burn < 2f) { game.update(0.016f); scene.update(0.016f); burn += 0.016f }
        }
        lastPhase = game.phase
    }
}

@Composable
internal fun SkiPage(ctx: PageContext) {
    val context = LocalContext.current
    val view = LocalView.current
    SkiWorld.init(context)
    val scene = SkiWorld.scene
    scene.haptic = { strong ->
        view.performHapticFeedback(if (strong) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.CLOCK_TICK)
    }

    val tilt = rememberTilt(ctx.active) { SkiWorld.game.seed }
    DisposableEffect(ctx.active) {
        onDispose { view.keepScreenOn = false }
    }
    val frame = rememberFrames(ctx.active) { dt ->
        SkiWorld.game.tilt(tilt.x, dt)
        SkiWorld.update(dt)
        // tilting never touches the screen, so it must not go to sleep mid-run
        view.keepScreenOn = SkiWorld.game.phase == SkiPhase.PLAYING
    }
    Canvas(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val w = size.width.toFloat()
                    val playing = SkiWorld.game.phase == SkiPhase.PLAYING
                    if (playing) scene.down(down.position.x / w)
                    var moved = 0f
                    var pos = down.position
                    var pressed = true
                    while (pressed) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (change.positionChanged()) {
                            moved += (change.position - pos).getDistance()
                            pos = change.position
                            if (SkiWorld.game.phase == SkiPhase.PLAYING) {
                                scene.drag(pos.x / w)
                                change.consume()
                            }
                        }
                        pressed = change.pressed
                    }
                    if (moved < w * 0.04f) scene.tap()
                }
            }
    ) {
        @Suppress("UNUSED_EXPRESSION") frame
        scene.draw(this)
    }
}
