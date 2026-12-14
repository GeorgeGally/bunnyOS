package com.bunnyos.game

import android.content.Context
import android.content.SharedPreferences
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import com.bunnyos.face.rememberFrames
import com.bunnyos.pages.PageContext

/** The hurdles' state, shared so a race survives the page leaving composition. */
internal object HurdleWorld {
    val game = HurdleGame()
    val scene = HurdleScene(game)
    private var store: SharedPreferences? = null
    private var lastPhase = HurdlePhase.HOME

    fun init(context: Context) {
        if (store != null) return
        val prefs = context.applicationContext.getSharedPreferences("hurdles", Context.MODE_PRIVATE)
        store = prefs
        scene.loadRunners(context.resources)
        scene.best = prefs.getInt(BEST, 0)
        scene.onStart = { game.start() }
    }

    fun update(dt: Float) {
        game.update(dt)
        if (game.phase == HurdlePhase.CRASHED && lastPhase != HurdlePhase.CRASHED) {
            scene.haptic(true)
            if (game.cleared > scene.best) {
                scene.best = game.cleared
                store?.edit()?.putInt(BEST, game.cleared)?.apply()
            }
        }
        lastPhase = game.phase
    }

    /** Debug staging for screenshots: `--es hurdle home|play|crash`. */
    fun debugStage(name: String) {
        when (name) {
            "home" -> game.home()
            "play" -> {
                game.start(7L)
                var t = 0f
                while (t < 5.5f) {
                    leapInTime()
                    game.update(0.016f)
                    t += 0.016f
                }
            }
            "crash" -> {
                game.start(7L)
                var t = 0f
                while (game.phase == HurdlePhase.PLAYING && t < 20f) { game.update(0.016f); t += 0.016f }
                repeat(40) { game.update(0.016f) }
            }
            else -> return
        }
        lastPhase = game.phase
    }

    /** Debug only: tap at the right moment for the nearest hurdle. */
    private fun leapInTime() {
        val next = game.hurdles.firstOrNull { it.d > game.distance } ?: return
        val gap = next.d - game.distance
        if (!game.jumping && gap in 0f..(game.speed * HurdleTrack.TAKEOFF_SECONDS)) game.tap()
    }

    // Earlier builds counted frames spent over a bar, so those records use a different unit.
    private const val BEST = "best_hurdles_cleared"
}

@Composable
internal fun HurdlePage(ctx: PageContext) {
    val context = LocalContext.current
    val view = LocalView.current
    HurdleWorld.init(context)
    val scene = HurdleWorld.scene
    scene.haptic = { strong ->
        view.performHapticFeedback(if (strong) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.CLOCK_TICK)
    }

    val frame = rememberFrames(ctx.active) { dt -> HurdleWorld.update(dt) }
    Canvas(
        Modifier
            .fillMaxSize()
            .pointerInput(scene) {
                var jumpedOnPress = false
                detectTapGestures(
                    onPress = {
                        jumpedOnPress = HurdleWorld.game.phase == HurdlePhase.PLAYING
                        if (jumpedOnPress) scene.tap()
                    },
                    onTap = { if (!jumpedOnPress) scene.tap() },
                )
            }
    ) {
        @Suppress("UNUSED_EXPRESSION") frame
        scene.draw(this)
    }
}
