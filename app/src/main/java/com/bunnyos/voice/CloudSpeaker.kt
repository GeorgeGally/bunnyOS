package com.bunnyos.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.bunnyos.friends.Animal
import com.bunnyos.friends.face.FaceState
import com.bunnyos.friends.face.FriendFaceController
import com.bunnyos.friends.face.PlaybackClock
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors

/**
 * The natural voice. Asks the gateway for audio of the Friend saying the sentence and plays it as it
 * arrives (a tenth of a second in hand starts it), moving the mouth with the loudness of the audio being
 * played (the AudioTrack's own position is the clock).
 *
 * The offline [fallback] says the sentence instead when voice is off, there is no token or network, the
 * cloud has just failed twice, the request errors, or the first audio is slower than
 * [CloudVoicePolicy.FIRST_AUDIO_MS]. Repeated lines come from [cache] with no wait at all, and
 * [prefetch] opens the connection and fetches the common lines ahead.
 *
 * Main thread only, except the network reads. Same contract as [Speaker].
 */
internal class CloudSpeaker(
    context: Context,
    private val friend: () -> Animal,
    private val fallback: Speaker,
    now: () -> Long = SystemClock::elapsedRealtime,
    private val enabled: () -> Boolean,
    private val gateway: () -> Pair<String, String>?,
    private val cache: AudioCache = AudioCache(),
) : Speaker {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var firstAudio: () -> Unit = {}
    private val prefetching = java.util.concurrent.atomic.AtomicBoolean(false)

    override fun preload(text: String) {
        val gw = gateway() ?: return
        if (!enabled()) return
        val slug = VoiceWorld.slug(friend().name)
        io.execute { fetchLine(gw, slug, text.trim()) }
    }

    /**
     * Makes every greeting in [lines] play at once: kept ones are read from the watch into memory, missing ones are
     * fetched one by one (each name leaves the watch only for that single request) and kept. Files for lines no longer
     * wanted (a name the parent changed) are removed. Best effort; works off the main thread.
     */
    fun prepareGreetings(lines: List<String>, store: com.bunnyos.talk.TalkStore) {
        val slug = VoiceWorld.slug(friend().name)
        io.execute {
            val keep = lines.map { GreetingAudio.key(slug, it) }.toSet()
            runCatching { store.trimGreetings(keep) }
            for (line in lines) {
                val memKey = cache.key(slug, line)
                if (cache.get(memKey) != null) continue
                val file = GreetingAudio.key(slug, line)
                val kept = store.greeting(file)
                if (kept != null) { cache.put(memKey, kept); continue }
                val gw = gateway() ?: continue
                if (!enabled() || !online() || breaker.isOpen()) continue
                val all = ByteArrayOutputStream()
                val ok = runCatching { SpeakClient(gw.first, gw.second).stream(line, slug, { false }, {}, { all.write(it) }) }.isSuccess
                if (ok && all.size() > 0) {
                    cache.put(memKey, all.toByteArray())
                    runCatching { store.saveGreeting(file, all.toByteArray()) }
                }
                Log.d(TAG, "greeting ${if (ok) "ready" else "failed"} ${all.size()}B")
                Thread.sleep(PREFETCH_GAP_MS)
            }
        }
    }

    override fun onFirstAudio(listener: () -> Unit) { firstAudio = listener; fallback.onFirstAudio(listener) }
    private val audio = app.getSystemService(AudioManager::class.java)
    private val network = app.getSystemService(ConnectivityManager::class.java)
    private val breaker = CloudBreaker(now)
    private val io = Executors.newCachedThreadPool { r -> Thread(r, "cloud-voice").apply { isDaemon = true } }
    private val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANT)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private var current: Turn? = null
    private var focus: AudioFocusRequest? = null

    private inner class Turn(val text: String, val face: FriendFaceController, val onDone: () -> Unit) {
        val race = FirstAudioRace()
        @Volatile var cancelled = false
        var track: AudioTrack? = null
        var offline = false
        var finished = false
        @Volatile var rate = SpeakClient.DEFAULT_RATE
        var beginPosted = false
        val held = ByteArrayOutputStream()     // everything received, for the cache
        val waiting = ByteArrayOutputStream()  // received before playback started
        var carry = -1                         // a lone byte left by an odd-sized chunk
        @Volatile var written = 0L
        var started = false
        var lastHead = -1L
        var movedAt = SystemClock.uptimeMillis()
        var done = false
        var fromCache = false
        var envelope: StreamingEnvelope? = null
        val timeout = Runnable {
            if (current === this && race.timeout() != null) { cancelled = true; useOffline(this) }
        }
        val poll = object : Runnable {
            override fun run() {
                val t = track ?: return
                if (current !== this@Turn || finished) return
                val head = t.playbackHeadPosition.toLong() and 0xffffffffL
                if (done && head >= written) return finish(this@Turn)
                // sound is waiting but the output never drains (a stuck audio sink): give up instead of speaking for ever
                val now = SystemClock.uptimeMillis()
                if (head != lastHead || head >= written) { lastHead = head; movedAt = now }
                else if (now - movedAt > STALL_MS) { Log.w(TAG, "audio output stalled, ending the sentence"); return finish(this@Turn) }
                main.postDelayed(this, POLL_MS)
            }
        }
    }

    override fun speak(text: String, face: FriendFaceController, onDone: () -> Unit) {
        stop()
        val clean = text.trim()
        val turn = Turn(clean, face, onDone)
        current = turn
        if (clean.isEmpty()) return finish(turn)
        val slug = VoiceWorld.slug(friend().name)
        val key = cache.key(slug, clean)
        val cached = cache.get(key)
        if (cached != null && enabled()) {
            turn.fromCache = true
            turn.held.write(cached)
            turn.waiting.write(cached)
            return complete(turn, key, ok = true, store = false)
        }
        val gw = gateway()
        if (!CloudVoicePolicy.usable(enabled(), gw != null, online(), breaker.isOpen())) return useOffline(turn)
        main.postDelayed(turn.timeout, CloudVoicePolicy.FIRST_AUDIO_MS)
        io.execute {
            val ok = runCatching {
                SpeakClient(gw!!.first, gw.second).stream(clean, slug, { turn.cancelled },
                    onRate = { r -> turn.rate = r },
                    onChunk = { bytes -> feed(turn, bytes) })
            }.onFailure { Log.w(TAG, "cloud voice failed: ${it.javaClass.simpleName}") }.isSuccess
            main.post {
                if (turn.cancelled) return@post
                if (ok) breaker.worked() else breaker.failed()
                if (current === turn && !turn.finished) complete(turn, key, ok, store = true)
            }
        }
    }

    /**
     * More audio for [turn], on the network thread: once the voice has started it goes straight into the
     * AudioTrack, so a busy main thread cannot starve it. Before that it is kept until a tenth of a second
     * is in hand, then the main thread starts the voice.
     */
    private fun feed(turn: Turn, bytes: ByteArray) {
        var start = false
        synchronized(turn) {
            if (turn.cancelled || turn.finished) return
            turn.held.write(bytes)
            if (turn.started) return push(turn, bytes)
            turn.waiting.write(bytes)
            if (turn.waiting.size() >= PREBUFFER_BYTES && !turn.beginPosted) { turn.beginPosted = true; start = true }
        }
        if (start) main.post {
            if (current !== turn || turn.finished || turn.started) return@post
            if (turn.race.audio() == null) return@post // the deadline passed: this sentence went to the offline voice
            main.removeCallbacks(turn.timeout)
            begin(turn)
        }
    }

    /** The stream ended ([ok]) or broke. A clip too short to fill the prebuffer starts here. */
    private fun complete(turn: Turn, key: String, ok: Boolean, store: Boolean) {
        turn.done = true
        main.removeCallbacks(turn.timeout)
        if (ok && store && turn.held.size() > 0) cache.put(key, turn.held.toByteArray())
        if (!turn.started) {
            if (turn.offline) return // the deadline already sent this sentence to the offline voice
            val sound = ok && turn.waiting.size() > 0
            if (sound) { if (turn.fromCache || turn.race.audio() != null) begin(turn) }
            else if (turn.race.failed() != null) useOffline(turn)
            return
        }
        synchronized(turn) { turn.envelope?.finish() }
    }

    private fun begin(turn: Turn) {
        val rate = turn.rate
        val player = try {
            AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(rate * 2 * MAX_SECONDS)
                .build()
        } catch (e: RuntimeException) {
            turn.cancelled = true
            return useOffline(turn)
        }
        if (!takeFocus()) { player.release(); turn.cancelled = true; return finish(turn) }
        val env = StreamingEnvelope(rate)
        synchronized(turn) {
            turn.track = player
            turn.envelope = env
            val first = turn.waiting.toByteArray()
            turn.waiting.reset()
            push(turn, first)
            turn.started = true
        }
        if (turn.done) env.finish()
        turn.face.setState(FaceState.SPEAKING)
        val head = PlaybackClock { (player.playbackHeadPosition.toLong() and 0xffffffffL) * 1000 / rate }
        turn.face.speak(env, rate, head)
        player.play()
        firstAudio()
        main.postDelayed(turn.poll, POLL_MS)
    }

    /** Caller holds the turn's lock. */
    private fun push(turn: Turn, bytes: ByteArray) {
        val t = turn.track ?: return
        var data = bytes
        if (turn.carry >= 0) { data = byteArrayOf(turn.carry.toByte()) + data; turn.carry = -1 }
        if (data.size % 2 == 1) { turn.carry = data.last().toInt() and 0xff; data = data.copyOf(data.size - 1) }
        val shorts = ShortArray(data.size / 2) { ((data[it * 2].toInt() and 0xff) or (data[it * 2 + 1].toInt() shl 8)).toShort() }
        if (shorts.isEmpty()) return
        turn.envelope?.append(shorts)
        // the buffer holds MAX_SECONDS, so a sentence always fits; a longer clip is cut at that point
        val n = t.write(shorts, 0, shorts.size, AudioTrack.WRITE_NON_BLOCKING)
        if (n > 0) turn.written += n
        if (n != shorts.size) Log.w(TAG, "audio buffer refused ${shorts.size - maxOf(n, 0)} of ${shorts.size} samples (write=$n)")
    }

    /**
     * Open the connection and fetch the common lines ahead so they play at once later, one after the other
     * (a burst of parallel requests made the gateway drop some). Failures are ignored.
     */
    fun prefetch(lines: List<String>) {
        val gw = gateway() ?: return
        if (!enabled()) return
        val slug = VoiceWorld.slug(friend().name)
        if (!prefetching.compareAndSet(false, true)) return // the page coming and going must not start a second round
        io.execute {
            try {
                if (online()) SpeakClient(gw.first, gw.second).warm()
                for (line in lines) if (fetchLine(gw, slug, line.trim())) Thread.sleep(PREFETCH_GAP_MS)
            } finally { prefetching.set(false) }
        }
    }

    /** True when a request was made (so the caller paces the next one). */
    private fun fetchLine(gw: Pair<String, String>, slug: String, text: String): Boolean {
        if (text.isEmpty() || cache.get(cache.key(slug, text)) != null) return false
        if (!online() || breaker.isOpen()) return false
        val all = ByteArrayOutputStream()
        val ok = runCatching { SpeakClient(gw.first, gw.second).stream(text, slug, { false }, {}, { all.write(it) }) }.isSuccess
        if (ok && all.size() > 0) cache.put(cache.key(slug, text), all.toByteArray())
        Log.d(TAG, "prefetch ${if (ok) "ok" else "failed"} ${all.size()}B: ${text.take(30)}")
        return true
    }

    private fun useOffline(turn: Turn) {
        if (turn.finished || current !== turn || turn.offline) return
        turn.offline = true
        turn.cancelled = true
        fallback.speak(turn.text, turn.face) { finish(turn) }
    }

    override fun stop() {
        val turn = current ?: return
        current = null
        main.removeCallbacks(turn.timeout)
        main.removeCallbacks(turn.poll)
        turn.cancelled = true
        turn.finished = true
        if (turn.offline) fallback.stop()
        release(turn)
    }

    private fun release(turn: Turn) {
        synchronized(turn) {
            turn.track?.let { runCatching { it.stop() }; it.release() }
            turn.track = null
        }
        if (!turn.offline) turn.face.stopSpeaking()
        giveFocus()
    }

    private fun finish(turn: Turn) {
        if (turn.finished) return
        turn.finished = true
        turn.cancelled = true
        main.removeCallbacks(turn.timeout)
        main.removeCallbacks(turn.poll)
        if (current === turn) current = null
        release(turn)
        turn.onDone()
    }

    fun shutdown() {
        stop()
        io.shutdown()
    }

    private fun online(): Boolean {
        val n = network?.activeNetwork ?: return false
        return network.getNetworkCapabilities(n)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }

    private fun takeFocus(): Boolean {
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attrs)
            .setWillPauseWhenDucked(false)
            .setOnAudioFocusChangeListener({ change -> main.post { onFocus(change) } }, main)
            .build()
        val got = audio.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (got) focus = request
        return got
    }

    private fun giveFocus() {
        focus?.let { audio.abandonAudioFocusRequest(it) }
        focus = null
    }

    private fun onFocus(change: Int) {
        val turn = current ?: return
        if (turn.offline) return
        if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) finish(turn)
    }

    private companion object {
        const val TAG = "CloudSpeaker"
        const val POLL_MS = 40L
        const val STALL_MS = 3_000L
        /** The gateway allows 30 spoken lines a minute: leave room for the child's own sentences. */
        const val PREFETCH_GAP_MS = 2_600L
        const val MAX_SECONDS = 20
        /** 0.1 s of 24 kHz mono 16-bit audio: enough to start without a stutter, small enough to feel instant. */
        const val PREBUFFER_BYTES = 4_800
    }
}
