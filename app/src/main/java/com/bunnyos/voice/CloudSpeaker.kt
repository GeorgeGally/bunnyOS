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
import com.bunnyos.sound.LevelMeter
import com.bunnyos.sound.Loudness
import com.bunnyos.sound.SpeechNormaliser
import com.bunnyos.volume.Volume
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * The natural voice. Asks the gateway for audio of the Friend saying the sentence and plays it as it
 * arrives (a tenth of a second in hand starts it), moving the mouth with the loudness of the audio being
 * played (the AudioTrack's own position is the clock).
 *
 * The offline [fallback] says the sentence instead when voice is off, there is no token or network, the
 * cloud has just failed twice, the request errors, or the first audio is slower than
 * [CloudVoicePolicy.FIRST_AUDIO_MS]. When the audio breaks off in the middle (the watch often loses Wi-Fi) it says the
 * sentence again from the start, so the child never gets half an answer. Repeated lines come from [cache] with no wait at all, and
 * [prefetch] fetches the few common lines ahead, once.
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
    private val cache: AudioCache = kept,
) : Speaker {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var firstAudio: () -> Unit = {}

    override fun preload(text: String) {
        val gw = gateway() ?: return
        if (!enabled()) return
        val slug = VoiceWorld.slug(friend().name)
        io.execute { fetchLine(gw, slug, text.trim()) }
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

    private inner class Turn(val text: String, val face: FriendFaceController, val whole: Boolean, val onDone: () -> Unit) {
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
        val watch = PlayWatch()
        var done = false
        var fromCache = false
        var envelope: StreamingEnvelope? = null
        val slug = VoiceWorld.slug(friend().name)
        var loud: SpeechNormaliser? = null
        var before: LevelMeter? = null
        var after: LevelMeter? = null
        val timeout = Runnable {
            if (current === this && race.timeout() != null) { cancelled = true; useOffline(this) }
        }
        val poll = object : Runnable {
            override fun run() {
                val t = track ?: return
                if (current !== this@Turn || finished) return
                val head = t.playbackHeadPosition.toLong() and 0xffffffffL
                when (watch.look(SystemClock.uptimeMillis(), head, written, done)) {
                    PlayWatch.Now.PLAYING -> main.postDelayed(this, POLL_MS)
                    PlayWatch.Now.FINISHED -> finish(this@Turn)
                    PlayWatch.Now.STALLED -> { Log.w(TAG, "audio output stalled, ending the sentence"); finish(this@Turn) }
                    PlayWatch.Now.STARVED -> { Log.w(TAG, "cloud voice ran dry, saying it again offline"); breaker.failed(); useOffline(this@Turn) }
                }
            }
        }
    }

    override fun speak(text: String, face: FriendFaceController, onDone: () -> Unit) = say(text, face, whole = false, onDone)

    override fun speakWhole(text: String, face: FriendFaceController, onDone: () -> Unit) = say(text, face, whole = true, onDone)

    private fun say(text: String, face: FriendFaceController, whole: Boolean, onDone: () -> Unit) {
        stop()
        val clean = text.trim()
        val turn = Turn(clean, face, whole, onDone)
        current = turn
        if (clean.isEmpty()) return finish(turn)
        val slug = turn.slug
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
        main.postDelayed(turn.timeout, if (whole) CloudVoicePolicy.WHOLE_MS else CloudVoicePolicy.FIRST_AUDIO_MS)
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

    override fun speakHere(text: String, face: FriendFaceController, onDone: () -> Unit) {
        stop()
        val turn = Turn(text.trim(), face, whole = false, onDone)
        current = turn
        if (turn.text.isEmpty()) finish(turn) else useOffline(turn)
    }

    /**
     * More audio for [turn], on the network thread: once the voice has started it goes straight into the
     * AudioTrack, so a busy main thread cannot starve it. Before that it is kept until a tenth of a second
     * is in hand, then the main thread starts the voice; a [Turn.whole] sentence waits for all of it ([complete]).
     */
    private fun feed(turn: Turn, bytes: ByteArray) {
        var start = false
        synchronized(turn) {
            if (turn.cancelled || turn.finished) return
            turn.held.write(bytes)
            if (turn.started) return push(turn, bytes)
            turn.waiting.write(bytes)
            if (!turn.whole && turn.waiting.size() >= PREBUFFER_BYTES && !turn.beginPosted) { turn.beginPosted = true; start = true }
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
        if (!ok) { Log.w(TAG, "cloud voice broke off, saying it again offline"); return useOffline(turn) }
        synchronized(turn) { end(turn) }
    }

    private fun begin(turn: Turn) {
        // played a little fast, which lifts the pitch: a smaller, cuter voice
        val rate = (turn.rate * CUTE).toInt()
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
        Volume.raiseForVoice()
        val env = StreamingEnvelope(rate)
        synchronized(turn) {
            turn.track = player
            turn.envelope = env
            turn.before = LevelMeter(rate)
            turn.after = LevelMeter(rate)
            val first = turn.waiting.toByteArray()
            turn.waiting.reset()
            // a clip that is all here is measured first; one still arriving starts from how loud this Friend was last time
            turn.loud = if (turn.done) SpeechNormaliser.fixed(rate, Loudness.gainFor(Loudness.measure(samples(first), rate).rmsDb))
                else SpeechNormaliser.streaming(rate, heardAt[turn.slug] ?: SpeechNormaliser.EXPECTED_DB)
            push(turn, first)
            if (turn.done) end(turn)
            // the buffer holds a whole sentence, and by default Android plays nothing until it is full: on a real watch
            // every sentence stayed silent until the stall check ended it
            if (android.os.Build.VERSION.SDK_INT >= 31) player.setStartThresholdInFrames(turn.written.toInt().coerceIn(1, PREBUFFER_BYTES / 2))
            turn.started = true
        }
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
        val raw = samples(data)
        turn.before?.add(raw)
        play(turn, t, turn.loud?.process(raw) ?: raw)
    }

    /** All the audio is in: plays what the normaliser held back. Caller holds the turn's lock. */
    private fun end(turn: Turn) {
        val t = turn.track ?: return
        play(turn, t, turn.loud?.flush() ?: return)
        turn.loud = null
        turn.envelope?.finish()
        val before = turn.before?.level() ?: return
        if (before.rmsDb > Loudness.SILENT_DB) heardAt[turn.slug] = before.rmsDb
        Log.d(TAG, "loudness before $before after ${turn.after?.level()}")
    }

    private fun samples(data: ByteArray) =
        ShortArray(data.size / 2) { ((data[it * 2].toInt() and 0xff) or (data[it * 2 + 1].toInt() shl 8)).toShort() }

    private fun play(turn: Turn, t: AudioTrack, shorts: ShortArray) {
        if (shorts.isEmpty()) return
        turn.after?.add(shorts)
        turn.envelope?.append(shorts)
        // the buffer holds MAX_SECONDS, so a sentence always fits; a longer clip is cut at that point
        val n = t.write(shorts, 0, shorts.size, AudioTrack.WRITE_NON_BLOCKING)
        if (n > 0) turn.written += n
        if (n != shorts.size) Log.w(TAG, "audio buffer refused ${shorts.size - maxOf(n, 0)} of ${shorts.size} samples (write=$n)")
    }

    /**
     * Makes the few [lines] that must play with no wait ready in memory: read from the watch's [store] when kept and fresh,
     * otherwise fetched one after the other (parallel requests made the gateway drop some) and kept. [PrefetchGate] lets this
     * run once per Friend while the app lives, however often the page comes and goes.
     */
    fun prefetch(lines: List<String>, store: com.bunnyos.talk.TalkStore) {
        if (!enabled()) return
        val gw = gateway() ?: return
        val slug = VoiceWorld.slug(friend().name)
        if (!gate.begin(slug, SystemClock.elapsedRealtime())) return
        io.execute {
            var complete = false
            try {
                runCatching { store.trimPhrases(lines.map { PhraseAudio.key(slug, it) }.toSet()) }
                // not stopping at the first failure would only knock on a dead network again
                complete = lines.all { line ->
                    val file = PhraseAudio.key(slug, line)
                    val kept = store.phrase(file, PhraseAudio.STALE_MS)
                    if (kept != null) { cache.put(cache.key(slug, line), kept); true }
                    else fetchLine(gw, slug, line.trim())?.also { runCatching { store.savePhrase(file, it) } } != null
                }
            } finally { gate.end(slug, complete, SystemClock.elapsedRealtime()) }
        }
    }

    /** The audio of [text], now in memory, or null when it could not be fetched. */
    private fun fetchLine(gw: Pair<String, String>, slug: String, text: String): ByteArray? {
        if (text.isEmpty()) return null
        cache.get(cache.key(slug, text))?.let { return it }
        if (!online() || breaker.isOpen()) return null
        val all = ByteArrayOutputStream()
        val ok = runCatching { SpeakClient(gw.first, gw.second).stream(text, slug, { false }, {}, { all.write(it) }) }.isSuccess
        Log.d(TAG, "prefetch ${if (ok) "ok" else "failed"} ${all.size()}B")
        if (!ok || all.size() == 0) return null
        return all.toByteArray().also { cache.put(cache.key(slug, text), it) }
    }

    private fun useOffline(turn: Turn) {
        if (turn.finished || current !== turn || turn.offline) return
        turn.cancelled = true
        if (turn.started) { main.removeCallbacks(turn.poll); release(turn) } // it had begun: let go of the sound and the mouth first
        turn.offline = true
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
        const val CUTE = 1.08
        /** Shared by every speaker the page makes, so scrolling away and back never fetches a line again. */
        val kept = AudioCache()
        val gate = PrefetchGate()
        /** How loud each Friend's natural voice arrived last time. */
        val heardAt = ConcurrentHashMap<String, Double>()
        const val MAX_SECONDS = 20
        /** 0.1 s of 24 kHz mono 16-bit audio: enough to start without a stutter, small enough to feel instant. */
        const val PREBUFFER_BYTES = 4_800
    }
}
