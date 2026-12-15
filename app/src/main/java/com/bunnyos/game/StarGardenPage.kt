package com.bunnyos.game

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.provider.Settings
import android.view.HapticFeedbackConstants
import androidx.activity.ComponentActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.bunnyos.BuildConfig
import com.bunnyos.face.rememberFrames
import com.bunnyos.pages.PageContext

/**
 * Star Garden's state, shared so the crown can reach it from the pager and so a round survives
 * the page leaving composition. The garden and a held round live in [GardenStore].
 */
object StarGardenWorld {
    val game = StarGardenGame()
    val scene = StarGardenScene(game)
    private var store: GardenStore? = null
    private var sinceSave = 0f
    private var banked = true

    fun init(context: Context) {
        if (store != null) return
        val s = GardenStore(context)
        store = s
        scene.bankedSeeds = s.totalSeeds
        val snap = s.snapshot
        if (snap.isNotEmpty()) {
            if (game.restore(snap)) banked = false else s.snapshot = ""
        }
        scene.onAction = ::act
    }

    private fun act(a: Action) {
        when (a) {
            Action.PLAY, Action.REPLAY -> { banked = false; game.startReady() }
            Action.HOME -> game.goHome()
            Action.RESUME -> game.resume()
            Action.PAUSE -> { game.pause(); save() }
            Action.END -> { game.finishEarly(); settle() }
        }
    }

    fun scroll(dir: Int) = scene.scroll(dir)

    /** The splash was tapped: start a round. */
    fun start() = act(Action.PLAY)

    /** Debug only: a plausible bot plays so the round can be recorded. */
    var autoplay = false

    fun update(dt: Float) {
        if (autoplay && BuildConfig.DEBUG && game.phase == Phase.PLAYING) {
            val next = game.items.filter { it.fate == Fate.FALLING && it.kind != Kind.CLOUD && it.y > Tuning.SPAWN_Y + 0.1f }.maxByOrNull { it.y }
            if (next != null && next.lane != game.lane) game.tapLane(next.lane)
        }
        game.update(dt)
        scene.update(dt)
        if (game.phase == Phase.DONE) settle()
        if (game.phase == Phase.PLAYING) {
            sinceSave += dt
            if (sinceSave >= 1.5f) save()
        }
    }

    /** The round is over: its seeds join the garden and there is nothing left to resume. */
    private fun settle() {
        val s = store ?: return
        if (banked) return
        banked = true
        scene.bankedSeeds = s.add(game.points)
        s.snapshot = ""
    }

    /** The player left (app switched, screen asleep, page gone): hold the round and write it down. */
    fun leave() {
        game.pause()
        save()
    }

    private fun save() {
        sinceSave = 0f
        val s = store ?: return
        // a round in play is written; a round that is over was already settled
        if (game.phase == Phase.PLAYING || game.phase == Phase.PAUSED) s.snapshot = game.snapshot()
    }

    /**
     * Debug-only staging for screenshots, e.g.
     * `adb shell am start -n com.bunnyos.gardenlab/com.bunnyos.MainActivity --ei page 5 --es garden play`
     * garden: home | ready | play | pause | done; gardenseeds: N sets the banked seeds; gardenseed: N fixes the round.
     */
    fun applyDemoExtras(context: Context, intent: Intent) {
        if (!BuildConfig.DEBUG) return
        init(context)
        val s = store ?: return
        if (intent.hasExtra("gardenseeds")) {
            s.totalSeeds = intent.getIntExtra("gardenseeds", 0)
            scene.bankedSeeds = s.totalSeeds
        }
        if (intent.hasExtra("gardenauto")) autoplay = intent.getBooleanExtra("gardenauto", false)
        if (intent.hasExtra("gardenpose")) scene.pinnedPose = com.bunnyos.face.Expression.byName(intent.getStringExtra("gardenpose"))
        val mode = intent.getStringExtra("garden") ?: return
        val seed = intent.getLongExtra("gardenseed", 7L)
        banked = true
        when (mode) {
            "home" -> game.goHome()
            "ready" -> { banked = false; game.startReady(seed) }
            "play", "pause", "done" -> {
                banked = false
                game.startReady(seed)
                game.update(0.05f)
                var guard = 0
                while (game.phase == Phase.READY && guard++ < 200) game.update(0.05f)
                val until = intent.getFloatExtra("gardentime", if (mode == "done") 46f else 14f)
                // a plausible player: always in the lane of the next item that matters
                while (game.phase == Phase.PLAYING && game.elapsed < until) {
                    val next = game.items.filter { it.fate == Fate.FALLING && it.kind != Kind.CLOUD }.maxByOrNull { it.y }
                    if (next != null) game.tapLane(next.lane)
                    game.update(0.016f)
                }
                game.events.clear()
                if (intent.getBooleanExtra("gardenshow", false) && mode == "play") {
                    // a still life for review: one of each thing, mid-fall
                    game.items.clear()
                    game.items.add(Item(9001, Kind.STAR, 0, 0.33f))
                    game.items.add(Item(9002, Kind.SEED, 1, 0.40f))
                    game.items.add(Item(9003, Kind.CLOUD, 2, 0.36f))
                    game.items.add(Item(9004, Kind.SEED, 0, 0.47f))
                }
                if (mode == "pause") game.pause()
                if (mode == "done") settle()
                if (mode == "pause") save()
            }
        }
    }
}

private fun Context.activity(): ComponentActivity? {
    var c: Context? = this
    while (c is ContextWrapper) { if (c is ComponentActivity) return c; c = c.baseContext }
    return null
}

private fun reducedMotion(context: Context) =
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

/**
 * The Star Garden page. Taps on a lane move the basket; the crown moves the focus; the side button
 * and horizontal swipes belong to the pager. Leaving the page, the app or the screen holds the round.
 */
@Composable
fun StarGardenPage(ctx: PageContext) {
    val context = LocalContext.current
    val view = LocalView.current
    StarGardenWorld.init(context)
    val scene = StarGardenWorld.scene
    scene.haptic = { strong ->
        view.performHapticFeedback(if (strong) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.CLOCK_TICK)
    }
    scene.reduceMotion = reducedMotion(context)

    DisposableEffect(ctx.active) {
        val owner = context.activity()
        val observer = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_PAUSE || e == Lifecycle.Event.ON_STOP) StarGardenWorld.leave() }
        if (ctx.active) owner?.lifecycle?.addObserver(observer)
        onDispose {
            owner?.lifecycle?.removeObserver(observer)
            if (ctx.active) StarGardenWorld.leave()
        }
    }

    val frame = rememberFrames(ctx.active) { dt -> StarGardenWorld.update(dt) }
    Canvas(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = { pos ->
                        scene.down(pos.x / size.width, pos.y / size.height)
                        tryAwaitRelease()
                        scene.up()
                    },
                    onTap = { pos -> scene.tap(pos.x / size.width, pos.y / size.height) },
                )
            }
    ) {
        @Suppress("UNUSED_EXPRESSION") frame
        scene.draw(this)
    }
}
