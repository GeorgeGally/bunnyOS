package com.bunnyos.game

import android.content.Context
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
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
import com.bunnyos.pages.PageContext

internal object MazeWorld {
    val game = MazeGame()
    var revision by mutableIntStateOf(0)
        private set

    fun start() {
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

@Composable
internal fun MazePage(ctx: PageContext) {
    val context = LocalContext.current
    val view = LocalView.current
    val game = MazeWorld.game
    val scene = remember { MazeScene(game, context) }
    val prefs = remember { context.getSharedPreferences("maze", Context.MODE_PRIVATE) }
    var best by remember { mutableIntStateOf(prefs.getInt("best", 0)) }
    var frame by remember { mutableIntStateOf(0) }
    val revision = MazeWorld.revision
    LaunchedEffect(ctx.active, revision) {
        if (!ctx.active) return@LaunchedEffect
        if (game.heading == null && game.phase != MazePhase.ARRIVED) return@LaunchedEffect
        var previous = withFrameNanos { it }
        while (game.heading != null || game.phase == MazePhase.ARRIVED) {
            val now = withFrameNanos { it }
            val solved = game.solved
            game.update(((now - previous) / 1e9f).coerceAtMost(0.1f))
            previous = now
            if (game.solved > solved) {
                view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                if (game.solved > best) {
                    best = game.solved
                    prefs.edit().putInt("best", best).apply()
                }
            }
            frame++
        }
    }
    Canvas(Modifier.fillMaxSize()
        .semantics {
            contentDescription = "Maze. Tap a passage to roll the marble to the smiling star."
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
