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
    private var still = false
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
            still = false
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
        if (scene.friend == null || still) return
        game.update(dt)
        if (game.hearts > lastHearts) {
            if (game.cheerAt != lastCheer) sounds?.cheer() else sounds?.heart()
        }
        if (game.phase == HopPhase.SPLASHED && lastPhase != HopPhase.SPLASHED) {
            game.splashed?.let { sounds?.bump(it.kind) }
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

    /**
     * Debug staging for screenshots: `--es hop home|play|air|cheer|splash`, a kind such as `hedgehog`
     * with it just ahead, `over-hedgehog` at its middle, `bump-hedgehog` after running into it, or
     * `sunset` and `night`. A `!` at the end holds the run still there.
     */
    fun debugStage(staged: String) {
        val name = staged.removeSuffix("!")
        still = name != staged
        scene.newBest = false
        val kind = HopKind.entries.firstOrNull { it.name.equals(name.substringAfter('-'), ignoreCase = true) }
        when {
            name == "home" -> game.home()
            name == "play" -> autoplay { game.time >= 5.3f }
            name == "air" -> autoplay { game.time >= 5.3f && game.height >= 0.9f }
            name == "cheer" -> autoplay { game.time - game.cheerAt in 0.45f..1f }
            name == "sunset" -> autoplay { game.sky >= 1f }
            name == "night" -> autoplay { game.sky >= 2f }
            name == "splash" || (kind != null && name.startsWith("bump-")) -> {
                val wanted = kind ?: HopKind.PUDDLE
                autoplay { ahead()?.let { it.kind == wanted && it.near - game.distance < 0.2f } == true && !game.jumping }
                if (wanted == HopKind.BRANCH) {
                    while (ahead()!!.near > game.distance) game.update(STEP)
                    game.press()
                }
                var t = 0f
                while (game.phase == HopPhase.PLAYING && t < 20f) { game.update(STEP); t += STEP }
                repeat(70) { game.update(STEP) }
            }
            kind != null && name.startsWith("over-") -> autoplay { ahead()?.let { it.kind == kind && it.d - game.distance < 0.02f } == true }
            kind != null -> autoplay { ahead()?.let { it.kind == kind && it.near - game.distance < 0.28f } == true }
            else -> return
        }
        sync()
    }

    private fun ahead() = game.obstacles.firstOrNull { it.far > game.distance }

    private fun autoplay(until: () -> Boolean) {
        game.start(7L)
        while (!until() && game.time < 180f && game.phase == HopPhase.PLAYING) {
            hopInTime()
            game.update(STEP)
        }
    }

    /** Debug only: hop so the next obstacle passes under the middle of the hop, and run under a bough. */
    private fun hopInTime() {
        val next = ahead() ?: return
        if (game.jumping || next.kind == HopKind.BRANCH) return
        val leap = next.kind == HopKind.POND
        val air = if (leap) HopTrack.LEAP_SECONDS else HopTrack.JUMP_SECONDS
        if (next.d - game.distance > game.speed * air / 2f) return
        game.press()
        if (!leap) game.release()
    }

    private const val STEP = 0.016f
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
                        if (hoppedOnPress) {
                            scene.tap()
                            try { tryAwaitRelease() } finally { HopWorld.game.release() }
                        }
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
