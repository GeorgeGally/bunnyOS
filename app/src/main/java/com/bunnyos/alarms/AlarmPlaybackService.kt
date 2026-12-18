package com.bunnyos.alarms

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.bunnyos.R

internal fun AlarmSound.resource(): Int = when (this) {
    AlarmSound.BUNNY -> R.raw.alarm_bunny
    AlarmSound.ROOSTER -> R.raw.alarm_rooster
    AlarmSound.TRUMPET -> R.raw.alarm_trumpet
    AlarmSound.ROBOT -> R.raw.alarm_robot
}

internal fun alarmPlayer(context: android.content.Context, sound: AlarmSound, loop: Boolean): MediaPlayer =
    MediaPlayer().apply {
        setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
        context.resources.openRawResourceFd(sound.resource()).use { setDataSource(it.fileDescriptor, it.startOffset, it.length) }
        isLooping = loop
        prepare()
    }

class AlarmPlaybackService : Service() {
    private val ringer by lazy { Ringer(this, "alarm") }
    private val handler = Handler(Looper.getMainLooper())
    private val timeout = Runnable { stopSelf() }

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val id = intent?.getStringExtra("id") ?: return stop(startId)
        if (intent.action == DISMISS || intent.action == SNOOZE) {
            if (ringing?.id == id) {
                if (intent.action == SNOOZE) AlarmStore(this).snooze(id)
                stopSelf()
            } else if (ringing == null) stopSelf()
            return START_NOT_STICKY
        }
        val alarm = AlarmStore(this).find(id) ?: return stop(startId)
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Wake-up alarms", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "bunnyOS alarm clock"
            setSound(null, null)
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 200, 160, 200)
        })
        val open = ringer.screen()
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.alarm_icon).setContentTitle("Time to wake up!")
            .setContentText(alarm.sound.title).setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC).setOngoing(true)
            .setContentIntent(open)
            .setFullScreenIntent(open, true)
            .addAction(Notification.Action.Builder(null, "Snooze 5 min", action(SNOOZE, id)).build())
            .addAction(Notification.Action.Builder(null, "I'm up!", action(DISMISS, id)).build())
            .build()
        startForeground(NOTIFICATION, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        ringing = alarm
        TimerRingService.interrupt()
        ringer.start(alarm.sound, 0.7f, VibrationEffect.createWaveform(longArrayOf(0, 200, 160, 200, 2200), 0),
            MAX_RING_MILLIS + 10_000) { stopSelf() }
        handler.removeCallbacks(timeout)
        handler.postDelayed(timeout, MAX_RING_MILLIS)
        return START_NOT_STICKY
    }

    private fun action(action: String, id: String) = PendingIntent.getService(this, 0,
        Intent(this, AlarmPlaybackService::class.java).setAction(action)
            .setData(Uri.parse("bunnyos://alarms/$id")).putExtra("id", id),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun stop(id: Int): Int { stopSelf(id); return START_NOT_STICKY }

    override fun onDestroy() {
        handler.removeCallbacks(timeout)
        ringer.stop()
        ringing = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    companion object {
        internal var ringing by mutableStateOf<Alarm?>(null)
            private set
        const val DISMISS = "com.bunnyos.alarms.DISMISS"
        const val SNOOZE = "com.bunnyos.alarms.SNOOZE"
        internal const val CHANNEL = "bunnyos-alarms"
        private const val NOTIFICATION = 7001
        private const val MAX_RING_MILLIS = 5 * 60 * 1000L
    }
}
