package com.bunnyos.charging

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.WindowManager
import com.bunnyos.MainActivity
import com.bunnyos.charging.ChargingPolicy.Moment

/**
 * Keeps [ChargingOverlay] up for as long as the watch is on the charger. Lives in whichever
 * system-bound service (accessibility, notification listener) the system already keeps running, so it
 * adds no service, wake lock or polling: off the charger it only listens for two system broadcasts.
 *
 * It is a window, not an activity, because Google's charging activity is started again during a charge
 * (a minute after the screen goes off, or when the system UI restarts) with no new power broadcast, and
 * the last activity started wins. An overlay window is above every activity, whoever starts last.
 *
 * Everything here runs on the main thread.
 */
internal object ChargingTrigger {
    private const val TAG = "BunnyCharging"
    private const val DISMISSED = "dismissed"

    private val hosts = mutableListOf<Pair<Context, Boolean>>()
    private val main = Handler(Looper.getMainLooper())
    private var app: Context? = null
    private var overlay: ChargingOverlay? = null
    private var overlayHost: Context? = null
    private var session = false

    private val power = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_POWER_CONNECTED -> {
                    pass(Moment.PLUGGED)
                    update(plugged = true, why = "power", wake = true)
                }
                Intent.ACTION_POWER_DISCONNECTED -> {
                    pass(Moment.UNPLUGGED)
                    update(plugged = false, why = "unplugged")
                }
            }
        }
    }

    /** Registered only during a charge. */
    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_ON -> overlay?.setScreenOn(true)
                Intent.ACTION_SCREEN_OFF -> {
                    overlay?.setScreenOn(false)
                    // Back under the dark screen, before Google's is started again.
                    if (isDismissed()) {
                        pass(Moment.SCREEN_OFF)
                        refresh("screen off")
                    }
                }
                // The side button went home.
                // The side button went home: bunnyOS is on its way, so keep covering until it is drawn.
                @Suppress("DEPRECATION") Intent.ACTION_CLOSE_SYSTEM_DIALOGS ->
                    if (intent.getStringExtra("reason") == "homekey" && overlay != null) leaveWhenShown()
            }
        }
    }

    private val playback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) = ringChanged()
    }
    private val mode by lazy { AudioManager.OnModeChangedListener { ringChanged() } }
    private val afterRing = Runnable { refresh("ring over") }

    /**
     * Going to bunnyOS from the charging screen. Google's charging screen waits under ours, and bunnyOS takes a moment to
     * be drawn (half a second on a cool watch, seconds on a busy one), so taking ours away at once showed Google's in
     * between. Ours stays up until bunnyOS has drawn itself, or [ChargingPolicy.LEAVE_COVER_MILLIS] at most.
     */
    private val cover = LeaveCover()
    private val leaveNow = Runnable { if (cover.leaving) leave() }

    private fun schedule() {
        main.removeCallbacks(leaveNow)
        cover.waitFrom(android.os.SystemClock.uptimeMillis())?.let { main.postDelayed(leaveNow, it) }
    }

    private fun leaveWhenShown() {
        if (overlay == null || cover.leaving) return
        cover.start(android.os.SystemClock.uptimeMillis())
        Log.i(TAG, "leaving, covering until bunnyOS is drawn")
        schedule()
    }

    /** bunnyOS has drawn a frame in front: the charging screen can go now without Google's showing through. */
    fun appShown() {
        if (!cover.leaving) return
        cover.drawn(android.os.SystemClock.uptimeMillis())
        schedule()
    }

    /** Called by each bound service when it connects; the receiver exists once, whoever asks. */
    fun attach(context: Context, accessibility: Boolean = false) {
        hosts += context to accessibility
        if (hosts.size == 1) {
            app = context.applicationContext
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_POWER_CONNECTED)
                addAction(Intent.ACTION_POWER_DISCONNECTED)
            }
            app?.registerReceiver(power, filter, Context.RECEIVER_EXPORTED)
        }
        // The app was restarted or updated while already on the charger.
        refresh("attached")
        if (hosts.size == 1) {
            main.removeCallbacks(lookAfterRestart)
            main.postDelayed(lookAfterRestart, ChargingPolicy.RESTART_LOOK_MILLIS)
        }
    }

    private val lookAfterRestart = Runnable {
        val left = isDismissed()
        val stays = ChargingPolicy.leftAfterRestart(left, MainActivity.lastInFrontAt == Long.MAX_VALUE)
        if (left && !stays) {
            setDismissed(false)
            refresh("restarted away from bunnyOS")
        }
    }

    fun detach(context: Context) {
        hosts.removeAll { it.first === context }
        // An accessibility window goes away with its service.
        if (overlayHost === context) hide()
        if (hosts.isNotEmpty()) return refresh("host changed")
        update(plugged = false, why = "detached")
        runCatching { app?.unregisterReceiver(power) }
    }

    /** Google's charging screen came up: cover it, also after the wearer left ours. */
    fun googleScreenShown() {
        pass(Moment.GOOGLE_SCREEN)
        refresh("window")
    }

    fun refresh(why: String) {
        val context = app ?: return
        update(isPlugged(context), why)
    }

    private fun update(plugged: Boolean, why: String, wake: Boolean = false) {
        val context = app ?: return
        setSession(context, plugged)
        main.removeCallbacks(afterRing)
        if (ChargingPolicy.shouldShow(plugged, isDismissed(), session && isRinging(context))) show(why, wake) else hide()
    }

    private fun ringChanged() {
        val context = app ?: return
        if (!session) return
        if (isRinging(context)) {
            main.removeCallbacks(afterRing)
            if (overlay != null) Log.i(TAG, "hidden (ringing)")
            hide()
        } else if (overlay == null && !main.hasCallbacks(afterRing)) {
            main.postDelayed(afterRing, ChargingPolicy.AFTER_RING_MILLIS)
        }
    }

    private fun show(why: String, wake: Boolean) {
        if (overlay != null) return
        val (host, type) = window() ?: run {
            Log.w(TAG, "\"display over other apps\" is not allowed; cannot cover Google's screen")
            return
        }
        val next = ChargingOverlay(host, type, wake, onExit = {
            // Leave for bunnyOS itself, not for Google's screen waiting underneath. Started while the
            // window is still up, which is what allows a start from the background.
            host.startActivity(Intent(host, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION))
            leaveWhenShown()
        })
        runCatching { next.show() }
            .onSuccess { overlay = next; overlayHost = host; Log.i(TAG, "shown ($why)") }
            .onFailure { Log.w(TAG, "could not show", it) }
    }

    private fun window(): Pair<Context, Int>? {
        val context = app ?: return null
        if (Settings.canDrawOverlays(context)) return context to WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        return hosts.firstOrNull { it.second }?.let { it.first to WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY }
    }

    private fun hide() {
        if (cover.leaving) { cover.done(); main.removeCallbacks(leaveNow) }
        overlay?.hide()
        overlay = null
        overlayHost = null
    }

    private fun leave() {
        cover.done()
        main.removeCallbacks(leaveNow)
        Log.i(TAG, "left until the screen goes off")
        setDismissed(true)
        update(plugged = true, why = "left")
    }

    private fun setSession(context: Context, on: Boolean) {
        if (on == session) return
        session = on
        val audio = context.getSystemService(AudioManager::class.java)
        if (on) {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
                @Suppress("DEPRECATION") addAction(Intent.ACTION_CLOSE_SYSTEM_DIALOGS)
            }
            context.registerReceiver(screen, filter, Context.RECEIVER_EXPORTED)
            audio.registerAudioPlaybackCallback(playback, main)
            if (Build.VERSION.SDK_INT >= 31) audio.addOnModeChangedListener(context.mainExecutor, mode)
        } else {
            context.unregisterReceiver(screen)
            audio.unregisterAudioPlaybackCallback(playback)
            if (Build.VERSION.SDK_INT >= 31) audio.removeOnModeChangedListener(mode)
        }
    }

    private fun isRinging(context: Context): Boolean {
        val audio = context.getSystemService(AudioManager::class.java)
        return ChargingPolicy.isRinging(audio.activePlaybackConfigurations.map { it.audioAttributes.usage }, audio.mode)
    }

    private fun isPlugged(context: Context): Boolean {
        val sticky = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        return (sticky?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
    }

    /** Kept on disk so a restart of the app during the same charge does not bring the screen back. */
    private fun prefs() = app?.getSharedPreferences("bunnyos_charging", Context.MODE_PRIVATE)
    private fun isDismissed() = prefs()?.getBoolean(DISMISSED, false) ?: false
    private fun pass(moment: Moment) = setDismissed(ChargingPolicy.stillLeft(isDismissed(), moment))
    private fun setDismissed(value: Boolean) {
        if (value != isDismissed()) prefs()?.edit()?.putBoolean(DISMISSED, value)?.apply()
    }
}
