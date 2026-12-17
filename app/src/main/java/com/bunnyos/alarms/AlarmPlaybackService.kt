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
    private var player: MediaPlayer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val handler = Handler(Looper.getMainLooper())
    private val timeout = Runnable { stopSelf() }
    private val vibrator by lazy { getSystemService(Vibrator::class.java) }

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
        val open = PendingIntent.getActivity(this, 0,
            Intent(this, AlarmRingingActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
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
        releaseAudio()
        ringing = alarm
        wakeLock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "bunnyOS:alarm").apply {
            acquire(MAX_RING_MILLIS + 10_000)
        }
        // lift the watch out of doze / always-on so the ring screen is actually seen
        @Suppress("DEPRECATION")
        getSystemService(PowerManager::class.java).newWakeLock(
            PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or PowerManager.ON_AFTER_RELEASE, "bunnyOS:alarm-screen"
        ).acquire(15_000)
        player = alarmPlayer(this, alarm.sound, true).apply {
            setVolume(0.7f, 0.7f)
            setWakeMode(this@AlarmPlaybackService, PowerManager.PARTIAL_WAKE_LOCK)
            setOnErrorListener { _, _, _ -> stopSelf(); true }
            start()
        }
        vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 200, 160, 200, 2200), 0),
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
        // the full-screen intent only wakes a sleeping screen; when the watch is awake, bring the ring screen up ourselves
        runCatching {
            val options = ActivityOptions.makeBasic()
            if (Build.VERSION.SDK_INT >= 34) options.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
            open.send(this, 0, null, null, null, null, options.toBundle())
        }
        handler.removeCallbacks(timeout)
        handler.postDelayed(timeout, MAX_RING_MILLIS)
        return START_NOT_STICKY
    }

    private fun action(action: String, id: String) = PendingIntent.getService(this, 0,
        Intent(this, AlarmPlaybackService::class.java).setAction(action)
            .setData(Uri.parse("bunnyos://alarms/$id")).putExtra("id", id),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun stop(id: Int): Int { stopSelf(id); return START_NOT_STICKY }

    private fun releaseAudio() {
        player?.release()
        player = null
        vibrator.cancel()
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    override fun onDestroy() {
        handler.removeCallbacks(timeout)
        releaseAudio()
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
