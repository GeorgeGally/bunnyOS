package com.bunnyos.face

import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.bunnyos.sound.Loudness
import com.bunnyos.volume.Volume
import com.bunnyos.friends.FriendStore
import com.bunnyos.voice.SpeakClient
import com.bunnyos.voice.VoiceSettings
import com.bunnyos.voice.VoiceWorld
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * The speaking clock. A tap on the clock announces "When you hear the signal, it will be…" with
 * the next whole five seconds the speech can reach, then a clean beep lands on that second.
 *
 * Audio: the announcement is synthesized to a WAV first, so its exact length is known and it is
 * played at the engine's own sample rate. Voice and beep go out on one deep-buffered stream,
 * the voice first and the beep after it, each with a short fade so no edge clicks. It plays the
 * way the Friend's voice does: assistant usage, ducking other sound, her loudness and volume step.
 * The last stream played is kept in `cache/speak/played.wav`.
 *
 * Timing: the announced second is mapped once from the wall clock onto [System.nanoTime] (the
 * clock [AudioTimestamp] uses). After the voice, the output's timestamp says which frame will be
 * heard on the second, and the beep is written to start on exactly that frame. Every beep logs
 * target vs presented time under `bunnyOS.speak`.
 *
 * Do Not Disturb and a silent ringer do not stop it: a tap is a request. The voice is the watch's own
 * English one, whichever English is installed; with none, it is the Friend's cloud voice. When the
 * time cannot be said, [failures] goes up and the clock page says so.
 */
object SpeakingClock {
    private const val TAG = "bunnyOS.speak"
    private const val BEEP_HZ = 1_000.0
    private const val BEEP_MS = 280
    private const val BEEP_FADE_MS = 8
    private const val BEEP_LEVEL = 0.5
    private const val VOICE_FADE_MS = 12
    /** Radio-announcer pace: a little slower than the engine default, at its natural pitch. */
    private const val SPEECH_RATE = 0.92f
    private const val SPEECH_PITCH = 1.0f
    /** Headroom between the end of the voice and the earliest allowed signal. */
    private const val MARGIN_MS = 600L
    /** How long a tap waits for a speech engine that is still starting: a watch's can be slow after a restart. */
    private const val ENGINE_WAIT_MS = 6_000L
    private const val SYNTH_WAIT_MS = 5_000L
    /** An output that takes no audio for this long is stuck. */
    private const val STALL_MS = 3_000L

    enum class Phase { IDLE, COUNTING, SIGNAL }

    @Volatile var phase = Phase.IDLE; private set
    /** Goes up each time a tap could not be answered aloud. */
    var failures by mutableIntStateOf(0); private set
    /** When the last of those [failures] was, on [SystemClock.elapsedRealtime]. */
    @Volatile var failedAt = 0L; private set
    /** The announced time as digits, e.g. "12:25:35". */
    @Volatile var shown = ""; private set
    @Volatile var startNanos = 0L; private set
    @Volatile var targetNanos = 0L; private set

    private val main = Handler(Looper.getMainLooper())
    private val attrs by lazy {
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
    }

    @Volatile private var tts: TextToSpeech? = null
    @Volatile private var ttsReady = false
    /** The engine started, or could not, and has no English voice to give: the cloud voice speaks instead. */
    @Volatile private var noVoice = false
    private var appContext: Context? = null
    @Volatile private var run = 0
    private var worker: Thread? = null

    // learned from real announcements: synthesis time and spoken length per character
    @Volatile private var synthMsPerChar = 12.0
    @Volatile private var voiceMsPerChar = 70.0
    private val pending = ConcurrentHashMap<String, CountDownLatch>()
    private val failed = ConcurrentHashMap<String, Boolean>()

    /** Start the speech engine early so the first tap does not wait for it. */
    fun warm(context: Context) {
        if (tts != null) return
        appContext = context.applicationContext
        noVoice = false
        tts = TextToSpeech(appContext) { status ->
            val engine = tts ?: return@TextToSpeech
            if (status != TextToSpeech.SUCCESS) { Log.w(TAG, "tts init failed: $status"); closeEngine(); noVoice = true; return@TextToSpeech }
            // British first, then the watch's own, then any English that is installed: a watch set to one
            // English often has only another one's voice downloaded
            val locale = englishes().firstOrNull { runCatching { engine.isLanguageAvailable(it) }.getOrDefault(-2) >= TextToSpeech.LANG_AVAILABLE }
            val lang = locale?.let { engine.setLanguage(it) } ?: TextToSpeech.LANG_NOT_SUPPORTED
            if (locale != null) bestVoice(engine, locale)?.let { engine.voice = it }
            engine.setSpeechRate(SPEECH_RATE)
            engine.setPitch(SPEECH_PITCH)
            engine.setOnUtteranceProgressListener(progress)
            ttsReady = lang >= TextToSpeech.LANG_AVAILABLE
            noVoice = !ttsReady
            Log.i(TAG, "tts ready=$ttsReady engine=${engine.defaultEngine} locale=$locale voice=${engine.voice?.name} quality=${engine.voice?.quality}")
        }
    }

    /** Let go of the engine, so the next [warm] starts a new one. */
    private fun closeEngine() {
        ttsReady = false
        tts?.let { runCatching { it.shutdown() } }
        tts = null
    }

    private fun englishes() = listOf(Locale.UK, Locale.getDefault(), Locale.US, Locale("en", "AU"), Locale.ENGLISH)
        .filter { it.language == "en" || it == Locale.getDefault() }.distinct()

    /** The highest-quality installed voice for [locale] that works offline. */
    private fun bestVoice(engine: TextToSpeech, locale: Locale): Voice? {
        val offline = engine.voices.orEmpty().filter {
            it.locale.language == locale.language && it.locale.country == locale.country &&
                !it.isNetworkConnectionRequired &&
                TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features
        }
        offline.forEach { Log.i(TAG, "voice ${it.name} quality=${it.quality} latency=${it.latency}") }
        return offline.maxByOrNull { it.quality }
    }

    /** A tap on the clock: start the countdown, or cancel the one that is running. */
    fun toggle(context: Context) {
        warm(context)
        if (phase != Phase.IDLE) { cancel("tap"); return }
        start(context)
    }

    /** Stop everything: speech, the pending beep and the cue. */
    fun cancel(why: String) {
        if (phase == Phase.IDLE) return
        run++
        worker?.interrupt()
        worker = null
        phase = Phase.IDLE
        Log.i(TAG, "cancelled ($why)")
    }

    private fun start(context: Context) {
        // as when the Friend speaks: a tap asks for sound, so the media volume comes up to the chosen step
        Volume.raiseForVoice()
        val audio = context.getSystemService(AudioManager::class.java)
        val filter = context.getSystemService(NotificationManager::class.java).currentInterruptionFilter
        // read after raising: a stream that stayed muted counts as silent
        val volume = if (audio.isStreamMute(AudioManager.STREAM_MUSIC)) 0 else audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        if (!canBeHeard(filter, volume)) return fail("no sound allowed: filter=$filter volume=$volume muted=${audio.isStreamMute(AudioManager.STREAM_MUSIC)}")
        val focus = takeFocus(audio) ?: return fail("audio focus refused")
        // read the two clocks together so the wall-clock second maps onto the monotonic clock
        val wallNow = System.currentTimeMillis()
        val monoNow = System.nanoTime()
        val target = pickTarget(wallNow, null)
        aim(target, wallNow, monoNow)
        startNanos = monoNow
        phase = Phase.COUNTING
        val myRun = ++run
        Log.i(TAG, "tap: speak target=$shown in ${target - wallNow}ms ready=$ttsReady filter=$filter volume=$volume")
        worker = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            try {
                announceAndBeep(context, myRun)
                if (run == myRun) { phase = Phase.SIGNAL; Thread.sleep(700) }
            } catch (_: InterruptedException) {
            } catch (e: Exception) {
                if (run == myRun) fail(e.message ?: e.javaClass.simpleName)
            } finally {
                audio.abandonAudioFocusRequest(focus)
                if (run == myRun) phase = Phase.IDLE
            }
        }, "bunnyOS-signal").also { it.start() }
    }

    /** The time could not be said: the page tells so instead of leaving a dot that ends in nothing. */
    private fun fail(why: String) {
        Log.w(TAG, "cannot speak: $why")
        phase = Phase.IDLE
        failedAt = SystemClock.elapsedRealtime()
        main.post { failures++ }
    }

    /**
     * Whether a tap can be answered aloud. Do Not Disturb and a silent ringer hold back interruptions, not
     * something the wearer just asked for; only total silence, or media that stays muted, stops the voice.
     */
    internal fun canBeHeard(interruptionFilter: Int, mediaVolume: Int) =
        interruptionFilter != NotificationManager.INTERRUPTION_FILTER_NONE && mediaVolume > 0

    private fun takeFocus(audio: AudioManager): AudioFocusRequest? {
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attrs)
            .setOnAudioFocusChangeListener({ change ->
                if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) cancel("lost audio focus")
            }, main)
            .build()
        return request.takeIf { audio.requestAudioFocus(it) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED }
    }

    /** The first whole five seconds the announcement can reach, from a measured or learned length. */
    private fun pickTarget(wallNow: Long, voiceMs: Long?): Long {
        var target = TimeWords.signalAt(wallNow, estimateMs(80, voiceMs))
        repeat(2) { target = TimeWords.signalAt(wallNow, estimateMs(announce(target).length, voiceMs)) }
        return target
    }

    private fun estimateMs(chars: Int, voiceMs: Long?) =
        (voiceMs ?: (chars * (synthMsPerChar + voiceMsPerChar)).toLong()) + MARGIN_MS

    private fun aim(target: Long, wallNow: Long, monoNow: Long) {
        val t = local(target)
        shown = TimeWords.digits(t.first, t.second, t.third)
        targetWall = target
        targetNanos = monoNow + (target - wallNow) * 1_000_000L
    }
    @Volatile private var targetWall = 0L

    private fun announceAndBeep(context: Context, myRun: Int) {
        var text = announce(targetWall)
        var voice = synthesize(context, text, myRun)
        // the voice must finish, with margin, before the second it announces; if the guess was
        // short, move to the next reachable five seconds and say that instead
        val ends = System.nanoTime() + voice.ms * 1_000_000L + MARGIN_MS * 1_000_000L
        if (ends > targetNanos) {
            val wallNow = System.currentTimeMillis(); val monoNow = System.nanoTime()
            aim(pickTarget(wallNow, voice.ms), wallNow, monoNow)
            text = announce(targetWall)
            Log.i(TAG, "re-aimed to $shown")
            voice = synthesize(context, text, myRun)
        }
        Log.i(TAG, "voice ${voice.ms}ms at ${voice.rate}Hz, ${Loudness.measure(voice.pcm, voice.rate)}, " +
            "ends ${(targetNanos - System.nanoTime()) / 1_000_000L - voice.ms}ms before the signal; \"$text\"")
        playStream(voice.rate, voice.pcm, myRun)
    }

    private class Spoken(val pcm: ShortArray, val rate: Int) {
        val ms get() = pcm.size * 1000L / rate
    }

    /** Wait for the engine, which may still be starting, or start it again when it is gone. */
    private fun readyEngine(context: Context): TextToSpeech {
        val give = System.nanoTime() + ENGINE_WAIT_MS * 1_000_000L
        while (!ttsReady) {
            if (noVoice) throw NoVoice("no English voice in the speech engine")
            if (tts == null) main.post { warm(context) }
            if (System.nanoTime() > give) throw NoVoice("speech engine not ready")
            Thread.sleep(20)
        }
        return tts ?: throw NoVoice("speech engine gone")
    }

    private class NoVoice(why: String) : IOException(why)

    /** The watch's own voice, or the Friend's cloud voice when the watch has none it can use. */
    private fun synthesize(context: Context, text: String, myRun: Int): Spoken = try {
        offline(context, text, myRun)
    } catch (e: NoVoice) {
        Log.w(TAG, "${e.message}: trying the cloud voice")
        cloud(context, text, myRun) ?: throw e
    }

    /** The Friend's cloud voice saying [text], or null when it is off, not paired or unreachable. */
    private fun cloud(context: Context, text: String, myRun: Int): Spoken? {
        val app = context.applicationContext
        if (!VoiceSettings.enabled(app)) return null
        val token = VoiceSettings.gatewayToken(app) ?: return null
        val slug = VoiceWorld.slug(FriendStore.get(app).look.animal.name)
        var rate = SpeakClient.DEFAULT_RATE
        val bytes = java.io.ByteArrayOutputStream()
        val began = System.nanoTime()
        val ok = runCatching {
            SpeakClient(VoiceSettings.gatewayUrl(app), token).stream(text, slug, { run != myRun }, { rate = it }, { bytes.write(it) })
        }.onFailure { Log.w(TAG, "cloud voice failed: ${it.message}") }.isSuccess
        if (run != myRun) throw InterruptedException()
        val b = bytes.toByteArray()
        if (!ok || b.size < 2) return null
        val raw = ShortArray(b.size / 2) { i -> ((b[i * 2].toInt() and 0xFF) or (b[i * 2 + 1].toInt() shl 8)).toShort() }
        Log.i(TAG, "cloud voice in ${(System.nanoTime() - began) / 1_000_000}ms: ${rate}Hz")
        return Spoken(fade(Loudness.normalise(raw, rate), rate * VOICE_FADE_MS / 1000), rate)
    }

    /** Synthesize [text] to a WAV and load it, at the Friend's loudness and faded. Throws [NoVoice] when there is no voice. */
    private fun offline(context: Context, text: String, myRun: Int): Spoken {
        val file = File(File(context.cacheDir, "speak").apply { mkdirs() }, "voice.wav")
        val id = "signal-$myRun-${System.nanoTime()}"
        val latch = CountDownLatch(1)
        pending[id] = latch
        var began = System.nanoTime()
        try {
            if (readyEngine(context).synthesizeToFile(text, Bundle(), file, id) != TextToSpeech.SUCCESS) {
                // the engine's process went away: start it again, once
                Log.w(TAG, "speech engine lost, restarting")
                ttsReady = false
                main.post { closeEngine(); warm(context) }
                val engine = readyEngine(context)
                began = System.nanoTime()
                if (engine.synthesizeToFile(text, Bundle(), file, id) != TextToSpeech.SUCCESS) throw NoVoice("speech engine refused")
            }
            if (!latch.await(SYNTH_WAIT_MS, TimeUnit.MILLISECONDS)) throw NoVoice("synthesis timed out")
            if (failed.remove(id) != null) throw NoVoice("synthesis failed")
        } finally {
            pending.remove(id)
        }
        if (run != myRun) throw InterruptedException()
        val wav = Wav.read(file)?.takeIf { it.pcm.isNotEmpty() } ?: throw IOException("unreadable wav")
        val synthMs = (System.nanoTime() - began) / 1e6
        synthMsPerChar = synthMsPerChar * 0.5 + synthMs / text.length * 0.5
        voiceMsPerChar = voiceMsPerChar * 0.5 + wav.pcm.size * 1000.0 / wav.rate / text.length * 0.5
        Log.i(TAG, "synthesized in ${"%.0f".format(synthMs)}ms: ${wav.rate}Hz ${wav.channels}ch ${wav.bits}bit")
        val pcm = fade(Loudness.normalise(wav.pcm, wav.rate), wav.rate * VOICE_FADE_MS / 1000)
        return Spoken(pcm, wav.rate)
    }

    /** Short raised-cosine fade in and out. */
    private fun fade(src: ShortArray, n: Int) = ShortArray(src.size) { i ->
        val edge = minOf(i, src.size - 1 - i)
        val env = if (edge < n) 0.5 - 0.5 * cos(PI * edge / n) else 1.0
        (src[i] * env).toInt().toShort()
    }

    /** A clean beep at [rate] with soft edges. */
    private fun beep(rate: Int): ShortArray {
        val n = rate * BEEP_MS / 1000
        val tone = ShortArray(n) { i -> (sin(2.0 * PI * BEEP_HZ * i / rate) * BEEP_LEVEL * 32767).toInt().toShort() }
        return fade(tone, rate * BEEP_FADE_MS / 1000)
    }

    /**
     * Play [voice] then the beep on one stream at [rate]. After the voice, silence runs until the
     * output reports its position; the beep is then written to begin on the frame heard on the
     * second, and its presented time is read back from a later timestamp.
     */
    private fun playStream(rate: Int, voice: ShortArray, myRun: Int) {
        val chunk = rate / 100 // 10 ms
        val bytes = maxOf(
            AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT) * 4,
            rate / 2 * 2, // half a second
        )
        val track = AudioTrack.Builder()
            .setAudioAttributes(attrs)
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(bytes)
            .build()
        val played = Played(rate)
        var finished = false
        try {
            var written = 0L
            // fill the buffer before starting, so the stream never begins empty
            var i = maxOf(0, track.write(voice, 0, voice.size, AudioTrack.WRITE_NON_BLOCKING))
            written += i; played.add(voice, 0, i)
            track.play()
            while (i < voice.size) {
                val n = minOf(chunk, voice.size - i)
                put(track, voice, i, n, myRun)
                written += n; played.add(voice, i, n); i += n
            }
            val silence = ShortArray(chunk)
            val ts = AudioTimestamp()
            var targetFrame = -1L
            val give = System.nanoTime() + STALL_MS * 1_000_000L
            while (targetFrame < 0) {
                if (System.nanoTime() > give) throw IOException("audio output never started")
                put(track, silence, 0, chunk, myRun)
                written += chunk; played.add(silence, 0, chunk)
                if (track.getTimestamp(ts) && ts.framePosition > 0) {
                    targetFrame = ts.framePosition + (targetNanos - ts.nanoTime) * rate / 1_000_000_000L
                }
            }
            if (targetFrame < written) {
                Log.w(TAG, "signal late by ${(written - targetFrame) * 1000 / rate}ms")
                targetFrame = written
            }
            while (written < targetFrame) {
                val n = minOf(chunk.toLong(), targetFrame - written).toInt()
                put(track, silence, 0, n, myRun)
                written += n; played.add(silence, 0, n)
            }
            val b = beep(rate)
            put(track, b, 0, b.size, myRun); played.add(b, 0, b.size)
            val tail = ShortArray(rate / 5)
            put(track, tail, 0, tail.size, myRun); played.add(tail, 0, tail.size)
            written += b.size + tail.size
            val presented = presentedNanos(track, targetFrame, rate)
            val drift = if (presented != null) "%.2f".format((presented - targetNanos) / 1e6) else "?"
            Log.i(TAG, "beep target=$shown targetNanos=$targetNanos beepFrame=$targetFrame rate=$rate presented=${presented ?: "?"} drift=${drift}ms")
            // let the beep and its tail play out rather than cutting them off
            track.stop()
            val end = AudioTimestamp()
            val left = if (track.getTimestamp(end)) (written - end.framePosition) * 1000L / rate else 500L
            Thread.sleep(left.coerceIn(0L, 1_000L) + 30L)
            finished = true
            appContext?.let { played.save(File(File(it.cacheDir, "speak").apply { mkdirs() }, "played.wav")) }
        } finally {
            // a cancelled announcement stops at once; a finished one has already played out
            if (!finished) {
                // the mixer ramps volume changes, so dropping to zero first avoids a click
                runCatching { track.setVolume(0f) }
                Thread.interrupted()
                runCatching { Thread.sleep(25) }
                runCatching { track.pause(); track.flush() }
            }
            runCatching { track.stop() }
            track.release()
        }
    }

    /** Write all [n] samples as room appears. Throws when cancelled, or when the output is dead or stuck. */
    private fun put(track: AudioTrack, src: ShortArray, off: Int, n: Int, myRun: Int) {
        var done = 0
        var movedAt = System.nanoTime()
        while (done < n) {
            if (run != myRun) throw InterruptedException()
            val w = track.write(src, off + done, n - done, AudioTrack.WRITE_NON_BLOCKING)
            if (w < 0) throw IOException("audio output failed: $w")
            if (w > 0) { done += w; movedAt = System.nanoTime(); continue }
            if (System.nanoTime() - movedAt > STALL_MS * 1_000_000L) throw IOException("audio output stuck")
            Thread.sleep(5)
        }
    }

    /** What the stream played, kept so the waveform can be checked. */
    private class Played(val rate: Int) {
        private var buf = ShortArray(rate * 12)
        private var n = 0
        fun add(src: ShortArray, off: Int, len: Int) {
            if (n + len > buf.size) buf = buf.copyOf(maxOf(buf.size * 2, n + len))
            System.arraycopy(src, off, buf, n, len); n += len
        }
        fun save(f: File) = Wav.write(f, buf.copyOf(n), rate)
    }

    /** When [frame] reached the output, on the [System.nanoTime] clock, from a timestamp taken after it. */
    private fun presentedNanos(t: AudioTrack, frame: Long, rate: Int): Long? {
        val ts = AudioTimestamp()
        val give = System.nanoTime() + 1_500_000_000L
        while (System.nanoTime() < give) {
            if (t.getTimestamp(ts) && ts.framePosition >= frame) {
                return ts.nanoTime + (frame - ts.framePosition) * 1_000_000_000L / rate
            }
            Thread.sleep(5)
        }
        return null
    }

    private fun announce(targetWallMs: Long): String {
        val t = local(targetWallMs)
        return TimeWords.announcement(t.first, t.second, t.third)
    }

    private fun local(wallMs: Long): Triple<Int, Int, Int> {
        val z = Instant.ofEpochMilli(wallMs).atZone(ZoneId.systemDefault())
        return Triple(z.hour, z.minute, z.second)
    }

    /**
     * Debug: synthesize the sample announcement at a given rate and pitch to
     * `cache/speak/probe-<rate>-<pitch>.wav`, for checking the engine's raw output, or with
     * [direct] let the engine play it, as the first version did.
     */
    fun probe(context: Context, rate: Float, pitch: Float, direct: Boolean = false) {
        warm(context)
        Thread {
            repeat(50) { if (!ttsReady) Thread.sleep(100) }
            val engine = tts ?: return@Thread
            val file = File(File(context.cacheDir, "speak").apply { mkdirs() }, "probe-$rate-$pitch.wav")
            val id = "probe-${System.nanoTime()}"
            val latch = CountDownLatch(1)
            pending[id] = latch
            engine.setSpeechRate(rate); engine.setPitch(pitch)
            // direct: the old path, where the engine plays the announcement itself
            if (direct) engine.speak(TimeWords.announcement(12, 25, 35), TextToSpeech.QUEUE_FLUSH, null, id)
            else engine.synthesizeToFile(TimeWords.announcement(12, 25, 35), Bundle(), file, id)
            latch.await(10, TimeUnit.SECONDS)
            engine.setSpeechRate(SPEECH_RATE); engine.setPitch(SPEECH_PITCH)
            Log.i(TAG, "probe wrote ${file.name} ${file.length()} bytes")
        }.start()
    }

    private val progress = object : UtteranceProgressListener() {
        override fun onStart(id: String) {}
        override fun onDone(id: String) { pending[id]?.countDown() }
        @Deprecated("Deprecated in Java")
        override fun onError(id: String) { failed[id] = true; pending[id]?.countDown() }
        override fun onError(id: String, errorCode: Int) { failed[id] = true; pending[id]?.countDown() }
    }
}

/** Minimal 16-bit PCM WAV reading and writing; multichannel input is folded to its first channel. */
internal object Wav {
    class Data(val pcm: ShortArray, val rate: Int, val channels: Int, val bits: Int)

    fun read(f: File): Data? {
        val b = runCatching { f.readBytes() }.getOrNull() ?: return null
        if (b.size < 12 || String(b, 0, 4) != "RIFF" || String(b, 8, 4) != "WAVE") return null
        fun u16(o: Int) = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)
        fun u32(o: Int) = u16(o) or (u16(o + 2) shl 16)
        var o = 12
        var rate = 0; var ch = 1; var bits = 16
        while (o + 8 <= b.size) {
            val id = String(b, o, 4); val len = u32(o + 4)
            val body = o + 8
            when (id) {
                "fmt " -> { ch = u16(body + 2); rate = u32(body + 4); bits = u16(body + 14) }
                "data" -> {
                    if (bits != 16 || rate == 0) return null
                    val end = if (len <= 0 || body + len > b.size) b.size else body + len
                    val frames = (end - body) / (2 * ch)
                    val pcm = ShortArray(frames) { i -> u16(body + i * 2 * ch).toShort() }
                    return Data(pcm, rate, ch, bits)
                }
            }
            o = body + len + (len and 1)
        }
        return null
    }

    fun write(f: File, pcm: ShortArray, rate: Int) {
        val data = pcm.size * 2
        val out = java.nio.ByteBuffer.allocate(44 + data).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        out.put("RIFF".toByteArray()).putInt(36 + data).put("WAVE".toByteArray())
        out.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
        out.put("data".toByteArray()).putInt(data)
        pcm.forEach { out.putShort(it) }
        f.writeBytes(out.array())
    }
}
