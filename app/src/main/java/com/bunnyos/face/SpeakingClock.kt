package com.bunnyos.face

import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.os.Bundle
import android.os.Process
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * The speaking clock. A tap on the clock announces "When you hear the signal, it will be…" with
 * the next whole five seconds the speech can reach, then a clean beep lands on that second.
 *
 * Audio: the announcement is synthesized to a WAV first, so its exact length is known and it is
 * played at the engine's own sample rate. Voice and beep go out on one deep-buffered stream,
 * the voice first and the beep after it, each with a short fade so no edge clicks. Gain only ever
 * goes down, never up. The last stream played is kept in `cache/speak/played.wav`.
 *
 * Timing: the announced second is mapped once from the wall clock onto [System.nanoTime] (the
 * clock [AudioTimestamp] uses). After the voice, the output's timestamp says which frame will be
 * heard on the second, and the beep is written to start on exactly that frame. Every beep logs
 * target vs presented time under `bunnyOS.speak`.
 *
 * Silent ringer, do not disturb or muted media: nothing is spoken or played; the cue still counts down silently.
 */
object SpeakingClock {
    private const val TAG = "bunnyOS.speak"
    private const val BEEP_HZ = 1_000.0
    private const val BEEP_MS = 280
    private const val BEEP_FADE_MS = 8
    private const val BEEP_LEVEL = 0.5
    private const val VOICE_FADE_MS = 12
    /** The voice is never louder than this share of full scale, and never amplified. */
    private const val VOICE_CEILING = 0.89
    /** Radio-announcer pace: a little slower than the engine default, at its natural pitch. */
    private const val SPEECH_RATE = 0.92f
    private const val SPEECH_PITCH = 1.0f
    /** Rate for the beep-only stream when there is no voice. */
    private const val PLAIN_RATE = 48_000
    /** Headroom between the end of the voice and the earliest allowed signal. */
    private const val MARGIN_MS = 600L
    /** Silent mode has no speech; the shown time is at least this far away. */
    private const val SILENT_LEAD_MS = 2_500L

    enum class Phase { IDLE, COUNTING, SIGNAL }

    @Volatile var phase = Phase.IDLE; private set
    /** True when this countdown is shown instead of spoken. */
    @Volatile var silent = false; private set
    /** The announced time as digits, e.g. "12:25:35". */
    @Volatile var shown = ""; private set
    @Volatile var startNanos = 0L; private set
    @Volatile var targetNanos = 0L; private set

    private var tts: TextToSpeech? = null
    @Volatile private var ttsReady = false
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
        tts = TextToSpeech(appContext) { status ->
            val engine = tts ?: return@TextToSpeech
            if (status != TextToSpeech.SUCCESS) { Log.w(TAG, "tts init failed: $status"); return@TextToSpeech }
            val locale = if (engine.isLanguageAvailable(Locale.UK) >= TextToSpeech.LANG_AVAILABLE) Locale.UK else Locale.getDefault()
            val lang = engine.setLanguage(locale)
            bestVoice(engine, locale)?.let { engine.voice = it }
            engine.setSpeechRate(SPEECH_RATE)
            engine.setPitch(SPEECH_PITCH)
            engine.setOnUtteranceProgressListener(progress)
            ttsReady = lang >= TextToSpeech.LANG_AVAILABLE
            Log.i(TAG, "tts ready=$ttsReady engine=${engine.defaultEngine} locale=$locale voice=${engine.voice?.name} quality=${engine.voice?.quality}")
        }
    }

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
        val quiet = quiet(context)
        val speak = !quiet && ttsReady
        // read the two clocks together so the wall-clock second maps onto the monotonic clock
        val wallNow = System.currentTimeMillis()
        val monoNow = System.nanoTime()
        val target = if (speak) pickTarget(wallNow, null) else TimeWords.signalAt(wallNow, SILENT_LEAD_MS)
        aim(target, wallNow, monoNow)
        silent = !speak
        startNanos = monoNow
        phase = Phase.COUNTING
        val myRun = ++run
        Log.i(TAG, "tap: ${if (speak) "speak" else if (quiet) "silent (quiet mode)" else "show (no tts)"} target=$shown in ${target - wallNow}ms")
        worker = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            try {
                when {
                    speak -> announceAndBeep(context, myRun)
                    quiet -> showOnly(myRun)
                    else -> playStream(PLAIN_RATE, ShortArray(0), myRun)
                }
                if (run == myRun) { phase = Phase.SIGNAL; Thread.sleep(700) }
            } catch (_: InterruptedException) {
            } finally {
                if (run == myRun) phase = Phase.IDLE
            }
        }, "bunnyOS-signal").also { it.start() }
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
        var voice = synthesize(context, text, myRun) ?: run {
            // no voice after all: keep the countdown and the beep
            playStream(PLAIN_RATE, ShortArray(0), myRun); return
        }
        // the voice must finish, with margin, before the second it announces; if the guess was
        // short, move to the next reachable five seconds and say that instead
        val ends = System.nanoTime() + voice.ms * 1_000_000L + MARGIN_MS * 1_000_000L
        if (ends > targetNanos) {
            val wallNow = System.currentTimeMillis(); val monoNow = System.nanoTime()
            aim(pickTarget(wallNow, voice.ms), wallNow, monoNow)
            text = announce(targetWall)
            Log.i(TAG, "re-aimed to $shown")
            voice = synthesize(context, text, myRun) ?: return
        }
        Log.i(TAG, "voice ${voice.ms}ms at ${voice.rate}Hz, peak ${"%.3f".format(voice.peak)} → ${"%.3f".format(voice.peakOut)} of full scale, " +
            "ends ${(targetNanos - System.nanoTime()) / 1_000_000L - voice.ms}ms before the signal; \"$text\"")
        playStream(voice.rate, voice.pcm, myRun)
    }

    private class Spoken(val pcm: ShortArray, val rate: Int, val peak: Double, val peakOut: Double) {
        val ms get() = pcm.size * 1000L / rate
    }

    /** Synthesize [text] to a WAV and load it, faded and limited to the ceiling. Null on failure. */
    private fun synthesize(context: Context, text: String, myRun: Int): Spoken? {
        val engine = tts ?: return null
        val dir = File(context.cacheDir, "speak").apply { mkdirs() }
        val file = File(dir, "voice.wav")
        val id = "signal-$myRun-${System.nanoTime()}"
        val latch = CountDownLatch(1)
        pending[id] = latch
        val began = System.nanoTime()
        engine.synthesizeToFile(text, Bundle(), file, id)
        val ok = latch.await(5, TimeUnit.SECONDS) && failed.remove(id) == null
        pending.remove(id)
        if (!ok || run != myRun) { if (!ok) Log.w(TAG, "synthesis failed"); return null }
        val wav = Wav.read(file) ?: run { Log.w(TAG, "unreadable wav"); return null }
        val synthMs = (System.nanoTime() - began) / 1e6
        synthMsPerChar = synthMsPerChar * 0.5 + synthMs / text.length * 0.5
        voiceMsPerChar = voiceMsPerChar * 0.5 + wav.pcm.size * 1000.0 / wav.rate / text.length * 0.5
        Log.i(TAG, "synthesized in ${"%.0f".format(synthMs)}ms: ${wav.rate}Hz ${wav.channels}ch ${wav.bits}bit")
        val peak = wav.pcm.maxOfOrNull { abs(it.toInt()) }?.div(32768.0) ?: 0.0
        val gain = if (peak > VOICE_CEILING) VOICE_CEILING / peak else 1.0
        val pcm = fade(wav.pcm, wav.rate * VOICE_FADE_MS / 1000, gain)
        return Spoken(pcm, wav.rate, peak, peak * gain)
    }

    /** Short raised-cosine fade in and out, with an optional gain at or below 1. */
    private fun fade(src: ShortArray, n: Int, gain: Double): ShortArray {
        val g = gain.coerceAtMost(1.0)
        return ShortArray(src.size) { i ->
            val edge = minOf(i, src.size - 1 - i)
            val env = if (edge < n) 0.5 - 0.5 * cos(PI * edge / n) else 1.0
            (src[i] * env * g).toInt().toShort()
        }
    }

    /** A clean beep at [rate] with soft edges. */
    private fun beep(rate: Int): ShortArray {
        val n = rate * BEEP_MS / 1000
        val tone = ShortArray(n) { i -> (sin(2.0 * PI * BEEP_HZ * i / rate) * BEEP_LEVEL * 32767).toInt().toShort() }
        return fade(tone, rate * BEEP_FADE_MS / 1000, 1.0)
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
        // a beep with no voice waits for the second instead of streaming silence the whole time
        if (voice.isEmpty() && waitUntil(targetNanos - 600_000_000L, myRun) == null) return
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(bytes)
            .build()
        val played = Played(rate)
        var finished = false
        try {
            var written = 0L
            var i = 0
            // prime the buffer before starting, so the stream never begins empty
            val prime = minOf(voice.size, bytes / 2)
            if (prime > 0) { written += track.write(voice, 0, prime); played.add(voice, 0, prime); i = prime }
            track.play()
            while (i < voice.size) {
                if (run != myRun) return
                val n = minOf(chunk, voice.size - i)
                written += track.write(voice, i, n); played.add(voice, i, n); i += n
            }
            val silence = ShortArray(chunk)
            val ts = AudioTimestamp()
            var targetFrame = -1L
            while (targetFrame < 0) {
                if (run != myRun) return
                written += track.write(silence, 0, chunk); played.add(silence, 0, chunk)
                if (track.getTimestamp(ts) && ts.framePosition > 0) {
                    targetFrame = ts.framePosition + (targetNanos - ts.nanoTime) * rate / 1_000_000_000L
                }
            }
            if (targetFrame < written) {
                Log.w(TAG, "signal late by ${(written - targetFrame) * 1000 / rate}ms")
                targetFrame = written
            }
            while (written < targetFrame) {
                if (run != myRun) return
                val n = minOf(chunk.toLong(), targetFrame - written).toInt()
                written += track.write(silence, 0, n); played.add(silence, 0, n)
            }
            val b = beep(rate)
            track.write(b, 0, b.size); played.add(b, 0, b.size)
            val tail = ShortArray(rate / 5)
            track.write(tail, 0, tail.size); played.add(tail, 0, tail.size)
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

    private fun showOnly(myRun: Int) {
        waitUntil(targetNanos, myRun) ?: return
        Log.i(TAG, "signal shown target=$shown late=${"%.1f".format((System.nanoTime() - targetNanos) / 1e6)}ms (no sound)")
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

    /** Sleep to just before [at], then spin the last few milliseconds. Null if cancelled. */
    private fun waitUntil(at: Long, myRun: Int): Unit? {
        while (true) {
            if (run != myRun || Thread.interrupted()) return null
            val left = at - System.nanoTime()
            if (left <= 0) return Unit
            if (left > 4_000_000L) Thread.sleep(minOf(50L, (left - 3_000_000L) / 1_000_000L)) else Thread.yield()
        }
    }

    private fun announce(targetWallMs: Long): String {
        val t = local(targetWallMs)
        return TimeWords.announcement(t.first, t.second, t.third)
    }

    private fun local(wallMs: Long): Triple<Int, Int, Int> {
        val z = Instant.ofEpochMilli(wallMs).atZone(ZoneId.systemDefault())
        return Triple(z.hour, z.minute, z.second)
    }

    /** Silent ringer, do not disturb, or media muted: no sound. */
    private fun quiet(context: Context): Boolean {
        val audio = context.getSystemService(AudioManager::class.java)
        val nm = context.getSystemService(NotificationManager::class.java)
        val dnd = nm.currentInterruptionFilter.let { it != NotificationManager.INTERRUPTION_FILTER_ALL && it != NotificationManager.INTERRUPTION_FILTER_UNKNOWN }
        val ringer = audio.ringerMode != AudioManager.RINGER_MODE_NORMAL
        val muted = audio.getStreamVolume(AudioManager.STREAM_MUSIC) == 0
        if (dnd || ringer || muted) Log.i(TAG, "quiet: dnd=$dnd ringer=${audio.ringerMode} mediaMuted=$muted")
        return dnd || ringer || muted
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
