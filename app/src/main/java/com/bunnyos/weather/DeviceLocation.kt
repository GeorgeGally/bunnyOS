package com.bunnyos.weather

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.roundToLong

/** A place, rounded to two decimals (about a kilometre) before it is stored or sent anywhere. */
data class Coordinates(val latitude: Double, val longitude: Double) {
    fun rounded() = Coordinates(round2(latitude), round2(longitude))

    override fun toString() = String.format(Locale.US, "%.2f,%.2f", latitude, longitude)

    private companion object {
        fun round2(v: Double) = (v * 100).roundToLong() / 100.0
    }
}

/**
 * Reads the watch's coarse location, only when the weather refreshes. Nothing is tracked or
 * kept beyond the last rounded coordinates.
 */
class DeviceLocation(context: Context) {
    private val context = context.applicationContext
    private val manager = this.context.getSystemService(LocationManager::class.java)

    fun allowed(): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun providers(): List<String> = buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(LocationManager.FUSED_PROVIDER)
        add(LocationManager.NETWORK_PROVIDER)
        add(LocationManager.GPS_PROVIDER)
        add(LocationManager.PASSIVE_PROVIDER)
    }.filter { runCatching { manager?.isProviderEnabled(it) == true }.getOrDefault(false) }

    /** A fresh fix if one comes within a few seconds, otherwise the newest last-known fix. */
    @SuppressLint("MissingPermission")
    suspend fun current(): Coordinates? {
        val lm = manager ?: return null
        if (!allowed()) return null
        val providers = providers()
        val fresh = providers.firstOrNull { it != LocationManager.PASSIVE_PROVIDER }?.let { provider ->
            withTimeoutOrNull(8_000) {
                suspendCancellableCoroutine<Location?> { cont ->
                    val cancel = CancellationSignal()
                    cont.invokeOnCancellation { cancel.cancel() }
                    runCatching {
                        lm.getCurrentLocation(provider, cancel, context.mainExecutor) { cont.resume(it) }
                    }.onFailure { cont.resume(null) }
                }
            }
        }
        val location = fresh ?: providers
            .mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }
        return location?.let { Coordinates(it.latitude, it.longitude).rounded() }
    }
}
