package com.bunnyos.music

import android.content.Context
import android.content.Intent
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaRoute2Info
import android.media.MediaRouter2
import android.media.RouteDiscoveryPreference
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.util.concurrent.Executor

/**
 * Where audio can go. Used to decide whether a "Play on" picker is honest to show: it only
 * reports routes the system actually lists. Findings are in docs/design/music-casting.md.
 */
object MusicRoutes {
    private const val TAG = "bunnyOS.routes"
    /** Wear OS 5+ system media output switcher (constant from Horologist's OutputSwitcher). */
    const val OUTPUT_SWITCHER = "com.android.settings.panel.action.MEDIA_OUTPUT"
    const val OUTPUT_SWITCHER_PACKAGE = "com.android.settings.panel.extra.PACKAGE_NAME"

    /** The system output switcher, if this watch has one from a system app. */
    fun outputSwitcher(context: Context): Intent? {
        val intent = Intent(OUTPUT_SWITCHER).putExtra(OUTPUT_SWITCHER_PACKAGE, context.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val ok = context.packageManager.queryIntentActivities(intent, 0).any {
            val f = it.activityInfo.applicationInfo.flags
            f and (android.content.pm.ApplicationInfo.FLAG_SYSTEM or android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
        }
        return if (ok) intent else null
    }

    /** Output devices that can play music right now (built-in speaker, Bluetooth, ...). */
    fun outputs(context: Context): List<String> =
        context.getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .map { "${typeName(it.type)}:${it.productName}" }

    private fun typeName(t: Int) = when (t) {
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "speaker"
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "bt-a2dp"
        AudioDeviceInfo.TYPE_BLE_SPEAKER -> "ble-speaker"
        AudioDeviceInfo.TYPE_BLE_HEADSET -> "ble-headset"
        AudioDeviceInfo.TYPE_BLE_BROADCAST -> "ble-broadcast"
        AudioDeviceInfo.TYPE_REMOTE_SUBMIX -> "remote-submix"
        AudioDeviceInfo.TYPE_TELEPHONY -> "telephony"
        else -> "type$t"
    }

    /** Debug probe: log the switcher, audio outputs and MediaRouter2 routes after a short scan. */
    fun log(context: Context) {
        val app = context.applicationContext
        Log.i(TAG, "output switcher: ${outputSwitcher(app) != null}")
        Log.i(TAG, "audio outputs: ${outputs(app)}")
        val main = Handler(Looper.getMainLooper())
        val exec = Executor { main.post(it) }
        val router = MediaRouter2.getInstance(app)
        val cb = object : MediaRouter2.RouteCallback() {
            override fun onRoutesUpdated(routes: MutableList<MediaRoute2Info>) {
                Log.i(TAG, "routes updated: ${routes.map { "${it.name}|${it.features}" }}")
            }
        }
        val pref = RouteDiscoveryPreference.Builder(
            listOf(MediaRoute2Info.FEATURE_LIVE_AUDIO, MediaRoute2Info.FEATURE_REMOTE_PLAYBACK, "com.google.android.gms.cast.CATEGORY_CAST"), true
        ).build()
        router.registerRouteCallback(exec, cb, pref)
        main.postDelayed({
            Log.i(TAG, "routes after scan: ${router.routes.map { "${it.name}|${it.features}|system=${it.isSystemRoute}" }}")
            router.unregisterRouteCallback(cb)
        }, 6000)
    }
}
