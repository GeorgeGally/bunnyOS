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
import kotlin.math.abs

internal object MazeWorld {
    val game = MazeGame()
    val scene = MazeScene(game)
    private var store: SharedPreferences? = null

    fun init(context: Context) {
        if (store != null) return
        val prefs = context.applicationContext.getSharedPreferences("maze", Context.MODE_PRIVATE)
        store = prefs
        scene.best = prefs.getInt(BEST, 0)
        scene.onPlay = {
            game.start()
            prefs.edit().putInt(BEST, scene.best).apply()
        }
    }

    fun update(dt: Float) {
        scene.update(dt)
        if (game.solved > scene.best) {
            scene.best = game.solved
            store?.edit()?.putInt(BEST, game.solved)?.apply()
        }
    }

    fun scroll(dir: Int) {
        scene.step(0, -dir)
    }

    fun drag(dx: Int, dy: Int) = scene.step(dx, dy)

    fun tap() = scene.tap()

    /** Debug staging for screenshots: `--es maze home|play|won`. */
    fun debugStage(name: String) {
        when (name) {
            "home" -> game.home()
            "play", "won" -> {
                game.start(11L)
                val steps = if (name == "won") 26 else 9
                var taken = 0
                var guard = 0
                while (taken < steps && guard++ < 200) {
                    val options = listOf(0 to -1, 1 to 0, 0 to 1, -1 to 0).filter { (dx, dy) ->
                        game.unvisitedNeighbour(dx, dy) && (game.trail.none { it[0] == (game.cellX + dx).toFloat() && it[1] == (game.cellY + dy).toFloat() })
                    }
                    val choice = options.firstOrNull() ?: break
                    if (game.step(choice.first, choice.second)) taken++
                    var t = 0f
                    while (game.moving && t < 0.5f) { game.update(0.016f); t += 0.016f }
                }
                repeat(30) { scene.update(0.016f) }
            }
            else -> return
        }
    }

    private const val BEST = "best"
}

@Composable
internal fun MazePage(ctx: PageContext) {
    val context = LocalContext.current
    val view = LocalView.current
    MazeWorld.init(context)
    val scene = MazeWorld.scene
    scene.haptic = { strong ->
        view.performHapticFeedback(if (strong) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.CLOCK_TICK)
    }

    val frame = rememberFrames(ctx.active) { dt -> MazeWorld.update(dt) }
    Canvas(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures { pos ->
                    val s = size.width.toFloat()
                    val cell = 0.092f * s
                    val left = (1f - MazeWorld.game.cols * 0.092f) / 2f * s
                    val top = (1f - MazeWorld.game.rows * 0.092f) / 2f * s
                    val gx = ((pos.x - left) / cell).toInt()
                    val gy = ((pos.y - top) / cell).toInt()
                    val dx = gx - MazeWorld.game.cellX
                    val dy = gy - MazeWorld.game.cellY
                    if (abs(dx) + abs(dy) == 1) MazeWorld.drag(dx, dy) else MazeWorld.tap()
                }
            }
    ) {
        @Suppress("UNUSED_EXPRESSION") frame
        scene.draw(this)
    }
}
