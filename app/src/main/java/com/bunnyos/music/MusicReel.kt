package com.bunnyos.music

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.io.FileOutputStream

/**
 * Debug-only: renders scripted reels of the real [MusicScene] to PNG frames offscreen, for the
 * review board's GIFs. The scene, drawing and input handling are the production code; only the
 * source is a scripted stand-in and inputs arrive from a timeline instead of the hardware.
 * Frames land in `files/reel/<name>/` (`adb pull /sdcard/Android/data/<pkg>/files/reel`).
 */
object MusicReel {
    private const val TAG = "bunnyOS.music"
    private const val FPS = 30
    private const val SIZE = 454

    /** A source whose state the script owns. */
    private class Scripted(var s: MusicState) : MusicSource {
        override val id = "reel"
        override val state get() = s
        override fun start(context: Context) = Unit
        override fun stop() = Unit
        override fun playPause() { s = s.copy(playing = !s.playing, positionMs = s.positionNow(clock), positionAt = clock) }
        override fun next() = jump(s.queueIndex + 1)
        override fun previous() = jump(s.queueIndex - 1)
        override fun playQueueItem(index: Int) = jump(index)
        override fun openMusic(context: Context) { s = s.copy(track = s.queue[0], queueIndex = 0, playing = true) }
        private fun jump(i: Int) {
            val k = (i + s.queue.size) % s.queue.size
            s = s.copy(track = s.queue[k], queueIndex = k, positionMs = 0L, positionAt = clock, playing = true)
        }
        var clock = 0L
    }

    /** Render the named reels, or all of them when `names` is null. */
    fun render(context: Context, names: Set<String>?) {
        val tunes = DemoSource().tracks(context)
        val all = linkedMapOf<String, () -> Unit>(
            "crown" to { crown(context, tunes) },
            "playpause" to { playPause(context, tunes) },
            "skip" to { skip(context, tunes) },
            "volume" to { volume(context, tunes) },
            "idle" to { idle(context, tunes) },
            "title" to { title(context, tunes) },
        )
        for ((name, run) in all) if (names == null || name in names) run()
        Log.i(TAG, "reels done")
    }

    private fun base(tunes: List<Track>, i: Int, progress: Float, playing: Boolean) = MusicState(
        status = SourceStatus.READY, track = tunes[i], playing = playing,
        positionMs = (tunes[i].durationMs * progress).toLong(), positionAt = 0L,
        queue = tunes, queueIndex = i, canPrevious = true, canNext = true,
    )

    /**
     * Runs `seconds` of the scene at 30 fps, calling `script(t)` before each frame with the
     * time in seconds; positions extrapolate from a fake elapsed-realtime clock.
     */
    private fun reel(context: Context, name: String, seconds: Float, src: Scripted, every: Int = 1, script: (scene: MusicScene, t: Float, frame: Int) -> Unit) {
        val dir = File(context.getExternalFilesDir(null), "reel/$name").apply { deleteRecursively(); mkdirs() }
        val scene = MusicScene()
        var vol = 0.6f
        scene.readVolume = { vol }
        scene.writeVolume = { vol = it }
        val bmp = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val frames = (seconds * FPS).toInt()
        val dt = 1f / FPS
        // settle springs before the first frame
        repeat(30) { scene.update(dt, src.s.copy(positionAt = SystemClock.elapsedRealtime())) }
        val start = SystemClock.elapsedRealtime()
        src.clock = start
        src.s = src.s.copy(positionAt = start)
        for (f in 0 until frames) {
            val t = f * dt
            src.clock = start + (t * 1000).toLong()
            script(scene, t, f)
            // positions are extrapolated against the real clock; give the state a fake "now"
            val st = src.s
            val nowReal = SystemClock.elapsedRealtime()
            val shifted = st.copy(positionAt = st.positionAt - src.clock + nowReal)
            val rested = scene.still
            scene.update(dt, shifted)
            if (scene.still != rested) Log.i(TAG, "reel $name: ${if (scene.still) "still" else "moving"} at %.2f s".format(t))
            if (f % every != 0) continue
            scene.draw(canvas, SIZE.toFloat())
            FileOutputStream(File(dir, "%03d.png".format(f / every))).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        Log.i(TAG, "reel $name: ${frames / every} frames")
    }

    private fun once(t: Float, at: Float) = t >= at && t < at + 1f / FPS - 1e-4f

    /** Crown scrolls down the up-next wheel, then back up to now-playing. */
    private fun crown(context: Context, tunes: List<Track>) {
        val src = Scripted(base(tunes, 0, 0.3f, true))
        reel(context, "crown", 7.2f, src) { scene, t, _ ->
            for (at in floatArrayOf(0.8f, 1.6f, 2.4f, 3.2f)) if (once(t, at)) scene.scroll(1, src.s)
            for (at in floatArrayOf(4.4f, 5.0f, 5.6f, 6.2f)) if (once(t, at)) scene.scroll(-1, src.s)
        }
    }

    /** Squishy press on play/pause: the arm lifts, the record slows, then it all starts again. */
    private fun playPause(context: Context, tunes: List<Track>) {
        val src = Scripted(base(tunes, 1, 0.45f, true))
        val c = SIZE / 2f
        val y = c + c * 0.535f
        reel(context, "playpause", 5.4f, src) { scene, t, _ ->
            if (once(t, 0.8f) || once(t, 3.2f)) scene.down(c, y, SIZE.toFloat())
            if (once(t, 1.0f) || once(t, 3.4f)) scene.tap(c, y, SIZE.toFloat(), src, context)
        }
    }

    /** Next and previous: the record slides out the way it was sent and the new one slides in. */
    private fun skip(context: Context, tunes: List<Track>) {
        val src = Scripted(base(tunes, 0, 0.6f, true))
        val c = SIZE / 2f
        val y = c + c * 0.535f
        val nx = c + c * 0.43f
        val px = c - c * 0.43f
        reel(context, "skip", 4.8f, src) { scene, t, _ ->
            if (once(t, 0.7f)) scene.down(nx, y, SIZE.toFloat())
            if (once(t, 0.85f)) scene.tap(nx, y, SIZE.toFloat(), src, context)
            if (once(t, 2.5f)) scene.down(px, y, SIZE.toFloat())
            if (once(t, 2.65f)) scene.tap(px, y, SIZE.toFloat(), src, context)
        }
    }

    /** Tap the record, drag round the volume arc, let it tuck itself away. */
    private fun volume(context: Context, tunes: List<Track>) {
        val src = Scripted(base(tunes, 3, 0.25f, true))
        val c = SIZE / 2f
        val dy = c - c * 0.37f
        val rr = c * 0.62f
        reel(context, "volume", 7.4f, src) { scene, t, _ ->
            if (once(t, 0.6f)) scene.down(c, dy, SIZE.toFloat())
            if (once(t, 0.75f)) scene.tap(c, dy, SIZE.toFloat(), src, context)
            if (t in 1.5f..3.6f) {
                // finger travels from about 4 o'clock round the top to 10 o'clock and back a little
                val f = ((t - 1.5f) / 2.1f)
                val deg = 135f + 270f * (0.35f + 0.55f * kotlin.math.sin(f * Math.PI).toFloat())
                val rad = Math.toRadians(deg.toDouble())
                val x = c + rr * kotlin.math.cos(rad).toFloat()
                val yy = c + rr * kotlin.math.sin(rad).toFloat()
                if (once(t, 1.5f)) scene.down(x, yy, SIZE.toFloat())
                scene.drag(x, yy, SIZE.toFloat())
            }
            if (once(t, 3.6f)) scene.cancel()
        }
    }

    /** A title too long for its line rests, glides round to its start and rests again; pausing lets it finish, then all is still until play is pressed. */
    private fun title(context: Context, tunes: List<Track>) {
        val long = tunes[0].copy(title = "The Snail Who Sailed Away To Sea")
        val src = Scripted(base(listOf(long) + tunes.drop(1), 0, 0.7f, true))
        val c = SIZE / 2f
        val y = c + c * 0.535f
        reel(context, "title", 24f, src, every = 6) { scene, t, _ ->
            if (once(t, 12f) || once(t, 21f)) scene.down(c, y, SIZE.toFloat())
            if (once(t, 12.2f) || once(t, 21.2f)) scene.tap(c, y, SIZE.toFloat(), src, context)
        }
    }

    /** Nothing playing: the sleepy record bobs; pressing the big button starts music. */
    private fun idle(context: Context, tunes: List<Track>) {
        val src = Scripted(MusicState(status = SourceStatus.READY, queue = tunes, queueIndex = -1))
        val c = SIZE / 2f
        val y = c + c * 0.42f
        reel(context, "idle", 5f, src) { scene, t, _ ->
            if (once(t, 2.2f)) scene.down(c, y, SIZE.toFloat())
            if (once(t, 2.4f)) scene.tap(c, y, SIZE.toFloat(), src, context)
        }
    }
}
