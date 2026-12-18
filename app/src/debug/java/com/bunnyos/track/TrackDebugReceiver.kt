package com.bunnyos.track

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Debug-only stand-in for the tracking push and for the sensors an emulator does not have (tools/track/e2e-track.sh).
 *   adb shell am broadcast -n <pkg>/com.bunnyos.track.TrackDebugReceiver [--ez push true] [--ez worn false] [--ez moved true] [--ez look true]
 * push: as TalkPushService does it, ask the family server. worn, moved: what the wrist and motion sensors would say. look: do not wait for the alarm.
 */
class TrackDebugReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.hasExtra("worn")) TrackWorld.debugWorn = intent.getBooleanExtra("worn", true)
        if (intent.getBooleanExtra("moved", false)) TrackService.live?.moved()
        if (intent.getBooleanExtra("look", false)) TrackService.live?.tick() ?: TrackWorld.wake(context)
        if (intent.getBooleanExtra("push", false)) { val p = goAsync(); TrackWorld.run { TrackWorld.sync(context); p.finish() } }
    }
}
