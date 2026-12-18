package com.bunnyos.find

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Debug-only stand-in for the find push when the build has no Firebase (emulator, tools/find/e2e-find.sh). It runs exactly
 * what TalkPushService runs for an FCM find message: the watch still fetches the ring from the family server itself.
 *   adb shell am broadcast -n <pkg>/com.bunnyos.find.FindDebugReceiver --es findId <uuid> [--es findStop 1]
 */
class FindDebugReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val data = buildMap {
            intent.getStringExtra("findId")?.let { put("findId", it) }
            intent.getStringExtra("findStop")?.let { put("findStop", it) }
        }
        FindLogic.parsePush(data)?.let { FindRingService.onPush(context.applicationContext, it) }
    }
}
