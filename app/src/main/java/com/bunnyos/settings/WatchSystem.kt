package com.bunnyos.settings

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Bundle
import android.provider.Settings
import android.util.Log

/**
 * The watch's own settings, changed without its Settings app. Two things are given once from a computer
 * (tools/setup-watch.sh): the right to write settings, and the bunnyOS helper, a screenless app that holds the radio switches Android keeps from newer apps.
 */
internal object WatchSystem {
    private const val TAG = "bunnyOS.settings"
    private val helper = Uri.parse("content://com.bunnyos.helper")

    fun hasHelper(context: Context) = context.packageManager.resolveContentProvider("com.bunnyos.helper", 0) != null

    /** Call off the main thread: the helper may have to start. A password passes through [extras] and is never kept or logged. */
    private fun ask(context: Context, method: String, arg: String? = null, extras: Bundle? = null): Bundle? =
        runCatching { context.contentResolver.call(helper, method, arg, extras) }
            .onFailure { Log.w(TAG, "helper $method: ${it.javaClass.simpleName}") }.getOrNull()

    private fun did(answer: Bundle?) = answer?.getBoolean("ok") == true

    fun radios(context: Context) = Radios(
        wifi = context.getSystemService(WifiManager::class.java)?.isWifiEnabled == true,
        bluetooth = context.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true,
    )

    /** Android's own question before an app without the helper may switch Bluetooth. */
    fun bluetoothPrompt(on: Boolean) = Intent(if (on) BluetoothAdapter.ACTION_REQUEST_ENABLE else "android.bluetooth.adapter.action.REQUEST_DISABLE")
    fun locationPage() = Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)

    /** False when the watch would not do all of it. */
    fun apply(context: Context, plan: RadioPlan): Boolean {
        // airplane mode takes Bluetooth down with it, and only the helper can put that back
        if (!hasHelper(context)) return false
        var ok = true
        plan.airplane?.let { on ->
            val was = Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1
            if (was != on) {
                ok = runCatching { Settings.Global.putInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, if (on) 1 else 0) }.getOrDefault(false)
                // the radios follow the setting a moment later; what is asked next has to come after that
                if (ok) Thread.sleep(SETTLE_MS)
            }
        }
        if (!ok) return false
        plan.wifi?.let { ok = did(ask(context, "wifi", if (it) "on" else "off")) && ok }
        plan.bluetooth?.let { ok = did(ask(context, "bluetooth", if (it) "on" else "off")) && ok }
        return ok
    }

    fun savedNetworks(context: Context): Set<String> = ask(context, "saved")?.getStringArrayList("names").orEmpty().toSet()

    /** [JOINING] when the watch has started to join, or why not: "range", "locked" (saved by the watch's set-up), or nothing said. */
    fun join(context: Context, name: String, security: Security, password: String?): String? {
        val answer = ask(context, "join", name, Bundle().apply { putString("security", security.key); password?.let { putString("password", it) } })
        return if (did(answer)) JOINING else answer?.getString("why")
    }

    /** Why the watch is not joining [name]: "password", "range", or null while it has nothing to say. */
    fun why(context: Context, name: String): String? = ask(context, "why", name)?.getString("why")
    const val JOINING = "joining"

    fun forget(context: Context, name: String) = did(ask(context, "forget", name))

    fun brightness(context: Context) = Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 110)
    /** Refused without the one-time setup. */
    fun setBrightness(context: Context, value: Int) = write {
        Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, 0) &&
            Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, value)
    }
    /** True when location is on afterwards. Needs the one-time setup. */
    @Suppress("DEPRECATION")
    fun setLocation(context: Context, on: Boolean) = write {
        Settings.Secure.putInt(context.contentResolver, Settings.Secure.LOCATION_MODE, if (on) Settings.Secure.LOCATION_MODE_HIGH_ACCURACY else Settings.Secure.LOCATION_MODE_OFF)
    }

    /**
     * Wear puts the screen to sleep as soon as its sensors decide the watch is no longer being looked at ("ungaze"),
     * which on a child's moving wrist was a second or two after the last touch, long before the screen timeout. With it
     * off, the screen sleeps after the timeout; tilting the wrist still wakes it.
     */
    fun keepOnUntilTimeout(context: Context) {
        if (Settings.Global.getInt(context.contentResolver, UNGAZE_SLEEP, 1) != 0) write { Settings.Global.putInt(context.contentResolver, UNGAZE_SLEEP, 0) }
    }

    private const val UNGAZE_SLEEP = "ungaze_sleep_enabled"

    private fun write(change: () -> Boolean) = runCatching(change).onFailure { Log.w(TAG, "setting refused: ${it.javaClass.simpleName}") }.getOrDefault(false)

    private const val SETTLE_MS = 1500L
}
