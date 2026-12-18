package com.bunnyos.game

import android.content.Context
import android.content.SharedPreferences
import android.provider.Settings
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import com.bunnyos.face.rememberFrames
import com.bunnyos.friends.Figure
import com.bunnyos.friends.rememberFriendFrames
import com.bunnyos.pages.PageContext

/** Puddle Hop's state, shared so a run survives the page leaving composition. */
internal object HopWorld {
    val game = HopGame()
    val scene = HopScene(game)
    var sounds: HopSounds? = null
    var haptic: (Boolean) -> Unit = {}
    private var store: SharedPreferences? = null
    private var lastPhase = HopPhase.HOME
    private var lastHearts = 0
    private var lastCheer = HopGame.NEVER

    fun init(context: Context) {
        if (store != null) return
        val prefs = context.applicationContext.getSharedPreferences("puddle_hop", Context.MODE_PRIVATE)
        store = prefs
        scene.load(context)
        scene.best = prefs.getInt(BEST, 0)
        scene.onStart = {
            scene.newBest = false
            game.start()
            sync()
        }
        scene.onHop = {
            sounds?.hop()
            haptic(false)
        }
    }

    fun update(dt: Float) {
        // the run waits for its runner: the Friend's pictures take a moment the first time
        if (scene.friend == null) return
        game.update(dt)
        if (game.hearts > lastHearts) {
            if (game.cheerAt != lastCheer) sounds?.cheer() else sounds?.heart()
        }
        if (game.phase == HopPhase.SPLASHED && lastPhase != HopPhase.SPLASHED) {
            sounds?.splash()
            haptic(true)
            if (game.hearts > scene.best) {
                scene.best = game.hearts
                scene.newBest = true
                store?.edit()?.putInt(BEST, game.hearts)?.apply()
            }
        }
        sync()
    }

    private fun sync() {
        lastPhase = game.phase
        lastHearts = game.hearts
        lastCheer = game.cheerAt
    }

    /** Debug staging for screenshots: `--es hop home|play|air|cheer|splash`. */
    fun debugStage(name: String) {
        scene.newBest = false
        when (name) {
            "home" -> game.home()
            "play" -> autoplay(5.3f)
            "air" -> {
                autoplay(5.3f)
                var t = 0f
                while (game.height < 0.9f && t < 10f) { hopInTime(); game.update(0.016f); t += 0.016f }
            }
            "cheer" -> {
                game.start(7L)
                var t = 0f
                while (game.hearts < HopTrack.CHEER_EVERY && t < 60f) { hopInTime(); game.update(0.016f); t += 0.016f }
                repeat(28) { hopInTime(); game.update(0.016f) }
            }
            "splash" -> {
                autoplay(8f)
                var t = 0f
                while (game.phase == HopPhase.PLAYING && t < 20f) { game.update(0.016f); t += 0.016f }
                repeat(70) { game.update(0.016f) }
            }
            else -> return
        }
        sync()
    }

    private fun autoplay(seconds: Float) {
        game.start(7L)
        var t = 0f
        while (t < seconds) {
            hopInTime()
            game.update(0.016f)
            t += 0.016f
        }
    }

    /** Debug only: hop so the next puddle passes under the middle of the leap. */
    private fun hopInTime() {
        val next = game.puddles.firstOrNull { it.far > game.distance } ?: return
        if (!game.jumping && next.d - game.distance <= game.speed * HopTrack.JUMP_SECONDS / 2f) game.tap()
    }

    private const val BEST = "best_hearts"
}

@Composable
internal fun HopPage(ctx: PageContext) {
    val context = LocalContext.current
    val view = LocalView.current
    HopWorld.init(context)
    val scene = HopWorld.scene
    HopWorld.haptic = { strong ->
        view.performHapticFeedback(if (strong) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.CLOCK_TICK)
    }
    val sounds = remember { HopSounds() }
    DisposableEffect(sounds) {
        HopWorld.sounds = sounds
        onDispose {
            if (HopWorld.sounds === sounds) HopWorld.sounds = null
            sounds.release()
        }
    }
    val frames = rememberFriendFrames(Figure.HOP, FRIEND_PIXELS)
    scene.friend = remember(frames) { frames?.map { it.asAndroidBitmap() } }

    val frame = rememberFrames(ctx.active) { dt -> HopWorld.update(dt) }
    Canvas(
        Modifier
            .fillMaxSize()
            .pointerInput(scene) {
                var hoppedOnPress = false
                detectTapGestures(
                    onPress = {
                        hoppedOnPress = HopWorld.game.phase == HopPhase.PLAYING
                        if (hoppedOnPress) scene.tap()
                    },
                    onTap = { if (!hoppedOnPress) scene.tap() },
                )
            }
    ) {
        scene.draw(this, (frame / 1e9 % 3600.0).toFloat())
    }
}

/** Puddle Hop's opening picture in the games stack. It draws the Friend ahead of the first run. */
@Composable
internal fun PuddleHopSplash(ctx: PageContext, onTap: () -> Unit) {
    val context = LocalContext.current
    val scene = HopWorld.scene
    remember { scene.load(context) }
    val calm = remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    val frames = rememberFriendFrames(Figure.HOP, FRIEND_PIXELS)
    scene.friend = remember(frames) { frames?.map { it.asAndroidBitmap() } }
    val frame = rememberFrames(ctx.active && !calm) { }
    Canvas(
        Modifier
            .fillMaxSize()
            .semantics {
                contentDescription = PUDDLE_HOP_TITLE
                onClick(label = "Play $PUDDLE_HOP_TITLE") { onTap(); true }
            }
            .pointerInput(Unit) { detectTapGestures { onTap() } }
    ) {
        val t = if (calm) 0f else (frame / 1e9 % 3600.0).toFloat()
        drawIntoCanvas { scene.cover(it.nativeCanvas, size.width, size.height, t) }
    }
}

private const val FRIEND_PIXELS = 224
