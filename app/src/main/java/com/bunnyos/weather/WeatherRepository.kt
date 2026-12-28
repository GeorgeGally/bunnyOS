package com.bunnyos.weather

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** What the weather screen shows. [forecast] is null when nothing has ever been fetched. */
data class WeatherUiState(
    val forecast: Forecast? = null,
    val updatedAt: Long? = null,
    val offline: Boolean = false,
    /** Why there is no place to ask about, when that is the case. */
    val where: Where = Where.KNOWN,
    /** The picked town, when the weather is pinned to one. */
    val town: Town? = null,
) {
    /** The date it is now where the forecast is for, which an older forecast does not say itself; [here] is the watch's own date. */
    fun today(here: LocalDate, zone: ZoneId): LocalDate {
        val then = forecast?.localDate ?: return here
        val fetched = updatedAt?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() } ?: return then
        return then.plusDays(ChronoUnit.DAYS.between(fetched, here))
    }
}

/** How the weather knows where it is. Everything but [KNOWN] means no place is available. */
enum class Where { KNOWN, SEARCHING, NO_PERMISSION, LOCATION_OFF, NO_FIX }

/**
 * Where to ask the weather about: a picked town, else the watch's fix, else the last place that
 * worked, else the parent-set place. Rounded to about a kilometre.
 */
internal fun choosePlace(town: Town?, fix: Fix, saved: Coordinates?, parent: Coordinates?): Coordinates? =
    (town?.place ?: (fix as? Fix.Found)?.place ?: saved ?: parent)?.rounded()

fun Fix.toWhere(): Where = when (this) {
    is Fix.Found -> Where.KNOWN
    Fix.NoPermission -> Where.NO_PERMISSION
    Fix.LocationOff -> Where.LOCATION_OFF
    Fix.NoFix -> Where.NO_FIX
}

/**
 * Fetches the forecast from Open-Meteo for where the watch is and keeps the last good response,
 * with its fetch time, in private app storage. Only rounded coordinates are sent; nothing
 * about the child.
 *
 * Location order: a town picked on the page (the watch's location is then not read at all),
 * a fresh or last-known fix from the watch, the last coordinates that worked, then the
 * parent-set [WeatherConfig.PARENT_LOCATION]. With none of those the state says why.
 */
private val NO_FIX_RETRY_MS = longArrayOf(60_000L, 300_000L, 1_800_000L)
private val FAILED_RETRY_MS = longArrayOf(60_000L, 120_000L, 300_000L, 600_000L, WeatherConfig.REFRESH_AFTER_MS)

/**
 * How long to wait before the next try, after [misses] tries in a row that did not bring a fresh forecast. With no
 * fix yet (a cold GPS can be slow) it looks again after 1, 5, then 30 minutes; with no forecast, or offline, after
 * 1, 2, 5, 10, then 30 minutes; with a fresh forecast, after [WeatherConfig.REFRESH_AFTER_MS].
 */
internal fun retryAfter(state: WeatherUiState, misses: Int): Long = when {
    state.where == Where.NO_FIX -> NO_FIX_RETRY_MS[minOf(misses, NO_FIX_RETRY_MS.lastIndex)]
    state.offline || state.forecast == null -> FAILED_RETRY_MS[minOf(misses, FAILED_RETRY_MS.lastIndex)]
    else -> WeatherConfig.REFRESH_AFTER_MS
}

class WeatherRepository(
    context: Context,
    private val locate: suspend () -> Fix = DeviceLocation(context)::locate,
    private val fetch: suspend (String) -> String = ::httpGet,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val prefs = context.applicationContext.getSharedPreferences("bunnyos_weather", Context.MODE_PRIVATE)

    fun cached(): WeatherUiState {
        val town = town()
        val json = prefs.getString(KEY_JSON, null) ?: return WeatherUiState(town = town)
        val forecast = runCatching { OpenMeteo.parse(json) }.getOrNull() ?: return WeatherUiState(town = town)
        return WeatherUiState(forecast, prefs.getLong(KEY_AT, 0L), town = town)
    }

    fun town(): Town? = prefs.getString(KEY_TOWN, null)?.let { id -> WeatherConfig.TOWNS.firstOrNull { it.id == id } }

    /** Pins the weather to [town], or back to the watch's own location when null. Kept across restarts. */
    fun pickTown(town: Town?) {
        prefs.edit().apply { if (town == null) remove(KEY_TOWN) else putString(KEY_TOWN, town.id) }
            .remove(KEY_JSON).remove(KEY_AT).apply()
    }

    fun needsRefresh(state: WeatherUiState): Boolean =
        state.updatedAt == null || clock() - state.updatedAt >= WeatherConfig.REFRESH_AFTER_MS

    private fun savedPlace(): Coordinates? {
        if (!prefs.contains(KEY_LAT)) return null
        return Coordinates(prefs.getFloat(KEY_LAT, 0f).toDouble(), prefs.getFloat(KEY_LON, 0f).toDouble())
    }

    /** Fetches a fresh forecast; on failure returns the cache marked offline. */
    suspend fun refresh(): WeatherUiState {
        val town = town()
        val fix = if (town != null) Fix.Found(town.place) else runCatching { locate() }.getOrDefault(Fix.NoFix)
        val here = (fix as? Fix.Found)?.place?.rounded()
        if (here != null && town == null) prefs.edit().putFloat(KEY_LAT, here.latitude.toFloat()).putFloat(KEY_LON, here.longitude.toFloat()).apply()
        val place = choosePlace(town, fix, savedPlace(), WeatherConfig.PARENT_LOCATION)
            ?: return cached().copy(where = fix.toWhere())
        val url = OpenMeteo.url(place.latitude, place.longitude)
        android.util.Log.i("bunnyos-weather", "GET $url")
        val json = runCatching { fetch(url) }.getOrNull()
        val forecast = json?.let { runCatching { OpenMeteo.parse(it) }.getOrNull() }
        if (json == null || forecast == null) return cached().copy(offline = true)
        val now = clock()
        prefs.edit().putString(KEY_JSON, json).putLong(KEY_AT, now).apply()
        return WeatherUiState(forecast, now, town = town)
    }

    /**
     * Gets a newer forecast when the last one is due, waiting [WeatherConfig.ASK_WAIT_MS] at most: a slow fetch or
     * fix goes on in [scope] and is there for the next time.
     */
    suspend fun freshen(scope: CoroutineScope) {
        if (!needsRefresh(cached())) return
        val fetching = scope.async { runCatching { refresh() } }
        withTimeoutOrNull(WeatherConfig.ASK_WAIT_MS) { fetching.await() }
    }

    private companion object {
        const val KEY_JSON = "forecast_json"
        const val KEY_AT = "forecast_at"
        const val KEY_LAT = "place_lat"
        const val KEY_LON = "place_lon"
        const val KEY_TOWN = "town"
    }
}

private suspend fun httpGet(url: String): String = withContext(Dispatchers.IO) {
    val connection = URL(url).openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000
        connection.setRequestProperty("Accept", "application/json")
        check(connection.responseCode == 200) { "HTTP ${connection.responseCode}" }
        connection.inputStream.bufferedReader().use { it.readText() }
    } finally {
        connection.disconnect()
    }
}
