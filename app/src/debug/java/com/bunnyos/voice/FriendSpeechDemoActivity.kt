package com.bunnyos.voice

import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.Gravity
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.bunnyos.face.Wav
import com.bunnyos.friends.FriendModel
import com.bunnyos.friends.FriendStore
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors

/** BV1a debug proof: existing selected Friend + local authored speech + played-frame mouth poses.
 * No microphone, model or network. Quantized cached full raster baseline, not production rig. */
class FriendSpeechDemoActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var image: ImageView
    private lateinit var status: TextView
    private lateinit var button: Button
    private lateinit var audio: AudioManager
    private var tts: TextToSpeech? = null
    private var ready = false
    private var foreground = false
    @Volatile private var generation = 0
    private var pending: File? = null
    private var track: AudioTrack? = null
    private var focus: AudioFocusRequest? = null
    private var frames: List<Bitmap> = emptyList()
    private var envelope: SpeechEnvelope? = null
    private var sampleCount = 0
    private var lastPose = -1
    private var playbackDeadline = 0L
    private var timeout: Runnable? = null
    private val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANT)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        audio = getSystemService(AudioManager::class.java)
        image = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        status = TextView(this).apply { textSize = 12f; gravity = Gravity.CENTER }
        button = Button(this).apply {
            text = "Speak"; isEnabled = false
            setOnClickListener { if (track != null || pending != null) stop("Stopped") else speak() }
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(32, 28, 32, 32)
            setBackgroundColor(0xfff8e9e2.toInt())
            addView(image, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(status); addView(button)
        })
        // Authored synthetic utterances only; remove any scratch left by a debug process death.
        cacheDir.listFiles()?.filter { it.name.startsWith("friend-demo-") }?.forEach { it.delete() }
        status.text = "Preparing selected Friend…"
        val look = FriendStore.get(this).state.value.look
        worker.execute {
            val result = runCatching {
                listOf(0f to 0f, .40f to 0f, .85f to 0f, .75f to 1f).map { (open, round) ->
                    val side = 280
                    val rgb = IntArray(side * side)
                    val depth = FloatArray(rgb.size)
                    FriendModel(look, open, round).build().render(0f, side, rgb, depth)
                    Bitmap.createBitmap(rgb, side, side, Bitmap.Config.ARGB_8888)
                }
            }
            main.post {
                if (isDestroyed) return@post
                frames = result.getOrDefault(emptyList())
                image.setImageBitmap(frames.firstOrNull())
                refreshReady()
            }
        }
        tts = TextToSpeech(this) { result ->
            main.post {
                if (isDestroyed || result != TextToSpeech.SUCCESS) return@post
                val engine = tts ?: return@post
                val voice = engine.voices.orEmpty().filter {
                    it.locale.language == Locale.ENGLISH.language &&
                        !it.isNetworkConnectionRequired &&
                        TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features
                }.maxByOrNull { it.quality }
                ready = voice != null && engine.setVoice(voice) == TextToSpeech.SUCCESS
                refreshReady()
            }
        }
    }

    private fun refreshReady() {
        button.isEnabled = ready && frames.size == 4
        status.text = if (button.isEnabled) "Tap Speak" else "Waiting for mesh / offline voice"
    }

    private fun quiet(): Boolean {
        val filter = getSystemService(NotificationManager::class.java).currentInterruptionFilter
        return audio.ringerMode != AudioManager.RINGER_MODE_NORMAL ||
            audio.getStreamVolume(AudioManager.STREAM_MUSIC) == 0 ||
            filter != NotificationManager.INTERRUPTION_FILTER_ALL
    }

    private fun speak() {
        if (!foreground || !hasWindowFocus() || !ready || frames.size != 4) return
        if (quiet()) { status.text = "Sound muted"; return }
        val engine = tts ?: return
        val g = ++generation
        val file = File(cacheDir, "friend-demo-${UUID.randomUUID()}.wav")
        pending = file
        button.text = "Stop"
        status.text = "Preparing speech…"
        val id = UUID.randomUUID().toString()
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onError(utteranceId: String?) {
                if (utteranceId == id) main.post { if (generation == g) stop("Speech synthesis failed") }
            }
            override fun onDone(utteranceId: String?) {
                if (utteranceId != id) return
                main.post {
                    if (generation != g || isDestroyed) { file.delete(); return@post }
                    val result = runCatching {
                        if (file.length() !in 44L..2_000_000L) null else Wav.read(file)
                    }.getOrNull()
                    file.delete()
                    pending = null
                    if (result == null || result.rate !in 8000..48000 ||
                        result.channels != 1 || result.pcm.isEmpty() || result.pcm.size > result.rate * 20) {
                        stop("Unsupported audio"); return@post
                    }
                    startPlayback(result, g)
                }
            }
        })
        val result = engine.synthesizeToFile("Hello! Let's play a game.", Bundle(), file, id)
        if (result != TextToSpeech.SUCCESS) { stop("Speech synthesis failed"); return }
        timeout = Runnable { if (generation == g && track == null) stop("Speech timed out") }
            .also { main.postDelayed(it, 10000) }
    }

    private fun startPlayback(wav: Wav.Data, g: Int) {
        timeout?.let { main.removeCallbacks(it) }; timeout = null
        if (!foreground || !hasWindowFocus() || quiet() || generation != g) {
            stop("Cancelled"); return
        }
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            .setAudioAttributes(attrs)
            .setOnAudioFocusChangeListener({ change ->
                if (change < 0 && generation == g) stop("Audio interrupted")
            }, main).build()
        if (audio.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            stop("Audio busy"); return
        }
        focus = request
        try {
            envelope = SpeechEnvelope.fromPcm(wav.pcm, wav.rate)
            sampleCount = wav.pcm.size
            val t = AudioTrack.Builder().setAudioAttributes(attrs)
                .setAudioFormat(AudioFormat.Builder().setSampleRate(wav.rate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(wav.pcm.size * 2).build()
            track = t
            if (t.write(wav.pcm, 0, wav.pcm.size) != wav.pcm.size) {
                stop("Audio buffer failed"); return
            }
            lastPose = -1
            t.play()
            playbackDeadline = SystemClock.elapsedRealtime() + wav.pcm.size * 1000L / wav.rate + 2500L
            status.text = "Speaking"
            animate(g)
        } catch (_: Exception) { stop("Playback unavailable") }
    }

    private fun animate(g: Int) {
        val t = track ?: return
        if (generation != g || !foreground || !hasWindowFocus() || quiet()) { stop("Cancelled"); return }
        if (SystemClock.elapsedRealtime() > playbackDeadline) { stop("Playback timed out"); return }
        val played = t.playbackHeadPosition.toLong() and 0xffffffffL
        if (played >= sampleCount) { stop("Tap Speak"); return }
        val p = envelope?.at(played, true) ?: MouthPose.CLOSED
        val pose = when {
            p.openness < .08f -> 0
            p.roundness > .55f && p.openness > .38f -> 3
            p.openness > .6f -> 2
            else -> 1
        }
        if (pose != lastPose) { image.setImageBitmap(frames[pose]); lastPose = pose }
        main.postDelayed({ if (generation == g) animate(g) }, 50)
    }

    private fun stop(message: String) {
        generation++
        timeout?.let { main.removeCallbacks(it) }; timeout = null
        tts?.stop()
        pending?.delete(); pending = null
        val t = track; track = null
        runCatching { t?.pause() }; runCatching { t?.flush() }; runCatching { t?.release() }
        focus?.let { audio.abandonAudioFocusRequest(it) }; focus = null
        envelope = null
        if (::image.isInitialized) image.setImageBitmap(frames.firstOrNull())
        if (::button.isInitialized) button.text = "Speak"
        if (::status.isInitialized) status.text = message
    }

    override fun onResume() { super.onResume(); foreground = true }
    override fun onPause() { foreground = false; stop("Paused"); super.onPause() }
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus && (track != null || pending != null)) stop("Cancelled")
    }
    override fun onDestroy() {
        stop("Closed"); tts?.shutdown(); tts = null
        worker.shutdownNow(); main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
