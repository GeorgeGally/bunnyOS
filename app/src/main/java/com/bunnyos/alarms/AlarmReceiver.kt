package com.bunnyos.alarms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val store = AlarmStore(context)
        if (intent.action != AlarmStore.FIRE) {
            store.restore()
            return
        }
        val id = intent.data?.lastPathSegment ?: return
        val alarm = store.consume(id, intent.getLongExtra("at", 0)) ?: return
        context.startForegroundService(Intent(context, AlarmPlaybackService::class.java)
            .putExtra("id", alarm.id))
    }
}
