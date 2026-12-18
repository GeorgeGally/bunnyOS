package com.bunnyos.charging

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.View
import android.view.WindowManager

/**
 * Starts [ChargingActivity] when power is connected. Lives in whichever system-bound service
 * (accessibility, notification listener) the system already keeps running, so it adds no
 * service, wake lock or polling of its own: it only listens for two system broadcasts.
 */
internal object ChargingTrigger {
    /** True while the screen is on display; a stopped copy left in the background does not count. */
    @Volatile var showing = false
    @Volatile var current: android.app.Activity? = null
    @Volatile var dismissedThisCharge = false
    private var lastLaunch = 0L

    private var appContext: Context? = null
    private val hosts = mutableListOf<Pair<Context, Boolean>>()
    private val main = Handler(Looper.getMainLooper())

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_POWER_CONNECTED -> {
                    dismissedThisCharge = false
                    launch(context, "power")
                }
                Intent.ACTION_POWER_DISCONNECTED -> onUnplugged()
            }
        }
    }

    fun onUnplugged() {
        dismissedThisCharge = false
        // Do not leave a stale copy in the background for the next plug-in to land on.
        current?.let { screen -> screen.runOnUiThread { screen.finishAndRemoveTask() } }
    }

    fun isPlugged(context: Context): Boolean {
        val sticky = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        return (sticky?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
    }

    /** Called by each bound service when it connects; the receiver exists once, whoever asks. */
    @Synchronized fun attach(context: Context, accessibility: Boolean = false) {
        hosts += context to accessibility
        if (hosts.size > 1) return
        appContext = context.applicationContext
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        appContext?.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
    }

    @Synchronized fun detach(context: Context) {
        hosts.removeAll { it.first === context }
        if (hosts.isNotEmpty()) return
        runCatching { appContext?.unregisterReceiver(receiver) }
    }

    fun launch(context: Context, why: String) {
        if (!ChargingPolicy.shouldLaunch(isPlugged(context), showing, dismissedThisCharge)) return
        // The power broadcast and Google's window event arrive within a moment of each other.
        val tick = SystemClock.elapsedRealtime()
        if (tick - lastLaunch < 3000) return
        lastLaunch = tick
        Log.i("BunnyCharging", "launch ($why)")
        val intent = Intent(context, ChargingActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        // A background app may only start an activity while it owns a visible window of its own, so
        // hold a 1-pixel invisible overlay (accessibility overlay, else "display over other apps") for
        // the instant of the launch.
        val host = synchronized(this) { hosts.firstOrNull { it.second } ?: hosts.firstOrNull() }
        val overlay = host?.let { (owner, accessibility) ->
            when {
                accessibility -> WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
                Settings.canDrawOverlays(owner) -> WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                else -> null
            }?.let { owner to it }
        }
        if (overlay == null) {
            Log.w("BunnyCharging", "no overlay permission; launching without one")
            context.startActivity(intent)
            return
        }
        val (owner, type) = overlay
        val windows = owner.getSystemService(WindowManager::class.java)
        val pixel = View(owner)
        val params = WindowManager.LayoutParams(1, 1, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT)
        windows.addView(pixel, params)
        main.postDelayed({
            runCatching { owner.startActivity(intent) }.onFailure { Log.w("BunnyCharging", "start failed", it) }
            main.postDelayed({ runCatching { windows.removeView(pixel) } }, 1500)
        }, 60)
    }
}
