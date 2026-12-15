package com.bunnyos.weather

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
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

/** What the watch could say about where it is. */
sealed interface Fix {
    data class Found(val place: Coordinates) : Fix
    /** Nobody has allowed location for bunnyOS yet. */
    data object NoPermission : Fix
    /** Location is switched off on the watch. */
    data object LocationOff : Fix
    /** Location is allowed and on, but no provider produced a fix in time. */
    data object NoFix : Fix
}

/**
 * Reads the watch's coarse location, only when the weather refreshes. Nothing is tracked or
 * kept beyond the last rounded coordinates.
 *
 * Every enabled provider (fused, GPS, network) is asked for a fresh fix at the same time and
 * the first answer wins; an emulator or a cold watch often has no last-known fix until
 * something asks. Only then does it fall back to the newest last-known fix. A watch's own GPS
 * can take a minute or more to get its first fix, so it waits that long before giving up.
 */
class DeviceLocation(context: Context, private val timeoutMs: Long = 60_000) {
    private val context = context.applicationContext
    private val manager = this.context.getSystemService(LocationManager::class.java)

    fun allowed(): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun enabled(provider: String) = runCatching { manager?.isProviderEnabled(provider) == true }.getOrDefault(false)

    private fun activeProviders(): List<String> = buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(LocationManager.FUSED_PROVIDER)
        add(LocationManager.GPS_PROVIDER)
        add(LocationManager.NETWORK_PROVIDER)
    }.filter(::enabled)

    @SuppressLint("MissingPermission")
    private suspend fun fresh(lm: LocationManager, provider: String): Location? =
        suspendCancellableCoroutine { cont ->
            val cancel = CancellationSignal()
            cont.invokeOnCancellation { cancel.cancel() }
            runCatching {
                lm.getCurrentLocation(provider, cancel, context.mainExecutor) { if (cont.isActive) cont.resume(it) }
            }.onFailure { if (cont.isActive) cont.resume(null) }
        }

    @SuppressLint("MissingPermission")
    suspend fun locate(): Fix {
        val lm = manager ?: return Fix.NoFix
        if (!allowed()) return Fix.NoPermission
        if (!lm.isLocationEnabled) return Fix.LocationOff
        val providers = activeProviders()
        if (providers.isEmpty()) return Fix.LocationOff
        val first = withTimeoutOrNull(timeoutMs) {
            coroutineScope {
                val winner = CompletableDeferred<Location?>()
                val asks = providers.map { provider -> launch { fresh(lm, provider)?.let { winner.complete(it) } } }
                launch {
                    asks.joinAll()
                    winner.complete(null)
                }
                winner.await().also { coroutineContext.cancelChildren() }
            }
        }
        val location = first ?: (providers + LocationManager.PASSIVE_PROVIDER)
            .mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }
        return location?.let { Fix.Found(Coordinates(it.latitude, it.longitude).rounded()) } ?: Fix.NoFix
    }
}
