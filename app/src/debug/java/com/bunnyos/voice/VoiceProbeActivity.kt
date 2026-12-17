package com.bunnyos.voice

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.net.ConnectivityManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Locale

/**
 * Debug-only offline feasibility probe. Adult scripted phrases first.
 * No recordings, logs, persistence, uploads or default/cloud recognizer.
 * Recognition content is shown transiently on the watch for manual scoring.
 */
class VoiceProbeActivity : Activity() {
    private lateinit var out: TextView
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private val handler = Handler(Looper.getMainLooper())
    private var generation = 0
    private var startedAt = 0L
    private var foreground = false
    private var stopping = false
    private var timeout: Runnable? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        out = TextView(this).apply { textSize = 12f; gravity = Gravity.CENTER_HORIZONTAL }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(48, 48, 48, 60)
            addView(Button(context).apply { text = "Listen offline"; setOnClickListener { listen() } })
            addView(Button(context).apply { text = "Finish"; setOnClickListener { finishTurn() } })
            addView(Button(context).apply { text = "Cancel"; setOnClickListener { cancelTurn("Cancelled") } })
            addView(out)
        }
        setContentView(ScrollView(this).apply { addView(column) })
        report()
    }

    private fun onDevice(): Boolean = Build.VERSION.SDK_INT >= 31 &&
        runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(this) }.getOrDefault(false)

    private fun offline(): Boolean {
        if (Settings.Global.getInt(contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) != 1) return false
        val cm = getSystemService(ConnectivityManager::class.java) ?: return false
        return cm.activeNetwork == null
    }

    private fun report() {
        out.text = "On-device ASR: ${onDevice()}\nAirplane/no active network: ${offline()}\nTurn off Wi-Fi and Bluetooth before testing."
        tts = TextToSpeech(this) { status ->
            val engine = tts ?: return@TextToSpeech
            if (isDestroyed || status != TextToSpeech.SUCCESS) return@TextToSpeech
            val voices = runCatching { engine.voices.orEmpty().count {
                !it.isNetworkConnectionRequired && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features
            } }.getOrDefault(0)
            if (recognizer == null) out.append("\nInstalled offline voices: $voices")
        }
    }

    private fun clearTimeout() {
        timeout?.let { handler.removeCallbacks(it) }
        timeout = null
    }

    private fun cancelTurn(message: String) {
        generation++
        clearTimeout()
        stopping = false
        val r = recognizer
        recognizer = null
        runCatching { r?.cancel() }
        runCatching { r?.destroy() }
        out.text = message
    }

    private fun finishTurn() {
        val r = recognizer ?: return
        if (stopping) return
        stopping = true
        clearTimeout()
        out.text = "Recognizing…"
        if (runCatching { r.stopListening() }.isFailure) {
            cancelTurn("Could not stop recognition")
            return
        }
        val g = generation
        timeout = Runnable { if (g == generation) cancelTurn("Recognition timed out") }.also {
            handler.postDelayed(it, 4000)
        }
    }

    private fun listen() {
        if (!foreground || !hasWindowFocus() || recognizer != null) return
        if (!offline()) { out.text = "Airplane mode and no active network required"; return }
        if (Build.VERSION.SDK_INT < 31 || !onDevice()) { out.text = "No on-device recognizer"; return }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
            out.text = "Grant mic permission, then tap Listen again."
            return
        }
        val r = runCatching { SpeechRecognizer.createOnDeviceSpeechRecognizer(this) }.getOrNull()
        if (r == null) { out.text = "Recognizer unavailable"; return }
        val g = ++generation
        recognizer = r
        stopping = false
        fun active() = g == generation && foreground && hasWindowFocus() && offline()
        fun terminal(message: String) {
            if (g != generation) return
            cancelTurn(if (active()) message else "Cancelled")
        }
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { if (active()) out.text = "Listening…" }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {
                if (!active() || stopping) return
                stopping = true
                clearTimeout()
                out.text = "Recognizing…"
                timeout = Runnable { if (g == generation) cancelTurn("Recognition timed out") }
                    .also { handler.postDelayed(it, 4000) }
            }
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
            override fun onError(error: Int) { terminal("Recognition error $error") }
            override fun onResults(results: Bundle?) {
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                val score = results?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)?.firstOrNull()
                terminal("Heard as: ${text?.take(300) ?: "(nothing)"}\nConfidence: ${score ?: "n/a"}\n${SystemClock.elapsedRealtime() - startedAt} ms")
            }
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.ENGLISH.toLanguageTag())
            .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        startedAt = SystemClock.elapsedRealtime()
        out.text = "Starting offline recognition…"
        if (runCatching { r.startListening(intent) }.isFailure) { cancelTurn("Recognition failed to start"); return }
        timeout = Runnable { if (g == generation) finishTurn() }.also { handler.postDelayed(it, 10000) }
    }

    override fun onResume() { super.onResume(); foreground = true }
    override fun onPause() { foreground = false; cancelTurn("Paused"); super.onPause() }
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus && ::out.isInitialized) cancelTurn("Cancelled")
    }
    override fun onDestroy() {
        cancelTurn("Closed")
        tts?.shutdown(); tts = null
        super.onDestroy()
    }
}
