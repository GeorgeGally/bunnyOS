package com.bunnyos.friends

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper

/**
 * Debug-only: the emulator has no step sensor and cannot inject a fast shake, so this feeds the
 * Friend the same calls the sensors make. `adb shell am broadcast -n com.bunnyos/.friends.MotionDebugReceiver
 * --es kind shake` `--es kind jump`, or `--es kind walk --ei steps 10`. Does nothing visible unless the Friend page is showing.
 */
class MotionDebugReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val main = Handler(Looper.getMainLooper())
        when (intent.getStringExtra("kind")) {
            "shake" -> main.post { FriendWorld.brain.shake() }
            "jump" -> main.post { FriendWorld.brain.lift() }
            "walk" -> repeat(intent.getIntExtra("steps", 8).coerceIn(1, 60)) { i ->
                main.postDelayed({ FriendWorld.brain.step() }, i * 500L)
            }
        }
    }
}
