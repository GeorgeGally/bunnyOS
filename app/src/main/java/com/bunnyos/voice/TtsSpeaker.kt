package com.bunnyos.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.audiofx.LoudnessEnhancer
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
import com.bunnyos.friends.face.VisemeTimeline
import com.bunnyos.sound.LevelMeter
import com.bunnyos.sound.Loudness
import com.bunnyos.volume.Volume
import java.io.File
import java.util.Locale
import java.util.UUID

/**
 * The watch's own voice. Android TextToSpeech with offline voices only: a voice that needs the
 * network is never chosen, and if the watch has no offline voice the sentence is skipped (it ends
 * at once) rather than sent anywhere. Each friend sounds different through [FriendVoices].
 *
 * The mouth follows the sound two ways:
 *  - Range timing: while the engine speaks, `onRangeStart` marks each word, and [SpeechTiming]
 *    rebuilds the viseme timeline against a [SpeechClock] that began at `onStart`.
 *  - Envelope: an engine that never reports ranges is remembered, and from then on each sentence is
 *    synthesised to a file, its loudness measured, and played through an AudioTrack whose real
 *    playback position is the clock.
 *
 * Recorded sentences go through the same normaliser as the natural voice. The engine plays live ones itself,
 * so those get a [LoudnessEnhancer] set from how loud that voice measured last time.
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
    private var job: Job? = null
    private var offline: List<Voice> = emptyList()
    private var poolSize = 0
    private var focus: AudioFocusRequest? = null
    /** How loud each installed voice speaks by itself, by voice name. */
    private val heardAt = HashMap<String, Double>()

    /** The engine never reported a word range, so sentences are measured instead. */
    var usesEnvelope = false

    private inner class Job(val text: String, val face: FriendFaceController, val onDone: () -> Unit) {
        val id = UUID.randomUUID().toString()
        val animal = friend()
        val voice = FriendVoices.of(animal)
        val clock = SpeechClock(now)
        val timing = SpeechTiming(text, voice.rate)
        var envelope = false
        var file: File? = null
        var track: AudioTrack? = null
        var started = false
        var finished = false
        var voiceName = ""
        var boost: LoudnessEnhancer? = null
        @Volatile var meter: LevelMeter? = null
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
        job = next
        if (!takeFocus()) { job = null; return finish(next) }
        val params = Bundle().apply { putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC) }
        Volume.raiseForVoice()
        next.face.setState(FaceState.SPEAKING)
        if (usesEnvelope) synthesise(engine, next, params) else {
            boost(next, params)
            val result = engine.speak(next.text, TextToSpeech.QUEUE_FLUSH, params, next.id)
            if (result != TextToSpeech.SUCCESS) finish(next)
        }
    }

    /** Plays the live sentence through its own audio session, made louder there. Without the effect it is said as it is. */
    private fun boost(next: Job, params: Bundle) {
        val gain = Loudness.gainFor(heardAt[next.voiceName] ?: ENGINE_DB, MAX_BOOST_DB).coerceAtLeast(0.0)
        val session = audio.generateAudioSessionId()
        if (session <= 0) return
        next.boost = runCatching { LoudnessEnhancer(session).apply { setTargetGain((gain * 100).toInt()); enabled = true } }
            .onFailure { Log.w(TAG, "no loudness effect: ${it.javaClass.simpleName}") }.getOrNull() ?: return
        params.putInt(TextToSpeech.Engine.KEY_PARAM_SESSION_ID, session)
        Log.d(TAG, "loudness boost %.1f dB".format(Locale.US, gain))
    }

    private fun synthesise(engine: TextToSpeech, next: Job, params: Bundle) {
        next.envelope = true
        val out = File(app.cacheDir, "tts-${next.id}.wav").also { next.file = it }
        if (engine.synthesizeToFile(next.text, params, out, next.id) != TextToSpeech.SUCCESS) finish(next)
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
        current.track?.let { runCatching { it.stop() }; it.release() }
        current.track = null
        current.boost?.let { runCatching { it.release() } }
        current.boost = null
        current.file?.delete()
        current.clock.end()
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
            if (audioFormat == AudioFormat.ENCODING_PCM_16BIT && channelCount == 1 && sampleRateInHz >= 8000) current.meter = LevelMeter(sampleRateInHz)
        }

        override fun onAudioAvailable(utteranceId: String, audio: ByteArray) {
            val meter = job?.takeIf { it.id == utteranceId }?.meter ?: return
            val pcm = ShortArray(audio.size / 2)
            java.nio.ByteBuffer.wrap(audio).order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(pcm)
            meter.add(pcm)
        }

        override fun onStart(utteranceId: String) {
            main.post {
                val current = job?.takeIf { it.id == utteranceId && !it.envelope } ?: return@post
                current.started = true
                firstAudio()
                current.clock.start()
                current.face.speak(current.timing.timeline(), current.clock)
            }
        }

        override fun onRangeStart(utteranceId: String, start: Int, end: Int, frame: Int) {
            main.post {
                val current = job?.takeIf { it.id == utteranceId && it.started && !it.envelope } ?: return@post
                current.timing.onRange(start, current.clock.positionMs())
                // swapping the timeline mid-speech does not make the mouth jump
                current.face.speak(current.timing.timeline(), current.clock)
            }
        }

        override fun onDone(utteranceId: String) {
            main.post {
                val current = job?.takeIf { it.id == utteranceId } ?: return@post
                if (current.envelope) return@post playRecorded(current)
                current.meter?.level()?.takeIf { it.rmsDb > Loudness.SILENT_DB }?.let {
                    heardAt[current.voiceName] = it.rmsDb
                    Log.d(TAG, "loudness of the engine $it")
                }
                Log.d(TAG, "done after ${current.clock.positionMs()} ms, ${current.timing.rangesHeard} of ${current.timing.wordCount} words ranged")
                // an engine that spoke a whole sentence and never named a word cannot drive the mouth
                if (current.timing.wordCount >= 2 && current.timing.rangesHeard == 0) usesEnvelope = true
                finish(current)
            }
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

    /** Envelope path: play the synthesised file and let its loudness move the mouth. */
    private fun playRecorded(current: Job) {
        val wav = current.file?.let { runCatching { it.readBytes() }.getOrNull() }?.let(WavPcm::parse)
        if (wav == null || wav.samples.isEmpty()) return finish(current)
        val rate = wav.rate
        val pcm = Loudness.normalise(wav.samples, rate)
        Log.d(TAG, "loudness before ${Loudness.measure(wav.samples, rate)} after ${Loudness.measure(pcm, rate)}")
        val player = AudioTrack.Builder()
            .setAudioAttributes(attrs)
            .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(pcm.size * 2)
            .build()
        player.write(pcm, 0, pcm.size)
        player.setNotificationMarkerPosition(pcm.size)
        player.setPlaybackPositionUpdateListener(object : AudioTrack.OnPlaybackPositionUpdateListener {
            override fun onMarkerReached(track: AudioTrack) { if (job === current) finish(current) }
            override fun onPeriodicNotification(track: AudioTrack) {}
        }, main)
        current.track = player
        current.started = true
        val head = PlaybackClock { (player.playbackHeadPosition.toLong() and 0xffffffffL) * 1000 / rate }
        if (pcm.size <= rate * 20 && rate in 8000..48000) current.face.speak(SpeechEnvelope.fromPcm(pcm, rate), rate, head)
        else current.face.speak(VisemeTimeline.fromText(current.text, pcm.size * 1000L / rate), head)
        player.play()
        firstAudio()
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
                tts?.stop()
                finish(current)
            }
            // quieter music is the system's job; the voice carries on
            else -> Unit
        }
    }

    private companion object {
        const val TAG = "TtsSpeaker"
        const val MAX_BOOST_DB = 12.0
        /** How loud Google's offline voices measure on the Pixel Watch 2, for a voice not heard yet. */
        const val ENGINE_DB = -17.0
    }
}
