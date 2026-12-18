package com.bunnyos.alarms

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.bunnyos.R
import com.bunnyos.face.Chrono

/** Rings the finished timer through [TimerRing]'s states until it is dismissed, screen on or off. */
class TimerRingService : Service() {
    private val ringer by lazy { Ringer(this, "timer") }
    private val handler = Handler(Looper.getMainLooper())
    private val advance = Runnable { enter(state.next(AlarmPlaybackService.ringing != null)) }
    private var since = 0L
    private val swell = object : Runnable {
        override fun run() {
            val elapsed = SystemClock.elapsedRealtime() - since
            ringer.volume(TimerRing.volume(elapsed))
            if (TimerRing.volume(elapsed) < TimerRing.volume(Long.MAX_VALUE)) handler.postDelayed(this, 500)
        }
    }

    override fun onCreate() { super.onCreate(); live = this }

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            START -> enter(TimerRing.begin(AlarmPlaybackService.ringing != null))
            HUSH -> enter(TimerRing.OFF)
            DISMISS -> { Chrono.dismiss(); enter(TimerRing.OFF) }
            else -> if (state == TimerRing.OFF) stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun enter(next: TimerRing) {
        Log.i(TAG, "$state -> $next")
        handler.removeCallbacks(advance)
        handler.removeCallbacks(swell)
        state = next
        if (next == TimerRing.OFF) { stopSelf(); return }
        // every start of a foreground service must go to the foreground, even when it only waits
        startForeground(NOTIFICATION, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        handler.postDelayed(advance, next.lastsMs)
        if (!next.audible) { ringer.hush(); return }
        since = SystemClock.elapsedRealtime()
        ringer.start(AlarmSound.TRUMPET, TimerRing.volume(0), BUZZ, AWAKE_MS) { enter(TimerRing.OFF) }
        handler.post(swell)
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Timer", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null)
                enableVibration(false)
            })
        val stop = PendingIntent.getService(this, 0, Intent(this, TimerRingService::class.java).setAction(DISMISS),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.alarm_icon).setContentTitle("Time is up!")
            .setCategory(Notification.CATEGORY_ALARM).setVisibility(Notification.VISIBILITY_PUBLIC).setOngoing(true)
            .setContentIntent(if (state.audible) ringer.screen() else stop)
            .apply { if (state.audible) setFullScreenIntent(ringer.screen(), true) }
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .build()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        ringer.stop()
        live = null
        state = TimerRing.OFF
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    companion object {
        internal var state by mutableStateOf(TimerRing.OFF)
            private set
        private const val TAG = "bunnyOS.timer"
        private const val START = "com.bunnyos.timer.START"
        private const val HUSH = "com.bunnyos.timer.HUSH"
        private const val DISMISS = "com.bunnyos.timer.DISMISS"
        private const val CHANNEL = "bunnyos-timer"
        private const val NOTIFICATION = 7002
        private val AWAKE_MS = TimerRing.entries.sumOf { it.lastsMs } + 10_000

        /** Pairs of pulses that grow stronger, then keep going at the last strength. */
        private val BUZZ: VibrationEffect by lazy {
            val strengths = intArrayOf(60, 110, 170, 255)
            VibrationEffect.createWaveform(
                LongArray(strengths.size * 4) { longArrayOf(200, 160, 200, 2200)[it % 4] },
                IntArray(strengths.size * 4) { if (it % 2 == 0) strengths[it / 4] else 0 },
                (strengths.size - 1) * 4,
            )
        }

        private fun intent(context: Context, action: String) = Intent(context, TimerRingService::class.java).setAction(action)

        internal fun ring(context: Context) { context.startForegroundService(intent(context, START)) }

        /** The child answered: quiet, and the timer is ready to be set again. */
        internal fun dismiss(context: Context) { Chrono.dismiss(); hush(context) }

        /** Only the ring ends; [Chrono] calls this as it moves on, so a timer it is just starting is left alone. */
        internal fun hush(context: Context) {
            if (state != TimerRing.OFF) context.startService(intent(context, HUSH))
        }

        private var live: TimerRingService? = null

        /** An alarm takes over, at once so the two never sound together; the timer rings again after it. */
        internal fun interrupt() { if (state.audible) live?.enter(state.interrupted()) }
    }
}
