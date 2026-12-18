package com.bunnyos.music

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.util.Log
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.bunnyos.BuildConfig
import com.bunnyos.face.rememberFrames
import com.bunnyos.pages.PageContext
import kotlin.math.hypot

/** The music app's state, shared so the crown can reach it from the pager. */
object MusicWorld {
    val scene = MusicScene()
    val demo = DemoSource()
    val mine = LocalSource()
    private var youtube: YouTubeMusicSource? = null
    /** Which source the page talks to; chosen once from what is on the watch, then by the switch text. */
    var source: MusicSource = demo
        private set
    var mode = MusicMode.DEMO
        private set
    private var chosen = false
    var context: Context? = null
        private set

    fun init(context: Context) {
        val app = context.applicationContext
        this.context = app
        MusicType.load(app)
        val audio = app.getSystemService(AudioManager::class.java)
        scene.readVolume = {
            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max
        }
        scene.writeVolume = { f ->
            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(f * max), 0) }
                .onFailure { Log.w(TAG, "volume refused", it) }
        }
        scene.onSwitch = { switchMode() }
        SongSync.load(app)
        scene.note = { SongSync.status.let { s -> if (s.syncing) "Getting songs  ${s.done + 1} of ${s.total}" else if (s.fresh > 0) (if (s.fresh == 1) "1 new song" else "${s.fresh} new songs") else "" } }
        // the note leads to the new songs
        scene.onNote = { if (mode != MusicMode.MINE) switchTo(MusicMode.MINE) }
        if (!chosen) {
            chosen = true
            // The last pick; else the songs on the watch, YouTube Music when it is installed, the demo tunes.
            val saved = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_MODE, null)
            use(MusicMode.initial(saved, LocalSource.hasSongs(app), YouTubeMusicSource.installed(app)))
        }
        scene.mode = mode
        scene.nextLabel = mode.next().label
    }

    private fun use(m: MusicMode) {
        mode = m
        source = when (m) {
            MusicMode.DEMO -> demo
            MusicMode.MINE -> mine
            MusicMode.YOUTUBE -> youtube ?: yt()
        }
    }

    /** The small switch text on the idle screens: demo tunes, my music, YouTube Music, round again. */
    private fun switchMode() = switchTo(mode.next())

    private fun switchTo(next: MusicMode) {
        val app = context ?: return
        source.pauseIfPlaying()
        source.stop()
        use(next)
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_MODE, mode.key).apply()
        source.start(app)
        scene.mode = mode
        scene.nextLabel = mode.next().label
    }

    private fun yt(pkg: String = YouTubeMusicSource.YT_MUSIC) =
        YouTubeMusicSource(pkg).also { youtube = it }

    fun scroll(dir: Int) = scene.scroll(dir, source.state)

    fun vertical() = scene.vertical(source.state)

    /**
     * Debug-only staging for screenshots, e.g.
     * `adb shell am start -n com.bunnyos/.MainActivity --ei page 4 --es music demo --es musicstate playing --ef musicprogress 0.4`
     * music: demo | mine (songs in the Music folder) | yt (YouTube Music) | ytdemo (the YouTube path reading bunnyOS's own demo session)
     * musicstate: empty | playing | paused; musictrack: 0..2; musictitle: replaces the title;
     * musicvolume: true opens the volume arc; musicqueue: N opens up-next on row N.
     */
    fun applyDemoExtras(intent: Intent) {
        if (!BuildConfig.DEBUG) return
        val app = context ?: return
        intent.getStringExtra("music")?.let { which ->
            source.stop()
            mode = if (which == "mine") MusicMode.MINE else if (which.startsWith("yt")) MusicMode.YOUTUBE else MusicMode.DEMO
            source = when (which) {
                "yt" -> yt()
                "ytdemo" -> { demo.start(app); yt(app.packageName) }
                "mine" -> mine
                else -> demo
            }
            scene.mode = mode
            scene.nextLabel = mode.next().label
            source.start(app)
        }
        intent.getStringExtra("musicstate")?.let { st ->
            demo.start(app)
            when (st) {
                "empty" -> demo.release()
                "playing", "paused" -> demo.stage(intent.getIntExtra("musictrack", 0), intent.getFloatExtra("musicprogress", 0.35f), st == "playing")
            }
        }
        intent.getStringExtra("musictitle")?.let { demo.retitle(it) }
        if (intent.hasExtra("musicvolume")) scene.debugVolume(intent.getBooleanExtra("musicvolume", false))
        if (intent.hasExtra("musicqueue")) scene.debugQueue(intent.getIntExtra("musicqueue", 1))
        if (intent.getBooleanExtra("musicroutes", false)) MusicRoutes.log(app)
        if (intent.getBooleanExtra("musicreel", false)) Thread { MusicReel.render(app, null) }.start()
        intent.getStringExtra("musicreels")?.let { names -> Thread { MusicReel.render(app, names.split(",").toSet()) }.start() }
    }

    private const val TAG = "bunnyOS.music"
    private const val PREFS = "bunnyos_music"
    private const val KEY_MODE = "mode"
}

/**
 * The Music page. Taps and the volume drag are the page's own; the crown and vertical swipes
 * scroll the up-next wheel (wired by the page registry); the side button is never used here.
 */
@Composable
fun MusicPage(ctx: PageContext) {
    val context = LocalContext.current
    val view = LocalView.current
    val slop = LocalViewConfiguration.current.touchSlop
    val scene = MusicWorld.scene
    MusicWorld.init(context)
    scene.haptic = { strong ->
        view.performHapticFeedback(if (strong) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.CLOCK_TICK)
    }
    DisposableEffect(ctx.active) {
        val source = MusicWorld.source
        if (ctx.active) source.start(context)
        // coming back from the Play Store or Settings: look again at what is installed and allowed
        val owner = context as? LifecycleOwner
        val watch = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME && ctx.active) MusicWorld.source.start(context) }
        if (ctx.active) owner?.lifecycle?.addObserver(watch)
        onDispose {
            owner?.lifecycle?.removeObserver(watch)
            if (ctx.active) source.stop()
        }
    }
    val frame = rememberFrames(ctx.active) { dt ->
        val s = MusicWorld.source.state
        // a new song from a parent is no longer new once the child plays My music
        if (s.playing && MusicWorld.mode == MusicMode.MINE && SongSync.status.fresh > 0) SongSync.seen(context)
        scene.update(dt, s)
    }
    Canvas(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                val w = size.width.toFloat()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val target = scene.down(down.position.x, down.position.y, w)
                    if (target == MusicScene.VOLUME) {
                        // dragging round the volume arc belongs to the page; swipes don't leak out
                        down.consume()
                        scene.drag(down.position.x, down.position.y, w)
                        while (true) {
                            val ev = awaitPointerEvent()
                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                            ch.consume()
                            if (!ch.pressed) break
                            scene.drag(ch.position.x, ch.position.y, w)
                        }
                        scene.cancel()
                        return@awaitEachGesture
                    }
                    // anything else: a tap unless the finger travels (then the pager has it)
                    var moved = false
                    var last = down.position
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (hypot(ch.position.x - down.position.x, ch.position.y - down.position.y) > slop) moved = true
                        last = ch.position
                        if (!ch.pressed) break
                        if (moved) scene.cancel()
                    }
                    if (!moved) scene.tap(last.x, last.y, w, MusicWorld.source, context) else scene.cancel()
                }
            }
    ) {
        @Suppress("UNUSED_EXPRESSION") frame
        drawIntoCanvas { c -> scene.draw(c.nativeCanvas, size.minDimension) }
    }
}
