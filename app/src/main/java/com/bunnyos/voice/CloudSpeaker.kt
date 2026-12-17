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
import com.bunnyos.friends.face.VisemeTimeline
import java.util.concurrent.Executors

/**
 * The natural voice. Asks the gateway for audio of the Friend saying the sentence, plays it, and moves
 * the mouth with the loudness of the real decoded audio (the AudioTrack's own position is the clock).
 *
 * The offline [fallback] says the sentence instead when voice is off, there is no token or network, the
 * cloud has just failed twice, the request errors, or the first audio is slower than
 * [CloudVoicePolicy.FIRST_AUDIO_MS]. Late audio is still cached for next time. Repeated lines come
 * from [cache] with no wait at all.
 *
 * Main thread only. Same contract as [Speaker].
 */
internal class CloudSpeaker(
    context: Context,
    private val friend: () -> Animal,
    private val fallback: Speaker,
    private val now: () -> Long = SystemClock::elapsedRealtime,
    private val enabled: () -> Boolean,
    private val gateway: () -> Pair<String, String>?,
    private val cache: AudioCache = AudioCache(),
) : Speaker {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val audio = app.getSystemService(AudioManager::class.java)
    private val network = app.getSystemService(ConnectivityManager::class.java)
    private val breaker = CloudBreaker(now)
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "cloud-voice").apply { isDaemon = true } }
    private val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANT)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private var current: Turn? = null
    private var focus: AudioFocusRequest? = null

    private inner class Turn(val text: String, val face: FriendFaceController, val onDone: () -> Unit) {
        val race = FirstAudioRace()
        var track: AudioTrack? = null
        var offline = false
        var finished = false
        val timeout = Runnable { if (current === this && race.timeout() != null) useOffline(this) }
    }

    override fun speak(text: String, face: FriendFaceController, onDone: () -> Unit) {
        stop()
        val clean = text.trim()
        val turn = Turn(clean, face, onDone)
        current = turn
        val slug = VoiceWorld.slug(friend().name)
        val key = cache.key(slug, clean)
        val cached = cache.get(key)
        if (clean.isEmpty()) return finish(turn)
        if (cached != null && enabled() && turn.race.audio() != null) return play(turn, cached)
        val gw = gateway()
        if (!CloudVoicePolicy.usable(enabled(), gw != null, online(), breaker.isOpen())) return useOffline(turn, force = true)
        main.postDelayed(turn.timeout, CloudVoicePolicy.FIRST_AUDIO_MS)
        io.execute {
            val result = runCatching { SpeakClient(gw!!.first, gw.second).fetch(clean, slug) }
            main.post {
                result.onSuccess { cache.put(key, it); breaker.worked() }.onFailure { breaker.failed(); Log.w(TAG, "cloud voice failed: ${it.javaClass.simpleName}") }
                if (current !== turn || turn.finished) return@post
                main.removeCallbacks(turn.timeout)
                val bytes = result.getOrNull()
                val outcome = if (bytes != null) turn.race.audio() else turn.race.failed()
                when (outcome) {
                    FirstAudioRace.Outcome.PLAY -> play(turn, bytes!!)
                    FirstAudioRace.Outcome.FALLBACK -> useOffline(turn)
                    null -> Unit // the deadline already sent this sentence to the offline voice
                }
            }
        }
    }

    /** Fetch lines in the background so they play at once later. Fire and forget; failures are ignored. */
    fun prefetch(lines: List<String>) {
        val gw = gateway() ?: return
        if (!enabled()) return
        val slug = VoiceWorld.slug(friend().name)
        for (line in lines) {
            val text = line.trim()
            if (text.isEmpty() || cache.get(cache.key(slug, text)) != null) continue
            io.execute {
                if (!online() || breaker.isOpen()) return@execute
                runCatching { SpeakClient(gw.first, gw.second).fetch(text, slug) }.onSuccess { cache.put(cache.key(slug, text), it) }
            }
        }
    }

    private fun useOffline(turn: Turn, force: Boolean = false) {
        if (turn.finished || current !== turn) return
        turn.offline = true
        if (!force) Log.d(TAG, "using the offline voice for this sentence")
        fallback.speak(turn.text, turn.face) { finish(turn) }
    }

    private fun play(turn: Turn, wavBytes: ByteArray) {
        val wav = WavPcm.parse(wavBytes)
        if (wav == null || wav.samples.isEmpty()) return useOffline(turn)
        if (!takeFocus()) return finish(turn)
        val rate = wav.rate
        val pcm = wav.samples
        val player = try {
            AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(pcm.size * 2)
                .build()
        } catch (e: RuntimeException) {
            giveFocus()
            return useOffline(turn)
        }
        player.write(pcm, 0, pcm.size)
        player.setNotificationMarkerPosition(pcm.size)
        player.setPlaybackPositionUpdateListener(object : AudioTrack.OnPlaybackPositionUpdateListener {
            override fun onMarkerReached(track: AudioTrack) { if (current === turn) finish(turn) }
            override fun onPeriodicNotification(track: AudioTrack) {}
        }, main)
        turn.track = player
        turn.face.setState(FaceState.SPEAKING)
        val head = PlaybackClock { (player.playbackHeadPosition.toLong() and 0xffffffffL) * 1000 / rate }
        if (pcm.size <= rate * 20 && rate in 8000..48000) turn.face.speak(SpeechEnvelope.fromPcm(pcm, rate), rate, head)
        else turn.face.speak(VisemeTimeline.fromText(turn.text, pcm.size * 1000L / rate), head)
        player.play()
    }

    override fun stop() {
        val turn = current ?: return
        current = null
        main.removeCallbacks(turn.timeout)
        turn.finished = true
        if (turn.offline) fallback.stop()
        release(turn)
    }

    private fun release(turn: Turn) {
        turn.track?.let { runCatching { it.stop() }; it.release() }
        turn.track = null
        if (!turn.offline) turn.face.stopSpeaking()
        giveFocus()
    }

    private fun finish(turn: Turn) {
        if (turn.finished) return
        turn.finished = true
        main.removeCallbacks(turn.timeout)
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

    private companion object { const val TAG = "CloudSpeaker" }
}
