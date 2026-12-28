package com.bunnyos.location

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.LocationListener
import android.location.LocationManager
import android.location.LocationRequest
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import com.bunnyos.MainActivity
import com.bunnyos.R

/**
 * Listens to the GPS for Walk and Draw. A watch sleeps seconds after the wrist drops, so the walk
 * goes on while the screen is dark; leaving the page with the screen lit ends it. Positions stay
 * in [DrawWorld], in memory.
 */
class WalkService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val power by lazy { getSystemService(PowerManager::class.java) }
    private val locations by lazy { getSystemService(LocationManager::class.java) }
    private var awake: PowerManager.WakeLock? = null
    private var leftAt = 0L
    private val listener = LocationListener { DrawWorld.onFix(it) }
    private val check = Runnable { stopIfOver() }

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (walking) return START_NOT_STICKY
        try {
            startForeground(NOTIFICATION, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
            listen()
        } catch (e: RuntimeException) {
            // the page was left, or the permission taken away, before the service came up
            Log.w(TAG, "walk not started: ${e.javaClass.simpleName}")
            stopSelf()
            return START_NOT_STICKY
        }
        live = this
        awake = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "bunnyos:walk").apply { acquire(MAX_AWAY_MS) }
        if (!onPage) left()
        return START_NOT_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun listen() {
        val providers = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && locations.hasProvider(LocationManager.FUSED_PROVIDER)) add(LocationManager.FUSED_PROVIDER)
            if (locations.hasProvider(LocationManager.GPS_PROVIDER)) add(LocationManager.GPS_PROVIDER)
        }
        for (p in providers) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                locations.requestLocationUpdates(p, LocationRequest.Builder(1000L).setQuality(LocationRequest.QUALITY_HIGH_ACCURACY).build(), mainExecutor, listener)
            else locations.requestLocationUpdates(p, 1000L, 0f, listener, Looper.getMainLooper())
        }
    }

    private fun shown() {
        main.removeCallbacks(check)
        awake?.acquire(MAX_AWAY_MS)
    }

    private fun left() {
        leftAt = SystemClock.elapsedRealtime()
        main.removeCallbacks(check)
        // the page can go a moment before the screen counts as off
        main.postDelayed(check, SETTLE_MS)
    }

    private fun stopIfOver() {
        val now = SystemClock.elapsedRealtime()
        val away = now - leftAt
        val still = now - maxOf(leftAt, DrawWorld.movedAt)
        // on the charger nobody is walking: GPS drift there kept a walk (GPS and a wake lock) going for the whole charge
        val charging = getSystemService(android.os.BatteryManager::class.java)?.isCharging == true
        val over = if (away < CHECK_MS) power.isInteractive || charging else charging || still > MAX_STILL_MS || away > MAX_AWAY_MS
        if (over) stopSelf() else main.postDelayed(check, CHECK_MS)
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Walk and Draw", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.steps_icon).setContentTitle("Walk and Draw")
            .setContentIntent(open).setOngoing(true).setLocalOnly(true).build()
    }

    override fun onDestroy() {
        if (live === this) live = null
        main.removeCallbacksAndMessages(null)
        locations.removeUpdates(listener)
        awake?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }

    companion object {
        private const val TAG = "bunnyOS.walk"
        private const val CHANNEL = "bunnyos-walk"
        private const val NOTIFICATION = 7003
        private const val SETTLE_MS = 1_500L
        private const val CHECK_MS = 30_000L
        /** With the page out of sight: standing still this long, or away this long, ends the walk. */
        private const val MAX_STILL_MS = 10 * 60_000L
        private const val MAX_AWAY_MS = 45 * 60_000L

        private var live: WalkService? = null
        private var onPage = false

        /** A walk is being drawn, perhaps with the screen off: the next look at the watch shows it. */
        internal val walking get() = live != null

        /** The page is in front. Only call it then: Android refuses location to a service started from behind. */
        internal fun show(context: Context) {
            onPage = true
            live?.shown() ?: runCatching { context.startService(Intent(context, WalkService::class.java)) }
                .onFailure { Log.w(TAG, "walk not started: ${it.javaClass.simpleName}") }
        }

        internal fun leave() { onPage = false; live?.left() }
    }
}
