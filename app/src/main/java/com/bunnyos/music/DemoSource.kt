package com.bunnyos.music

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.SystemClock
import android.util.Log
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

/**
 * Five tiny music-box tunes synthesised on the watch, with made-up names, so the music page can
 * be played end to end on the emulator and on the board. It publishes a real [MediaSession], so
 * it also stands in for a music app when testing the session-reading path.
 */
class DemoSource : MusicSource {
    override val id = "demo"

    private class Tune(val track: Track, val notes: List<Note>, val bpm: Float, val bars: Int)
    private class Note(val beat: Float, val midi: Int, val len: Float, val gain: Float)

    private var tunes: List<Tune> = emptyList()
    private val pcm = arrayOfNulls<ShortArray>(5)

    @Volatile private var index = 0
    @Volatile private var playing = false
    @Volatile private var started = false
    /** Frames of the current tune already handed to the audio track. */
    @Volatile private var rendered = 0
    /** Track head position (frames) at which the current tune started sounding. */
    @Volatile private var tuneStartHead = 0L
    @Volatile private var silent = false

    private var audio: AudioTrack? = null
    private var thread: Thread? = null
    private var session: MediaSession? = null
    private var context: Context? = null

    /** The Friend is listening or speaking. */
    @Volatile private var hushed = false
    override val going get() = playing
    private var muted = false

    override fun mute(on: Boolean) { muted = on; audio?.setVolume(if (on) 0f else 1f) }

    override fun hush(on: Boolean) {
        if (hushed == on) return
        hushed = on
        if (playing) audio?.let { if (on) it.pause() else it.play() }
        publish()
    }

    override fun resume() { silent = false; super.resume() }

    override val state: MusicState
        get() {
            val t = tunes.getOrNull(index) ?: return MusicState()
            val now = SystemClock.elapsedRealtime()
            val pos = positionFrames() * 1000L / RATE
            return MusicState(
                status = SourceStatus.READY,
                track = if (started) t.track else null,
                playing = playing && !hushed,
                positionMs = pos.coerceIn(0L, t.track.durationMs),
                positionAt = now,
                queue = tunes.map { it.track },
                queueIndex = index,
                canPrevious = true,
                canNext = true,
            )
        }

    private fun positionFrames(): Long {
        val a = audio ?: return 0L
        val head = a.playbackHeadPosition.toLong() and 0xFFFFFFFFL
        return (head - tuneStartHead).coerceAtLeast(0L)
    }

    override fun start(context: Context) {
        this.context = context.applicationContext
        if (tunes.isEmpty()) tunes = buildTunes(context)
        if (session == null) session = MediaSession(context.applicationContext, "bunnyOS demo").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() { if (!playing) playPause() }
                override fun onPause() { if (playing) playPause() }
                override fun onSkipToNext() = next()
                override fun onSkipToPrevious() = previous()
                override fun onSkipToQueueItem(id: Long) = playQueueItem(id.toInt())
            }, android.os.Handler(android.os.Looper.getMainLooper()))
            isActive = true
        }
        publish()
    }

    /** The demo tracks' metadata, without touching audio or the session. */
    fun tracks(context: Context): List<Track> = buildTunes(context).map { it.track }

    override fun stop() {
        // The demo keeps playing in the background like a real player; nothing to release here.
    }

    /** Release audio and session; used when switching to another source. */
    fun release() {
        playing = false
        thread?.interrupt(); thread = null
        audio?.release(); audio = null
        session?.release(); session = null
        started = false
    }

    /** Debug staging: show a track without sound, at a given progress. */
    fun stage(trackIndex: Int, progress: Float, play: Boolean) {
        silent = true
        started = true
        index = trackIndex.coerceIn(0, tunes.size - 1)
        ensureAudio()
        val a = audio ?: return
        a.pause(); a.flush()
        val frames = (tunes[index].track.durationMs * progress / 1000f * RATE).toInt()
        rendered = frames
        tuneStartHead = -frames.toLong()
        playing = play
        if (play) a.play()
        publish()
    }

    /** Debug staging: replace a title, for the long-title review. */
    fun retitle(title: String) {
        val i = index
        tunes = tunes.mapIndexed { k, t -> if (k == i) Tune(t.track.copy(title = title), t.notes, t.bpm, t.bars) else t }
        publish()
    }

    override fun playPause() {
        if (!started) { started = true; switchTo(index, true); return }
        val a = ensureAudio() ?: return
        playing = !playing
        if (playing && !hushed) a.play() else a.pause()
        publish()
    }

    override fun next() = switchTo((index + 1) % tunes.size, playing || !started)
    override fun previous() {
        // Like every player: restart the song unless it has only just begun.
        if (started && positionFrames() > RATE * 3) switchTo(index, playing) else switchTo((index - 1 + tunes.size) % tunes.size, playing || !started)
    }

    override fun playQueueItem(index: Int) = switchTo(index.coerceIn(0, tunes.size - 1), true)

    override fun pauseIfPlaying() { if (playing) playPause() }

    override fun openMusic(context: Context) {
        silent = false
        if (!playing) playPause()
    }

    private fun switchTo(i: Int, play: Boolean) {
        started = true
        val a = ensureAudio() ?: return
        synchronized(this) {
            a.pause(); a.flush()
            index = i
            rendered = 0
            tuneStartHead = 0L
            playing = play
            if (play && !hushed) a.play()
        }
        publish()
    }

    private fun ensureAudio(): AudioTrack? {
        audio?.let { return it }
        val min = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val a = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(maxOf(min, RATE / 5 * 2))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        audio = a
        if (muted) a.setVolume(0f)
        thread = Thread({ pump(a) }, "bunnyOS-demo-audio").apply { isDaemon = true; start() }
        return a
    }

    /** Feeds the audio track; rolls on to the next tune when one ends. */
    private fun pump(a: AudioTrack) {
        val chunk = ShortArray(RATE / 20)
        try {
            while (!Thread.currentThread().isInterrupted) {
                if (!playing || hushed) { Thread.sleep(30); continue }
                val n: Int
                synchronized(this) {
                    val data = pcm(index)
                    if (rendered >= data.size) {
                        // tune finished: the next one starts once the current audio has drained
                        tuneStartHead += data.size
                        index = (index + 1) % tunes.size
                        rendered = 0
                        n = 0
                    } else {
                        n = minOf(chunk.size, data.size - rendered)
                        if (silent) chunk.fill(0, 0, n) else System.arraycopy(data, rendered, chunk, 0, n)
                        rendered += n
                    }
                }
                if (n == 0) { publish(); continue }
                a.write(chunk, 0, n)
            }
        } catch (_: InterruptedException) {
        } catch (e: IllegalStateException) {
            Log.w(TAG, "audio stopped", e)
        }
    }

    private fun pcm(i: Int): ShortArray = pcm[i] ?: render(tunes[i]).also { pcm[i] = it }

    private fun publish() {
        val s = session ?: return
        val t = tunes.getOrNull(index)?.track ?: return
        s.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, t.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, t.artist)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, t.durationMs)
                .apply { t.art?.let { putBitmap(MediaMetadata.METADATA_KEY_ART, it) } }
                .build()
        )
        s.setQueue(tunes.mapIndexed { k, tune ->
            MediaSession.QueueItem(
                android.media.MediaDescription.Builder().setTitle(tune.track.title).setSubtitle(tune.track.artist)
                    .setMediaId(tune.track.id).setIconBitmap(tune.track.art).build(),
                k.toLong()
            )
        })
        s.setPlaybackState(
            PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
                    PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_SKIP_TO_QUEUE_ITEM)
                .setState(if (playing && !hushed) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                    positionFrames() * 1000L / RATE, if (playing && !hushed) 1f else 0f, SystemClock.elapsedRealtime())
                .setActiveQueueItemId(index.toLong())
                .build()
        )
    }

    private fun buildTunes(context: Context): List<Tune> {
        val specs = NAMES.mapIndexed { i, (title, artist) -> Triple(title, artist, i) }
        val scale = intArrayOf(0, 2, 4, 7, 9, 12, 14, 16, 19, 21)
        val bpms = floatArrayOf(112f, 76f, 132f, 96f, 84f)
        val roots = intArrayOf(72, 67, 74, 69, 65)
        val barsOf = intArrayOf(20, 12, 24, 16, 14)
        return specs.mapIndexed { i, (title, artist, seed) ->
            val rnd = java.util.Random(seed * 7919L + 17L)
            val notes = ArrayList<Note>()
            val bars = barsOf[i]
            // a four-bar phrase, repeated with small variations over a I-vi-IV-V bass
            val phrase = IntArray(16) { scale[rnd.nextInt(7)] }
            val chords = intArrayOf(0, -3, -7, -5)
            for (bar in 0 until bars) {
                for (step in 0 until 4) {
                    val k = (bar % 4) * 4 + step
                    if (i == 1 && step % 2 == 1) continue
                    var p = phrase[k]
                    if (bar >= 8 && rnd.nextFloat() < 0.25f) p = scale[rnd.nextInt(8)]
                    notes += Note(bar * 4f + step, roots[i] + p, 1.6f, 0.5f)
                }
                notes += Note(bar * 4f, roots[i] - 24 + chords[bar % 4], 3.6f, 0.32f)
                notes += Note(bar * 4f + 2f, roots[i] - 12 + chords[bar % 4] + 7, 1.6f, 0.16f)
            }
            val beats = bars * 4f + 2f
            val ms = (beats * 60000f / bpms[i]).toLong()
            Tune(Track("demo-$i", title, artist, ms, DemoArt.paint(i)), notes, bpms[i], bars)
        }
    }

    /** Music-box voice: a sine and a soft octave with a bell-like decay. */
    private fun render(t: Tune): ShortArray {
        val spb = RATE * 60f / t.bpm
        val total = (t.track.durationMs * RATE / 1000L).toInt()
        val buf = FloatArray(total)
        for (n in t.notes) {
            val start = (n.beat * spb).toInt()
            val len = minOf((n.len * spb).toInt() + RATE, total - start)
            val f = 440.0 * 2.0.pow((n.midi - 69) / 12.0)
            val w = 2.0 * PI * f / RATE
            val decay = if (n.midi < 60) 2.2 else 3.4
            for (s in 0 until len) {
                val tt = s.toDouble() / RATE
                val env = minOf(1.0, s / 60.0) * exp(-decay * tt)
                val v = (sin(w * s) + 0.28 * sin(2 * w * s) + 0.08 * sin(3.01 * w * s)) * env * n.gain
                buf[start + s] += v.toFloat()
            }
        }
        val out = ShortArray(total)
        val fadeIn = RATE / 50
        val fadeOut = RATE
        for (s in 0 until total) {
            var g = 0.3f
            if (s < fadeIn) g *= s.toFloat() / fadeIn
            if (s > total - fadeOut) g *= (total - s).toFloat() / fadeOut
            out[s] = (buf[s] * g * 32767f).coerceIn(-32767f, 32767f).toInt().toShort()
        }
        return out
    }

    companion object {
        private const val TAG = "bunnyOS.music"
        const val RATE = 22050
        private val NAMES = listOf("Pebble Parade" to "The Dumplings", "Moon Bakery" to "Sleepy Orchestra", "Puddle Jump" to "bunnyOS band",
            "Snail Mail" to "The Dumplings", "Cloud Cushion" to "Sleepy Orchestra")
        val SONGS = NAMES.mapIndexed { i, (title, artist) -> Track("demo-$i", title, artist, 0L) }
    }
}
