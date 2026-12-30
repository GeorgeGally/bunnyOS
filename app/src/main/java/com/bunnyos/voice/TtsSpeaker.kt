package com.bunnyos.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import com.bunnyos.friends.Animal
import com.bunnyos.friends.face.FaceState
import com.bunnyos.friends.face.FriendFaceController
import com.bunnyos.friends.face.PlaybackClock
import com.bunnyos.sound.LevelMeter
import com.bunnyos.sound.Loudness
import com.bunnyos.sound.SpeechNormaliser
import com.bunnyos.volume.Volume
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

/**
 * The watch's own voice. Android TextToSpeech with offline voices only: a voice that needs the
 * network is never chosen, and if the watch has no offline voice the sentence is skipped (it ends
 * at once) rather than sent anywhere. Each friend sounds different through [FriendVoices].
 *
 * The engine only makes the sound; it is played here. Left to play it itself the engine needed an audio effect to be
 * loud enough, which pushed the peaks to full scale, and it plays while still working, so a busy watch can leave gaps.
 * Here each piece goes through the same normaliser as the natural voice (with its headroom) into an AudioTrack, which
 * starts once [HeadStart] says the rest will arrive in time. The mouth follows the loudness of what is being played.
 *
 * Main thread only. Audio uses the assistant usage on the speaker and holds transient focus that
 * lets other sound duck; another app taking focus cuts the sentence and calls [onDone].
 */
internal class TtsSpeaker(
    context: Context,
    private val friend: () -> Animal,
    private val now: () -> Long = SystemClock::elapsedRealtime,
) : Speaker {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var firstAudio: () -> Unit = {}

    override fun onFirstAudio(listener: () -> Unit) { firstAudio = listener }
    private val audio = app.getSystemService(AudioManager::class.java)
    private val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANT)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private var tts: TextToSpeech? = null
    private var ready = false
    private var failed = false
    private var queued: Job? = null
    @Volatile private var job: Job? = null
    private var offline: List<Voice> = emptyList()
    private var poolSize = 0
    private var focus: AudioFocusRequest? = null
    /** How loud each installed voice speaks by itself, by voice name. */
    private val heardAt = HashMap<String, Double>()

    private inner class Job(val text: String, val face: FriendFaceController, val onDone: () -> Unit) {
        val id = UUID.randomUUID().toString()
        val animal = friend()
        val voice = FriendVoices.of(animal)
        var askedAt = 0L
        val start = HeadStart(text.length, voice.rate, CUSHION_MS)
        val refill = Refill()
        var file: File? = null
        var track: AudioTrack? = null
        var finished = false
        var voiceName = ""
        /** Set by the engine before its first sound. */
        @Volatile var rate = 0
        @Volatile var channels = 1
        var loud: SpeechNormaliser? = null
        var before: LevelMeter? = null
        var after: LevelMeter? = null
        var envelope: StreamingEnvelope? = null
        /** Ready to play, not yet taken by the track. */
        val waiting = ArrayDeque<ShortArray>()
        var made = 0L
        var written = 0L
        var done = false
        var gaps = 0
        val watch = PlayWatch()
        val poll = object : Runnable {
            override fun run() {
                val t = track ?: return
                if (job !== this@Job || finished) return
                feed(this@Job, t)
                val head = t.playbackHeadPosition.toLong() and 0xffffffffL
                val done = done && waiting.isEmpty()
                if (head < written || !done) gaps = t.underrunCount
                when (refill.look((written - head) * 1000 / rate, done)) {
                    Refill.Do.PAUSE -> t.pause()
                    Refill.Do.RESUME -> {
                        if (Build.VERSION.SDK_INT >= 31) t.setStartThresholdInFrames(1)
                        t.play()
                    }
                    Refill.Do.NOTHING -> Unit
                }
                when (watch.look(SystemClock.uptimeMillis(), head, written, done)) {
                    PlayWatch.Now.PLAYING -> main.postDelayed(this, POLL_MS)
                    PlayWatch.Now.FINISHED -> { Log.d(TAG, "played $head frames at $rate Hz, gaps=$gaps pauses=${refill.pauses}, ${Volume.describe()}"); finish(this@Job) }
                    else -> { Log.w(TAG, "audio output stalled, ending the sentence"); finish(this@Job) }
                }
            }
        }
    }

    init {
        tts = TextToSpeech(app) { status ->
            main.post {
                if (status != TextToSpeech.SUCCESS) { failed = true; Log.w(TAG, "TextToSpeech init failed: $status") }
                else open()
                queued?.let { q -> queued = null; if (failed) finish(q) else begin(q) }
            }
        }
    }

    private fun open() {
        val engine = tts ?: return
        engine.setAudioAttributes(attrs)
        engine.setOnUtteranceProgressListener(listener)
        val installed = engine.voices.orEmpty().associateBy { it.name }
        val ranked = OfflineVoicePicker.rank(installed.values.map {
            VoiceInfo(it.name, it.locale.language, it.locale.country, it.quality, it.isNetworkConnectionRequired,
                it.features.orEmpty().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED))
        })
        // best voices first; friends share out only those close to the best (see OfflineVoicePicker)
        offline = OfflineVoicePicker.pool(ranked).mapNotNull { installed[it.name] } + ranked.drop(OfflineVoicePicker.pool(ranked).size).mapNotNull { installed[it.name] }
        poolSize = OfflineVoicePicker.pool(ranked).size
        ready = true
        if (offline.isEmpty()) Log.w(TAG, "no offline English voice installed") else Log.d(TAG, "offline voices (best first, $poolSize shared): ${offline.map { it.name + '/' + it.quality }}")
    }

    override fun speak(text: String, face: FriendFaceController, onDone: () -> Unit) {
        stop()
        val clean = text.trim()
        val next = Job(clean, face, onDone)
        if (clean.isEmpty()) { finish(next); return }
        when {
            failed -> finish(next)
            !ready -> queued = next
            else -> begin(next)
        }
    }

    private fun begin(next: Job) {
        val engine = tts ?: return finish(next)
        val voice = offline.getOrNull(next.voice.slot.coerceAtLeast(0).let { if (poolSize == 0) 0 else it % poolSize })
        if (voice == null) { Log.w(TAG, "speaking skipped: no offline voice"); return finish(next) }
        engine.voice = voice
        engine.setPitch(next.voice.pitch)
        engine.setSpeechRate(next.voice.rate)
        next.voiceName = voice.name
        next.askedAt = now()
        job = next
        if (!takeFocus()) { job = null; return finish(next) }
        Volume.raiseForVoice()
        next.face.setState(FaceState.SPEAKING)
        Log.d(TAG, "speaking with ${voice.name} quality=${voice.quality} locale=${voice.locale} pitch=${next.voice.pitch} rate=${next.voice.rate} ${Volume.describe()}")
        // the file is only how the engine is asked not to play: the sound is taken as it is made
        val out = File(app.cacheDir, "tts-${next.id}.wav").also { next.file = it }
        if (engine.synthesizeToFile(next.text, Bundle(), out, next.id) != TextToSpeech.SUCCESS) finish(next)
    }

    /** More sound from the engine. */
    private fun take(current: Job, raw: ShortArray) {
        val rate = current.rate
        if (current.loud == null) {
            current.loud = SpeechNormaliser.streaming(rate, heardAt[current.voiceName] ?: ENGINE_DB, Loudness.FRIEND)
            current.before = LevelMeter(rate)
            current.after = LevelMeter(rate)
            current.envelope = StreamingEnvelope(rate)
        }
        current.before?.add(raw)
        queue(current, current.loud!!.process(raw))
        current.made += raw.size
        val playing = current.track
        if (playing != null) feed(current, playing)
        else if (current.start.ready(current.made * 1000 / rate, now())) play(current)
    }

    private fun queue(current: Job, pcm: ShortArray) {
        if (pcm.isEmpty()) return
        current.after?.add(pcm)
        current.envelope?.append(pcm)
        current.waiting.addLast(pcm)
    }

    /** The engine has made the whole sentence. */
    private fun complete(current: Job) {
        val loud = current.loud ?: return finish(current)
        queue(current, loud.flush())
        current.envelope?.finish()
        current.done = true
        val before = current.before?.level()
        if (before != null && before.rmsDb > Loudness.SILENT_DB) heardAt[current.voiceName] = before.rmsDb
        Log.d(TAG, "loudness before $before after ${current.after?.level()}; made ${current.made * 1000 / current.rate} ms of speech in ${now() - current.askedAt} ms")
        if (current.track == null) play(current)
    }

    private fun play(current: Job) {
        val rate = current.rate
        val format = AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
        // older Androids play nothing until the buffer is full, so there it is kept small
        val small = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT) * 2
        val player = try {
            AudioTrack.Builder().setAudioAttributes(attrs).setAudioFormat(format).setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(if (Build.VERSION.SDK_INT >= 31) maxOf(small, rate * 2 * BUFFER_SECONDS) else small).build()
        } catch (e: RuntimeException) {
            Log.w(TAG, "no audio output: ${e.javaClass.simpleName}")
            return finish(current)
        }
        current.track = player
        feed(current, player)
        if (Build.VERSION.SDK_INT >= 31) player.setStartThresholdInFrames(current.written.toInt().coerceIn(1, rate / 10))
        current.face.speak(current.envelope!!, rate, PlaybackClock { (player.playbackHeadPosition.toLong() and 0xffffffffL) * 1000 / rate })
        player.play()
        firstAudio()
        main.postDelayed(current.poll, POLL_MS)
    }

    /** Hands the track as much as it has room for. */
    private fun feed(current: Job, t: AudioTrack) {
        while (true) {
            val next = current.waiting.firstOrNull() ?: return
            val n = t.write(next, 0, next.size, AudioTrack.WRITE_NON_BLOCKING)
            if (n <= 0) return
            current.written += n
            current.waiting.removeFirst()
            if (n < next.size) { current.waiting.addFirst(next.copyOfRange(n, next.size)); return }
        }
    }

    override fun stop() {
        queued = null
        val current = job ?: return
        job = null
        current.finished = true
        silence(current)
    }

    private fun silence(current: Job) {
        tts?.stop()
        main.removeCallbacks(current.poll)
        current.waiting.clear()
        current.track?.let { runCatching { it.stop() }; it.release() }
        current.track = null
        current.file?.delete()
        current.face.stopSpeaking()
        giveFocus()
    }

    /** Ends [target] on its own: tells the caller once. */
    private fun finish(target: Job) {
        if (target.finished) return
        target.finished = true
        if (job === target) job = null
        silence(target)
        target.onDone()
    }

    /** Release the engine when the speaker is no longer needed. */
    fun shutdown() {
        stop()
        tts?.shutdown()
        tts = null
        ready = false
    }

    private val listener = object : UtteranceProgressListener() {
        override fun onBeginSynthesis(utteranceId: String, sampleRateInHz: Int, audioFormat: Int, channelCount: Int) {
            val current = job?.takeIf { it.id == utteranceId } ?: return
            if (audioFormat != AudioFormat.ENCODING_PCM_16BIT) { Log.w(TAG, "the engine speaks in format $audioFormat, not 16-bit"); return }
            current.channels = channelCount.coerceAtLeast(1)
            current.rate = sampleRateInHz
        }

        override fun onAudioAvailable(utteranceId: String, audio: ByteArray) {
            val current = job?.takeIf { it.id == utteranceId && it.rate > 0 } ?: return
            val all = ByteBuffer.wrap(audio).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            val pcm = ShortArray(all.remaining() / current.channels) { all.get(it * current.channels) }
            main.post { if (job === current && !current.finished) take(current, pcm) }
        }

        override fun onStart(utteranceId: String) {}

        override fun onDone(utteranceId: String) {
            main.post { job?.takeIf { it.id == utteranceId }?.let(::complete) }
        }

        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String) { onError(utteranceId, -1) }

        override fun onError(utteranceId: String, errorCode: Int) {
            main.post {
                val current = job?.takeIf { it.id == utteranceId } ?: return@post
                Log.w(TAG, "speech failed: $errorCode")
                finish(current)
            }
        }

        override fun onStop(utteranceId: String, interrupted: Boolean) {}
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
        val current = job ?: return
        when (change) {
            // a call, an alarm or another voice: stop talking, the sentence is not resumed
            AudioManager.AUDIOFOCUS_LOSS, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                finish(current)
            }
            // quieter music is the system's job; the voice carries on
            else -> Unit
        }
    }

    private companion object {
        const val TAG = "TtsSpeaker"
        const val POLL_MS = 40L
        /** The sound passes through the main thread, which is busiest just when a page opens and she says hello. */
        const val CUSHION_MS = 1_000L
        const val BUFFER_SECONDS = 4
        /** How loud Google's offline voices measure on the Pixel Watch 2, for a voice not heard yet. */
        const val ENGINE_DB = -17.0
    }
}
