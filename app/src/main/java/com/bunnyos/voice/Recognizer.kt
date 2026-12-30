package com.bunnyos.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/** What the microphone is doing during a phrase: open at last, hearing a voice, or the voice has paused. */
internal enum class Ear { OPEN, VOICE, PAUSE }

/** Turns speech into text on the watch. One [start] listens to one phrase. */
internal interface Recognizer {
    /** Partials are best guesses so far; exactly one of [onFinal] or [onError] ends the phrase. */
    fun start(onPartial: (String) -> Unit, onFinal: (String) -> Unit, onError: (String) -> Unit)

    /** Stop listening and deliver what was heard, or cancel quietly when nothing was. Safe to repeat. */
    fun stop()

    /** Drop the phrase without a result and free the microphone at once. */
    fun cancel() = stop()

    /** Get ready to listen so the next [start] begins at once. May do nothing. */
    fun warm() {}

    /** Let go of anything [warm] prepared. */
    fun cool() {}

    /** [listener] hears of each [Ear] change of the phrase going on. May never be called. */
    fun onEar(listener: (Ear) -> Unit) {}

    /** Hears silence for the next [ms] of the phrase going on, so the Friend's own voice is never taken for the child's. False when it cannot. */
    fun hush(ms: Long): Boolean = false
}

/**
 * How one phrase is asked for. Always in [LANGUAGE], never the watch's own: a watch set to British English has only
 * the American words on board, and left to itself the speech service refuses every phrase.
 */
internal data class Ask(val offline: Boolean = true) {
    fun extras(): Map<String, Any> = mapOf(
        RecognizerIntent.EXTRA_LANGUAGE_MODEL to RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
        RecognizerIntent.EXTRA_LANGUAGE to LANGUAGE,
        RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE to LANGUAGE,
        RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE to true,
        RecognizerIntent.EXTRA_PREFER_OFFLINE to offline,
        RecognizerIntent.EXTRA_PARTIAL_RESULTS to true,
    )

    /** What to try after [error]: once more without insisting on the watch's own words when those are missing, otherwise nothing. */
    fun after(error: Int): Ask? = if (offline && languageMissing(error)) Ask(offline = false) else null

    companion object {
        const val LANGUAGE = "en-US"

        fun languageMissing(error: Int) =
            error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED || error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE
    }
}

/** The recogniser's error number as the word [VoiceSession] decides by. */
internal fun describe(code: Int) = when {
    code == SpeechRecognizer.ERROR_NO_MATCH || code == SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> VoiceSession.NOTHING_HEARD
    code == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "no microphone permission"
    code == SpeechRecognizer.ERROR_AUDIO -> "microphone unavailable"
    Ask.languageMissing(code) -> VoiceSession.LANGUAGE_MISSING
    else -> "recognizer error $code"
}

/**
 * Android's [SpeechRecognizer], asked to stay on the device. Main thread only, as the platform
 * requires. A new recognizer is made for every phrase and destroyed at its end, so a failed
 * session can never leave the microphone held.
 */
internal class AndroidRecognizer(private val context: Context) : Recognizer {
    private var engine: SpeechRecognizer? = null
    private var done = true
    /** The child has let go: what was said is gone, so asking again would listen to nothing. */
    private var stopped = false
    private var spare: SpeechRecognizer? = null
    private var startedAt = 0L
    /** The loudest moment of this phrase, logged at its end: tells a silent microphone from words not understood. */
    private var peakDb = -99f
    private var ear: (Ear) -> Unit = {}
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    /** The microphone bunnyOS opened itself for this phrase, or null when the speech service opens its own. */
    private var mic: HeldMic? = null
    /** False once the speech service has refused sound handed to it: from then on it listens for itself. */
    private var handsOk = true
    /** The service has made something of this phrase: a refusal now is not about the handed sound. */
    private var understood = false
    private val stopLate = Runnable { if (!done) try { engine?.stopListening() } catch (e: RuntimeException) { } }

    override fun onEar(listener: (Ear) -> Unit) { ear = listener }

    override fun warm() {
        if (spare != null || engine != null) return
        if (!SpeechRecognizer.isRecognitionAvailable(context)) return
        spare = try { SpeechRecognizer.createSpeechRecognizer(context).also(::connect) } catch (e: RuntimeException) { null }
    }

    /** Making a recogniser does not reach the speech service; asking what it supports does, so the connection is up before the press. */
    private fun connect(made: SpeechRecognizer) {
        if (android.os.Build.VERSION.SDK_INT < 33) return
        made.checkRecognitionSupport(request(Ask()), context.mainExecutor, object : android.speech.RecognitionSupportCallback {
            override fun onSupportResult(support: android.speech.RecognitionSupport) {}
            override fun onError(error: Int) {}
        })
    }

    private fun request(ask: Ask) = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
        .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        .apply { for ((key, value) in ask.extras()) if (value is Boolean) putExtra(key, value) else putExtra(key, value.toString()) }

    override fun cool() {
        val old = spare ?: return
        spare = null
        try { old.destroy() } catch (e: RuntimeException) { }
    }

    override fun start(onPartial: (String) -> Unit, onFinal: (String) -> Unit, onError: (String) -> Unit) {
        stopped = false
        open(Ask(), onPartial, onFinal, onError)
    }

    private fun open(ask: Ask, onPartial: (String) -> Unit, onFinal: (String) -> Unit, onError: (String) -> Unit) {
        release()
        if (!SpeechRecognizer.isRecognitionAvailable(context)) { onError("unavailable"); return }
        // a recogniser made ahead of the hold starts at once; otherwise make one now
        val ready = spare
        spare = null
        val made = ready ?: try { SpeechRecognizer.createSpeechRecognizer(context) } catch (e: RuntimeException) { null }
        startedAt = android.os.SystemClock.uptimeMillis()
        peakDb = -99f
        val request = request(ask)
        if (made == null) { onError("unavailable"); return }
        understood = false
        // the watch's own microphone from this moment on, handed over, so nothing said while the service wakes is lost
        val held = if (handsOk && android.os.Build.VERSION.SDK_INT >= 33) HeldMic.open(context,
            onOpen = { main.post { if (!done) ear(Ear.OPEN) } },
            onLevel = { level -> main.post { if (!done) VoiceWorld.micLevel = level } }) else null
        mic = held
        if (held != null && android.os.Build.VERSION.SDK_INT >= 33) request
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, held.source)
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, android.media.AudioFormat.ENCODING_PCM_16BIT)
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, HeldMic.RATE)
        android.util.Log.d("VoiceSession", "recogniser start warm=${ready != null} held=${held != null} language=${request.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE)} " +
            "offline=${request.getBooleanExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)}")
        engine = made
        done = false
        made.setRecognitionListener(object : RecognitionListener {
            override fun onPartialResults(partialResults: Bundle?) {
                if (done) return
                understood = true
                best(partialResults)?.let(onPartial)
            }

            override fun onResults(results: Bundle?) {
                if (done) return
                done = true
                val text = best(results)
                ended("words=${!text.isNullOrBlank()}")
                release()
                if (text.isNullOrBlank()) onError(VoiceSession.NOTHING_HEARD) else onFinal(text)
            }

            override fun onError(error: Int) {
                if (done) return
                done = true
                ended("error=$error")
                // the service would not take the sound handed to it: it listens for itself from now on
                if (mic != null && !understood && error != SpeechRecognizer.ERROR_NO_MATCH && error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT &&
                    error != SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                    handsOk = false
                    android.util.Log.w("VoiceSession", "recogniser refused the held microphone error=$error")
                    if (!stopped) { open(ask, onPartial, onFinal, onError); return }
                }
                val again = if (stopped) null else ask.after(error)
                if (again != null) { open(again, onPartial, onFinal, onError); return }
                release()
                onError(describe(error))
            }

            override fun onReadyForSpeech(params: Bundle?) {
                android.util.Log.d("VoiceSession", "timing recogniser_ready_ms=${android.os.SystemClock.uptimeMillis() - startedAt}")
                if (!done) ear(Ear.OPEN)
            }
            override fun onBeginningOfSpeech() { if (!done) { understood = true; ear(Ear.VOICE) } }
            override fun onRmsChanged(rmsdB: Float) {
                if (done) return
                peakDb = maxOf(peakDb, rmsdB)
                if (mic == null) VoiceWorld.micLevel = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
            }
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { if (!done) ear(Ear.PAUSE) }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        try { made.startListening(request) } catch (e: RuntimeException) { done = true; release(); onError("unavailable") }
    }

    override fun hush(ms: Long): Boolean = mic?.hush(ms) != null

    override fun stop() {
        stopped = true
        val live = engine ?: return
        val held = mic
        if (held != null) {
            // the end of the handed sound ends the phrase once the service has heard all of it; asking now would cut that short
            held.finish()
            main.removeCallbacks(stopLate)
            main.postDelayed(stopLate, HANDED_STOP_MS)
            return
        }
        // asks for the result; the listener ends the phrase and releases the engine
        try { live.stopListening() } catch (e: RuntimeException) { done = true; release() }
    }

    /** Drop the phrase without a result. */
    override fun cancel() {
        done = true
        release()
    }

    private fun release() {
        VoiceWorld.micLevel = 0f
        main.removeCallbacks(stopLate)
        mic?.close()
        mic = null
        val old = engine ?: return
        engine = null
        try { old.cancel() } catch (e: RuntimeException) { }
        try { old.destroy() } catch (e: RuntimeException) { }
    }

    private fun ended(how: String) =
        android.util.Log.d("VoiceSession", "recogniser $how peak_db=$peakDb after ${android.os.SystemClock.uptimeMillis() - startedAt}ms")

    private fun best(bundle: Bundle?): String? =
        bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull { it.isNotBlank() }?.trim()

    private companion object {
        /** After the handed sound ends, how long the service may take to finish it before it is asked to. */
        const val HANDED_STOP_MS = 1_500L
    }
}

/**
 * For the emulator, which has no speech recognizer: when the debug receiver has set
 * [VoiceWorld.heardInstead], a hold listens quietly and delivers that sentence on release, so the
 * hold can be tested end to end. Release builds never set it, so this is [inner] unchanged.
 */
internal class StandInRecognizer(private val inner: Recognizer) : Recognizer {
    private var finalCb: ((String) -> Unit)? = null
    private var said = ""
    private var ear: (Ear) -> Unit = {}

    override fun onEar(listener: (Ear) -> Unit) { ear = listener; inner.onEar(listener) }

    override fun start(onPartial: (String) -> Unit, onFinal: (String) -> Unit, onError: (String) -> Unit) {
        said = VoiceWorld.heardInstead.orEmpty()
        if (said.isEmpty()) { finalCb = null; inner.start(onPartial, onFinal, onError); return }
        finalCb = onFinal
        ear(Ear.OPEN)
    }

    override fun stop() {
        val cb = finalCb
        if (cb == null) { inner.stop(); return }
        finalCb = null
        cb(said)
    }

    override fun cancel() { finalCb = null; inner.cancel() }
    override fun hush(ms: Long) = finalCb == null && inner.hush(ms)
    override fun warm() = inner.warm()
    override fun cool() = inner.cool()
}
