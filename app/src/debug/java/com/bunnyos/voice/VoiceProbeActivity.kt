package com.bunnyos.voice

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.util.Log
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

/**
 * Debug-only BV0 probe (never in release builds). Answers three questions on the real watch:
 * is on-device speech recognition available, what does it hear, and what does the mic record.
 *
 * It only ever uses the on-device recogniser. If that is unavailable it says so and does nothing;
 * it never falls back to the default recogniser, which may send audio off the watch.
 * Recordings go to the app's external files dir (`voiceprobe/`) for `adb pull`. Results are
 * logged under `bunnyOS.voiceprobe`. Run in airplane mode with lockdown applied.
 *
 * adb shell am start -n com.bunnyos/.voice.VoiceProbeActivity
 */
class VoiceProbeActivity : Activity() {
    private lateinit var out: TextView
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var startedAt = 0L
    private var take = 0
    @Volatile private var recording = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        out = TextView(this).apply { textSize = 12f; gravity = Gravity.CENTER_HORIZONTAL }
        val listen = Button(this).apply { text = "Listen"; setOnClickListener { listen() } }
        val record = Button(this).apply { text = "Record 5s"; setOnClickListener { record() } }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(48, 64, 48, 96)
            addView(listen); addView(record); addView(out)
        }
        setContentView(ScrollView(this).apply { addView(column) })
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
        }
        report()
    }

    private fun onDevice(): Boolean =
        Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(this)

    private fun report() {
        say("on-device recognition: ${onDevice()}\nany recognition service: ${SpeechRecognizer.isRecognitionAvailable(this)}\nlocale: ${Locale.getDefault().toLanguageTag()}")
        tts = TextToSpeech(this) { status ->
            val engine = tts ?: return@TextToSpeech
            if (status != TextToSpeech.SUCCESS) { say("tts init failed: $status"); return@TextToSpeech }
            val offline = engine.voices.orEmpty().filter {
                !it.isNetworkConnectionRequired && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features
            }
            say("tts engine: ${engine.defaultEngine}\noffline voices: ${offline.size} (${offline.map { it.locale.toLanguageTag() }.distinct().take(6)})")
        }
    }

    private fun listen() {
        if (Build.VERSION.SDK_INT < 31 || !onDevice()) { say("no on-device recogniser: not listening"); return }
        recognizer?.destroy()
        val r = SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
        recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { say("listening…") }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
            override fun onError(error: Int) { say("error $error after ${SystemClock.elapsedRealtime() - startedAt} ms") }
            override fun onResults(results: Bundle?) {
                val texts = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                val scores = results?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)
                say("heard: ${texts.firstOrNull() ?: "(nothing)"}\nconfidence: ${scores?.firstOrNull() ?: "n/a"}\n${SystemClock.elapsedRealtime() - startedAt} ms\nalternatives: ${texts.drop(1).take(3)}")
            }
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 4)
        startedAt = SystemClock.elapsedRealtime()
        r.startListening(intent)
    }

    /** Five seconds of 16 kHz mono PCM from the watch mic, written as WAV. */
    private fun record() {
        if (recording) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { say("no mic permission"); return }
        recording = true
        val n = ++take
        say("recording $n…")
        Thread {
            val rate = 16_000
            val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val pcm = ShortArray(rate * 5)
            var got = 0
            var peak = 0
            val rec = try {
                AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 4096) * 2)
            } catch (e: SecurityException) { null }
            try {
                if (rec == null || rec.state != AudioRecord.STATE_INITIALIZED) { runOnUiThread { say("mic unavailable") }; return@Thread }
                rec.startRecording()
                while (got < pcm.size) {
                    val read = rec.read(pcm, got, minOf(1600, pcm.size - got))
                    if (read <= 0) break
                    for (i in got until got + read) peak = maxOf(peak, kotlin.math.abs(pcm[i].toInt()))
                    got += read
                }
                rec.stop()
                val dir = File(getExternalFilesDir(null), "voiceprobe").apply { mkdirs() }
                val file = File(dir, "take-%02d.wav".format(n))
                val data = got * 2
                val buf = ByteBuffer.allocate(44 + data).order(ByteOrder.LITTLE_ENDIAN)
                buf.put("RIFF".toByteArray()).putInt(36 + data).put("WAVE".toByteArray())
                buf.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
                buf.put("data".toByteArray()).putInt(data)
                for (i in 0 until got) buf.putShort(pcm[i])
                file.writeBytes(buf.array())
                val percent = peak * 100 / 32767
                runOnUiThread { say("saved ${file.name}\npeak $percent% of full scale") }
            } finally {
                rec?.release()
                recording = false
            }
        }.start()
    }

    private fun say(text: String) {
        Log.i(TAG, text.replace('\n', ' '))
        out.text = text
    }

    override fun onDestroy() {
        recognizer?.destroy(); recognizer = null
        tts?.shutdown(); tts = null
        super.onDestroy()
    }

    private companion object { const val TAG = "bunnyOS.voiceprobe" }
}
