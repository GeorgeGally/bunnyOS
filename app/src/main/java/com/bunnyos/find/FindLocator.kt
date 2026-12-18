package com.bunnyos.find

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.location.LocationRequest
import android.os.Build
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/** A platform location with the time it was really taken: a remembered one keeps its age. */
internal fun Location.toFindFix(): FindFix {
    val age = (SystemClock.elapsedRealtimeNanos() - elapsedRealtimeNanos) / 1_000_000
    return FindFix(latitude, longitude, if (hasAccuracy()) accuracy else 500f, System.currentTimeMillis() - age.coerceAtLeast(0))
}

/**
 * One position fix, for a parent's Locate or for tracking, then nothing: high accuracy, at most [search] ms, less once one is within [good] metres. Answers once, on the main
 * thread, with a new fix, or with the reason there is none (and the last known position, if the watch has one).
 * With the screen off this only works from a foreground service of type location in an app that may use location all the time.
 */
internal class FindLocator(
    private val context: Context,
    private val search: Long = FindLogic.FIX_MS,
    private val good: Float = 25f,
    private val done: (FindFix?, FindLogic.Miss?) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private val cancel = CancellationSignal()
    private var answered = false

    @SuppressLint("MissingPermission")
    fun start() {
        val manager = context.getSystemService(LocationManager::class.java)
        if (manager == null || !on(context)) return answer(null, FindLogic.Miss.OFF)
        if (!granted(context)) return answer(null, FindLogic.Miss.PERMISSION)
        val providers = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(LocationManager.FUSED_PROVIDER)
            add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
        }.filter { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }
        if (providers.isEmpty()) return answer(null, FindLogic.Miss.OFF)
        val pick = FindLogic.OneFix(providers.size, good)
        fun end() {
            val fix = pick.best
            if (fix != null) answer(fix, null)
            else answer(providers.mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.elapsedRealtimeNanos }?.toFindFix(), FindLogic.Miss.NO_FIX)
        }
        main.postDelayed({ end() }, search)
        for (p in providers) {
            val take = { l: Location? -> if (!answered && pick.offer(l?.toFindFix())) end() }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                    manager.getCurrentLocation(p, LocationRequest.Builder(0L).setQuality(LocationRequest.QUALITY_HIGH_ACCURACY).setDurationMillis(search).build(), cancel, context.mainExecutor) { take(it) }
                else manager.getCurrentLocation(p, cancel, context.mainExecutor) { take(it) }
            }.onFailure { main.post { take(null) } }
        }
    }

    /** Stops without an answer. */
    fun stop() { answered = true; main.removeCallbacksAndMessages(null); cancel.cancel() }

    private fun answer(fix: FindFix?, miss: FindLogic.Miss?) {
        if (answered) return
        stop(); done(fix, miss)
    }

    companion object {
        fun on(context: Context): Boolean = context.getSystemService(LocationManager::class.java)?.isLocationEnabled == true
        fun granted(context: Context): Boolean =
            context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }
}
