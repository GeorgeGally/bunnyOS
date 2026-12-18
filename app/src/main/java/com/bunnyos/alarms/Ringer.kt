package com.bunnyos.alarms

import android.app.ActivityOptions
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Build
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator

/** The ring itself, shared by the alarms and the timer: a looping sound on the alarm stream, the buzz, and a watch kept awake for it. */
internal class Ringer(private val service: Service, private val tag: String) {
    private var player: MediaPlayer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val power by lazy { service.getSystemService(PowerManager::class.java) }
    private val vibrator by lazy { service.getSystemService(Vibrator::class.java) }

    /** Opens the ring screen; the notification's full-screen intent uses the same one. */
    fun screen(): PendingIntent = PendingIntent.getActivity(service, 0,
        Intent(service, AlarmRingingActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /** Rings until [hush] or [stop], keeping the processor awake for at most [awakeMs]. */
    fun start(sound: AlarmSound, volume: Float, buzz: VibrationEffect, awakeMs: Long, onError: () -> Unit) {
        stop()
        wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "bunnyOS:$tag").apply { acquire(awakeMs) }
        // lift the watch out of doze / always-on so the ring screen is actually seen
        @Suppress("DEPRECATION")
        power.newWakeLock(
            PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or PowerManager.ON_AFTER_RELEASE, "bunnyOS:$tag-screen"
        ).acquire(15_000)
        player = alarmPlayer(service, sound, true).apply {
            setVolume(volume, volume)
            setWakeMode(service, PowerManager.PARTIAL_WAKE_LOCK)
            setOnErrorListener { _, _, _ -> onError(); true }
            start()
        }
        vibrator.vibrate(buzz, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
        // the full-screen intent only wakes a sleeping screen; when the watch is awake, bring the ring screen up ourselves
        runCatching {
            val options = ActivityOptions.makeBasic()
            if (Build.VERSION.SDK_INT >= 34) options.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
            screen().send(service, 0, null, null, null, null, options.toBundle())
        }
    }

    fun volume(v: Float) { player?.setVolume(v, v) }

    /** Silent, but still awake. */
    fun hush() {
        // cancelling the buzz stops it for the whole app, so only the one that rings may
        val ringing = player ?: return
        ringing.release()
        player = null
        vibrator.cancel()
    }

    fun stop() {
        hush()
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }
}
