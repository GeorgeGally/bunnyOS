package com.bunnyos.voice

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper

/**
 * Debug-only: types a sentence to the Friend as if it had been heard, so the emulator needs no
 * microphone. `adb shell am broadcast -n com.bunnyos/.voice.VoiceDebugReceiver --es text "hello"`.
 * Use invented sentences only. `--el listenms 4000` shows the listening face for that long instead (the emulator has no speech recognizer). Does nothing unless the Friend page is showing.
 */
class VoiceDebugReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val hold = intent.getLongExtra("listenms", 0L)
        if (hold > 0) { Handler(Looper.getMainLooper()).post { VoiceWorld.session?.holdListening(hold.coerceAtMost(30_000)) }; return }
        if (intent.hasExtra("holdtext")) { VoiceWorld.heardInstead = intent.getStringExtra("holdtext")?.takeIf { it.isNotBlank() }; return }
        val text = intent.getStringExtra("text") ?: return
        Handler(Looper.getMainLooper()).post { VoiceWorld.session?.inject(text) }
    }
}
