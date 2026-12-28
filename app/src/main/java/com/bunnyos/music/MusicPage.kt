package com.bunnyos.music

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.util.Log
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.bunnyos.BuildConfig
import com.bunnyos.face.rememberFrames
import com.bunnyos.pages.PageContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.hypot

/** The music app's state, shared so the crown can reach it from the pager. */
object MusicWorld {
    /** Coming back to a song by the top button: straight to the player, no splash. Spent on arrival. */
    var straight by androidx.compose.runtime.mutableStateOf(false)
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
        // the one app volume, held under the child cap
        scene.readVolume = { com.bunnyos.volume.Volume.fraction() }
        scene.writeVolume = { f -> com.bunnyos.volume.Volume.setFraction(f, show = false) }
        scene.onSwitch = { switchMode() }
        scene.onStart = { com.bunnyos.volume.Volume.audibleForMusic() }
        SongSync.load(app)
        scene.note = { SongSync.status.let { s -> if (s.syncing) "Getting songs  ${s.done + 1} of ${s.total}" else if (s.fresh > 0) (if (s.fresh == 1) "1 new song" else "${s.fresh} new songs") else "" } }
        // the note leads to the new songs
        scene.onNote = { if (mode != MusicMode.MINE) switchTo(MusicMode.MINE) }
        if (!chosen) {
            chosen = true
            // The last pick, but never demo over real songs; else the songs on the watch, YouTube Music when it is installed, the demo tunes.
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

    // ---- asked by voice ---------------------------------------------------------------------

    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private var hushed = false
    private val unhush = Runnable {
        hushed = false
        mine.hush(false); demo.hush(false); youtube?.hush(false)
        if (mode != MusicMode.YOUTUBE) youtube?.stop()
    }

    /** What can be asked for by name: the songs on the watch, or the demo tunes when there are none. */
    fun songs(): List<Track> = mine.songs.ifEmpty { DemoSource.SONGS }

    /** Waits until the songs on the watch have been read, which takes a moment after the app starts. */
    suspend fun songsRead() {
        val app = context ?: return
        if (mine.read || !LocalSource.hasSongs(app)) return
        mine.look(app)
        if (withTimeoutOrNull(READ_MS) { while (!mine.read) delay(50) } == null) Log.w(TAG, "the songs are not read yet")
    }

    /** Something plays, or waits for the Friend to finish talking. */
    val going get() = source.going || mine.going || demo.going || youtube?.going == true

    /** Music keeps quiet while the Friend listens and speaks. The short wait after keeps it quiet between two of her lines. */
    fun hush(on: Boolean) {
        // the page being left says once more that she is done: that must not start the wait again
        if (!on) { if (!main.hasCallbacks(unhush)) main.postDelayed(unhush, HUSH_TAIL_MS); return }
        main.removeCallbacks(unhush)
        if (hushed) return
        hushed = true
        mine.hush(true); demo.hush(true)
        val app = context ?: return
        if (app.getSystemService(AudioManager::class.java).isMusicActive) liveYouTube(app)?.hush(true)
    }

    /** YouTube Music when it has a song ready: only a signed-in account with Music Premium ever does. Never opens the app. */
    private fun liveYouTube(app: Context): YouTubeMusicSource? {
        if (!YouTubeMusicSource.installed(app)) return null
        val y = youtube ?: yt()
        y.start(app)
        return y.takeIf { it.state.status == SourceStatus.READY && it.state.track != null }
    }

    /**
     * Plays the song [id], or any song: the ones on the watch first, then YouTube Music when it is ready, then the demo
     * tunes. Returns null once it is really playing, else the line to say instead.
     */
    suspend fun play(id: String? = null): String? {
        val app = context ?: return CANNOT
        val tune = DemoSource.SONGS.indexOfFirst { it.id == id }
        if (tune >= 0) {
            ensure(MusicMode.DEMO)
            return begin(id) { demo.resume(); demo.playQueueItem(tune) }
        }
        if (LocalSource.hasSongs(app)) {
            ensure(MusicMode.MINE)
            return begin(id) { mine.playSong(id) }
        }
        ensure(if (liveYouTube(app) != null) MusicMode.YOUTUBE else MusicMode.DEMO)
        return begin { source.resume() }
    }

    /**
     * Runs [start] and waits until the sound really moves, unheard, so the Friend never promises a song that does not
     * play. Then the song waits for her to finish talking, as any music does. Null when it plays, else the line to say.
     */
    private suspend fun begin(id: String? = null, start: () -> Unit): String? {
        com.bunnyos.volume.Volume.audibleForMusic()
        val s = source
        s.mute(true)
        s.hush(false)
        try {
            start()
            val plays = withTimeoutOrNull(START_MS) {
                var from: Long? = null
                while (true) {
                    val at = s.soundingAt?.takeIf { id == null || s.state.track?.id == id }
                    if (at != null && from != null && at != from) break
                    if (at != null) from = at
                    // refused at once (no audio focus, every file broken); a remote only hears back later
                    if (s !== youtube && !s.going) return@withTimeoutOrNull false
                    delay(40)
                }
                true
            } ?: false
            Log.i(TAG, if (plays) "asked for music: playing" else "asked for music: did not start")
            if (!plays) s.pause()
            return if (plays) null else CANNOT
        } finally {
            if (hushed) s.hush(true)
            s.mute(false)
        }
    }

    /** Makes [m] the page's player, the only one that is on. */
    private fun ensure(m: MusicMode) {
        if (mode != m) switchTo(m) else context?.let { source.start(it) }
        listOfNotNull(mine, demo, youtube).filter { it !== source && it.going }.forEach { it.pause() }
        if (hushed) source.hush(true)
    }

    /** The player a "pause" or "next" is meant for: the one that is on, else the page's. */
    private fun current(): MusicSource = listOfNotNull(mine, demo, youtube).firstOrNull { it.going } ?: source

    fun pause(): String? {
        if (!going) return "No music is playing."
        listOfNotNull(mine, demo, youtube).filter { it.going }.forEach { it.pause() }
        return null
    }

    suspend fun resume(): String? {
        val s = source
        if (s.going) return null
        ensure(mode)
        if (s.state.track == null) return play()
        return begin { s.resume() }
    }

    /** One song on ([dir] 1) or back (-1), playing even when it was paused. */
    suspend fun skip(dir: Int): String? {
        val s = current()
        ensure(when (s) { mine -> MusicMode.MINE; demo -> MusicMode.DEMO; else -> MusicMode.YOUTUBE })
        val st = s.state
        if (st.track == null) return play()
        if (s === youtube) { if (dir > 0) s.next() else s.previous(); s.resume(); return null }
        return begin { s.playQueueItem(if (dir > 0) TrackList.nextIndex(st.queueIndex, st.queue.size) else TrackList.previousIndex(st.queueIndex, st.queue.size)) }
    }

    private fun yt(pkg: String = YouTubeMusicSource.YT_MUSIC) =
        YouTubeMusicSource(pkg).also { youtube = it }

    fun scroll(dir: Int) = scene.scroll(dir, source.state)

    /** The top button pressed on Music: the wheel of songs and the volume arc close, the player is in front again. */
    fun toPlayer() = scene.toPlayer()

    /**
     * The captain: "so how do we fix volume easy control". The crown turns the volume while a song plays (the big
     * volume arc shows it); paused or stopped, or with the wheel of songs open, it goes through the songs.
     */
    fun crown(dir: Int) {
        val s = source.state
        when (MusicCrown.of(s.playing, scene.isQueueOpen)) {
            MusicCrown.VOLUME -> scene.crownVolume(dir)
            MusicCrown.SONGS -> scene.scroll(dir, s)
        }
    }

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
    private const val CANNOT = "I can not play music right now. Let us try again soon!"
    private const val READ_MS = 8_000L
    /** A song on the watch starts well within a second; a remote may need a few. */
    private const val START_MS = 5_000L
    private const val HUSH_TAIL_MS = 350L
    private const val KEY_MODE = "mode"
}

/**
 * The Music page. Taps, the volume drag and a finger on the open wheel of songs are the page's own; the crown, and the
 * vertical swipe that opens the wheel, come from the page registry; the side button is never used here.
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
    BackHandler(ctx.active && scene.isQueueOpen) { scene.closeQueue() }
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
    val loud = (1..com.bunnyos.volume.VolumeLogic.STEPS).map { com.bunnyos.friends.rememberLoudFriend(it) }
    scene.volumeFriend = remember(loud) { if (loud.any { it == null }) null else loud.map { it!!.asAndroidBitmap() } }
    val frame = rememberFrames(ctx.active, still = { scene.still }) { dt ->
        val s = MusicWorld.source.state
        // a new song from a parent is no longer new once the child plays My music
        if (s.playing && MusicWorld.mode == MusicMode.MINE && SongSync.status.fresh > 0) SongSync.seen(context)
        scene.update(dt, s)
    }
    // the splash greets every arrival, then makes way by itself (a tap hurries it); leaving the page brings it back
    var started by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    // keyed on straight too: the top button pressed on Music itself takes the splash away at once
    androidx.compose.runtime.LaunchedEffect(ctx.active, MusicWorld.straight) {
        if (!ctx.active) started = false
        else if (MusicWorld.straight) { started = true; MusicWorld.straight = false }
        else if (!started) { delay(com.bunnyos.alarms.SPLASH_MS); started = true }
    }
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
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
                    val caught = scene.isWheelRunning
                    if (caught) scene.grabWheel()
                    var moved = caught
                    var turning = caught
                    val speed = VelocityTracker()
                    speed.addPosition(down.uptimeMillis, down.position)
                    var last = down.position
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        speed.addPosition(ch.uptimeMillis, ch.position)
                        val dx = ch.position.x - down.position.x
                        val dy = ch.position.y - down.position.y
                        if (!moved && hypot(dx, dy) > slop) {
                            moved = true
                            // up or down turns the open wheel; sideways is the pager's
                            if (scene.isQueueOpen && !ch.isConsumed && abs(dy) > abs(dx)) { turning = true; scene.grabWheel() }
                        }
                        if (turning) { scene.dragWheel(ch.position.y - last.y, w); ch.consume() }
                        last = ch.position
                        if (!ch.pressed) break
                        if (moved) scene.cancel()
                    }
                    if (turning) scene.releaseWheel(speed.calculateVelocity().y, w)
                    if (!moved) scene.tap(last.x, last.y, w, MusicWorld.source, context) else scene.cancel()
                }
            }
    ) {
        @Suppress("UNUSED_EXPRESSION") frame
        drawIntoCanvas { c -> scene.draw(c.nativeCanvas, size.minDimension) }
    }
    // back to a song by the top button: the player at once
    if (!started && !MusicWorld.straight) MusicSplash(running = ctx.active) { started = true }
    }
}

/** What a turn of the crown does on the player. */
internal enum class MusicCrown {
    VOLUME, SONGS;

    companion object {
        fun of(playing: Boolean, wheelOpen: Boolean) = if (playing && !wheelOpen) VOLUME else SONGS
    }
}
