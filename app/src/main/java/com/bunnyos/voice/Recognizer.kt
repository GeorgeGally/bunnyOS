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
}

/**
 * Android's [SpeechRecognizer], asked to stay on the device. Main thread only, as the platform
 * requires. A new recognizer is made for every phrase and destroyed at its end, so a failed
 * session can never leave the microphone held.
 */
internal class AndroidRecognizer(private val context: Context) : Recognizer {
    private var engine: SpeechRecognizer? = null
    private var done = true
    private var spare: SpeechRecognizer? = null
    private var startedAt = 0L
    /** The loudest moment of this phrase, logged at its end: tells a silent microphone from words not understood. */
    private var peakDb = -99f
    private var ear: (Ear) -> Unit = {}

    override fun onEar(listener: (Ear) -> Unit) { ear = listener }

    override fun warm() {
        if (spare != null || engine != null) return
        if (!SpeechRecognizer.isRecognitionAvailable(context)) return
        spare = try { SpeechRecognizer.createSpeechRecognizer(context).also(::connect) } catch (e: RuntimeException) { null }
    }

    /** Making a recogniser does not reach the speech service; asking what it supports does, so the connection is up before the press. */
    private fun connect(made: SpeechRecognizer) {
        if (android.os.Build.VERSION.SDK_INT < 33) return
        made.checkRecognitionSupport(request(), context.mainExecutor, object : android.speech.RecognitionSupportCallback {
            override fun onSupportResult(support: android.speech.RecognitionSupport) {}
            override fun onError(error: Int) {}
        })
    }

    private fun request() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
        .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)

    override fun cool() {
        val old = spare ?: return
        spare = null
        try { old.destroy() } catch (e: RuntimeException) { }
    }

    override fun start(onPartial: (String) -> Unit, onFinal: (String) -> Unit, onError: (String) -> Unit) {
        release()
        if (!SpeechRecognizer.isRecognitionAvailable(context)) { onError("unavailable"); return }
        // a recogniser made ahead of the hold starts at once; otherwise make one now
        val ready = spare
        spare = null
        val made = ready ?: try { SpeechRecognizer.createSpeechRecognizer(context) } catch (e: RuntimeException) { null }
        startedAt = android.os.SystemClock.uptimeMillis()
        peakDb = -99f
        android.util.Log.d("VoiceSession", "recogniser start warm=${ready != null}")
        if (made == null) { onError("unavailable"); return }
        engine = made
        done = false
        made.setRecognitionListener(object : RecognitionListener {
            override fun onPartialResults(partialResults: Bundle?) {
                if (done) return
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
                release()
                onError(describe(error))
            }

            override fun onReadyForSpeech(params: Bundle?) {
                android.util.Log.d("VoiceSession", "timing recogniser_ready_ms=${android.os.SystemClock.uptimeMillis() - startedAt}")
                if (!done) ear(Ear.OPEN)
            }
            override fun onBeginningOfSpeech() { if (!done) ear(Ear.VOICE) }
            override fun onRmsChanged(rmsdB: Float) {
                if (done) return
                peakDb = maxOf(peakDb, rmsdB)
                VoiceWorld.micLevel = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
            }
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { if (!done) ear(Ear.PAUSE) }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        try { made.startListening(request()) } catch (e: RuntimeException) { done = true; release(); onError("unavailable") }
    }

    override fun stop() {
        val live = engine ?: return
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
        val old = engine ?: return
        engine = null
        try { old.cancel() } catch (e: RuntimeException) { }
        try { old.destroy() } catch (e: RuntimeException) { }
    }

    private fun ended(how: String) =
        android.util.Log.d("VoiceSession", "recogniser $how peak_db=$peakDb after ${android.os.SystemClock.uptimeMillis() - startedAt}ms")

    private fun best(bundle: Bundle?): String? =
        bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull { it.isNotBlank() }?.trim()

    private fun describe(code: Int) = when (code) {
        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> VoiceSession.NOTHING_HEARD
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "no microphone permission"
        SpeechRecognizer.ERROR_AUDIO -> "microphone unavailable"
        else -> "recognizer error $code"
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
    override fun warm() = inner.warm()
    override fun cool() = inner.cool()
}
