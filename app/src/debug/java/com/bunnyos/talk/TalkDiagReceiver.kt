package com.bunnyos.talk

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import java.io.File
import java.security.MessageDigest

/**
 * Debug-only: logs a fingerprint of the stored BunnyTalk pairing, never the token itself, then asks the server once.
 * `adb shell am broadcast -n com.bunnyos/.talk.TalkDiagReceiver` and read `adb logcat -s bunnyOS.talkdiag`.
 * The device id prefix and the token's sha256 prefix are what the server keeps (devices.id, devices.hash).
 */
class TalkDiagReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val done = goAsync()
        Thread {
            try {
                val file = File(context.noBackupFilesDir, "bunnytalk/identity")
                Log.i(TAG, "identity file exists=${file.exists()} size=${if (file.exists()) file.length() else -1}")
                val who = TalkStore(context).identity()
                if (who == null) { Log.i(TAG, "identity unreadable or missing (decrypt or parse failed when the file exists)"); return@Thread }
                val sha = MessageDigest.getInstance("SHA-256").digest(who.token.toByteArray()).joinToString("") { "%02x".format(it) }
                Log.i(TAG, "device=${who.id.take(8)}… tokenLength=${who.token.length} tokenHex=${who.token.matches(Regex("^[a-f0-9]{64}$"))} sha256=${sha.take(12)}…")
                val status = try { TalkApi.request("voice", who.token); 200 } catch (e: TalkHttp) { e.status } catch (e: Exception) { Log.i(TAG, "voice check failed: ${e.javaClass.simpleName}"); -1 }
                Log.i(TAG, "GET voice -> $status")
            } finally { done.finish() }
        }.start()
    }
    private companion object { const val TAG = "bunnyOS.talkdiag" }
}
