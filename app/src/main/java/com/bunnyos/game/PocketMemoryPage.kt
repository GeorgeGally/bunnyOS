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
import kotlin.random.Random

/**
 * Peekaboo's state, shared so the crown can reach it from the pager and so a round survives
 * the page leaving composition. The round in progress lives in [PocketMemoryStore].
 */
object PocketMemoryWorld {
    val game = PocketMemoryGame()
    val scene = PocketMemoryScene(game)
    private var store: PocketMemoryStore? = null
    private var sinceSave = 0f
    private var rnd = Random(System.nanoTime())

    fun init(context: Context) {
        if (store != null) return
        val s = PocketMemoryStore(context)
        store = s
        game.restore(s.snapshot)
        if (game.phase == MemPhase.HOME) s.snapshot = ""
        game.setSlowRun(s.slowRun)
        scene.onAction = ::act
        scene.onFlip = ::save
    }

    private fun act(a: MemAction) {
        when (a) {
            MemAction.PLAY, MemAction.REPLAY -> { game.start(rnd.nextLong()); save() }
            MemAction.RESUME -> { game.resume(); save() }
        }
    }

    fun scroll(dir: Int) = scene.scroll(dir)

    /** The splash was tapped: deal a round. */
    fun start() = act(MemAction.PLAY)

    /** Set by the page: the activity's current intent, for debug staging only. */
    var intentSource: () -> Intent? = { null }
    private var seenIntent: Intent? = null

    fun update(dt: Float) {
        if (BuildConfig.DEBUG) pollDemo()
        game.update(dt)
        scene.update(dt)
        if (game.phase == MemPhase.DONE) settle()
        if (game.phase == MemPhase.PLAYING) {
            sinceSave += dt
            if (sinceSave >= 2f) save()
        }
    }

    /** The round is over: nothing is left to resume, and how long it took decides whether the next one is easy. */
    private fun settle() {
        val s = store ?: return
        if (s.snapshot.isEmpty() && s.slowRun == game.slowRun) return
        s.snapshot = ""
        s.slowRun = game.slowRun
    }

    /** The player left (app switched, screen asleep, page gone): hold the round and write it down. */
    fun leave() {
        game.pause()
        // a finished board is not kept: coming back opens on the opening scene and a fresh deal
        if (game.phase == MemPhase.DONE) { settle(); game.goHome() }
        scene.restartIntro()
        save()
    }

    private fun save() {
        sinceSave = 0f
        val s = store ?: return
        when (game.phase) {
            MemPhase.PLAYING, MemPhase.PAUSED -> s.snapshot = game.snapshot()
            MemPhase.DONE -> settle()
            MemPhase.HOME -> {}
        }
    }

    /**
     * Debug-only staging for screenshots, e.g.
     * `adb shell am start -n com.bunnyos/.MainActivity --ei page 5 --es memory play`
     * memory: home | play | mid | pause | done; memseed: N fixes the shuffle; memeasy: true for 3 pairs;
     * memflips: "0,3" turns those tiles; memfocus: show the crown ring;
     * memslow: set the slow-round count.
     */
    private fun pollDemo() {
        val intent = intentSource() ?: return
        if (intent === seenIntent) return
        seenIntent = intent
        val s = store ?: return
        if (intent.hasExtra("memslow")) { s.slowRun = intent.getIntExtra("memslow", 0); game.setSlowRun(s.slowRun) }
        if (intent.hasExtra("memfocus")) scene.pinnedFocus = intent.getBooleanExtra("memfocus", false)
        val mode = intent.getStringExtra("memory") ?: return
        val seed = intent.getLongExtra("memseed", 7L)
        when (mode) {
            "home" -> game.goHome()
            "play", "mid", "pause", "done" -> {
                game.start(seed, intent.getBooleanExtra("memeasy", false))
                game.update(0.02f)
                game.events.clear()
                if (mode == "mid") {
                    // one pair found and a lone tile showing
                    val first = game.symbols.indexOfFirst { true }
                    val mate = game.symbols.indices.first { it != first && game.symbols[it] == game.symbols[first] }
                    game.flip(first); game.flip(mate)
                    val lone = game.symbols.indices.first { game.selectable(it) }
                    game.flip(lone)
                }
                intent.getStringExtra("memflips")?.split(',')?.mapNotNull { it.trim().toIntOrNull() }?.forEach { game.flip(it) }
                if (mode == "pause") game.pause()
                if (mode == "done") {
                    for (k in game.symbols.distinct()) {
                        val ix = game.symbols.indices.filter { game.symbols[it] == k }
                        game.flip(ix[0]); game.flip(ix[1])
                    }
                    game.update(MemTuning.FINISH_SECONDS + 0.1f)
                }
                save()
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
 * The Peekaboo page. Taps turn tiles; the crown moves the focus ring; the side button and
 * horizontal swipes belong to the pager. Leaving the page, the app or the screen holds the round.
 */
@Composable
fun PocketMemoryPage(ctx: PageContext) {
    val context = LocalContext.current
    val view = LocalView.current
    PocketMemoryWorld.init(context)
    val scene = PocketMemoryWorld.scene
    if (scene.art == null) scene.art = PeekArt(context.resources)
    scene.haptic = { strong ->
        view.performHapticFeedback(if (strong) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.CLOCK_TICK)
    }
    scene.reduceMotion = reducedMotion(context)
    PocketMemoryWorld.intentSource = { context.activity()?.intent }

    DisposableEffect(ctx.active) {
        val owner = context.activity()
        val observer = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_PAUSE || e == Lifecycle.Event.ON_STOP) PocketMemoryWorld.leave() }
        if (ctx.active) owner?.lifecycle?.addObserver(observer)
        onDispose {
            owner?.lifecycle?.removeObserver(observer)
            if (ctx.active) PocketMemoryWorld.leave()
        }
    }

    val frame = rememberFrames(ctx.active) { dt -> PocketMemoryWorld.update(dt) }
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
