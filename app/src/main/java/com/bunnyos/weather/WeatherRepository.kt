package com.bunnyos.weather

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/** What the weather screen shows. [forecast] is null when nothing has ever been fetched. */
data class WeatherUiState(
    val forecast: Forecast? = null,
    val updatedAt: Long? = null,
    val offline: Boolean = false,
    /** True when no location is known at all, so there is nothing to ask the weather about. */
    val needsLocation: Boolean = false,
)

/**
 * Fetches the forecast from Open-Meteo for where the watch is and keeps the last good response,
 * with its fetch time, in private app storage. Only rounded coordinates are sent; nothing
 * about the child.
 *
 * Location order: a fresh or last-known fix from the watch, then the last coordinates that
 * worked, then the parent-set [WeatherConfig.PARENT_LOCATION]. With none of those the state
 * asks for location.
 */
class WeatherRepository(
    context: Context,
    private val locate: suspend () -> Coordinates? = DeviceLocation(context)::current,
    private val fetch: suspend (String) -> String = ::httpGet,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val prefs = context.applicationContext.getSharedPreferences("bunnyos_weather", Context.MODE_PRIVATE)

    fun cached(): WeatherUiState {
        val json = prefs.getString(KEY_JSON, null) ?: return WeatherUiState()
        val forecast = runCatching { OpenMeteo.parse(json) }.getOrNull() ?: return WeatherUiState()
        return WeatherUiState(forecast, prefs.getLong(KEY_AT, 0L))
    }

    fun needsRefresh(state: WeatherUiState): Boolean =
        state.updatedAt == null || clock() - state.updatedAt >= WeatherConfig.REFRESH_AFTER_MS

    private fun savedPlace(): Coordinates? {
        if (!prefs.contains(KEY_LAT)) return null
        return Coordinates(prefs.getFloat(KEY_LAT, 0f).toDouble(), prefs.getFloat(KEY_LON, 0f).toDouble())
    }

    /** Fetches a fresh forecast; on failure returns the cache marked offline. */
    suspend fun refresh(): WeatherUiState {
        val here = runCatching { locate() }.getOrNull()?.rounded()
        if (here != null) prefs.edit().putFloat(KEY_LAT, here.latitude.toFloat()).putFloat(KEY_LON, here.longitude.toFloat()).apply()
        val place = here ?: savedPlace() ?: WeatherConfig.PARENT_LOCATION?.rounded()
            ?: return cached().let { it.copy(needsLocation = it.forecast == null) }
        val url = OpenMeteo.url(place.latitude, place.longitude)
        android.util.Log.i("bunnyos-weather", "GET $url")
        val json = runCatching { fetch(url) }.getOrNull()
        val forecast = json?.let { runCatching { OpenMeteo.parse(it) }.getOrNull() }
        if (json == null || forecast == null) return cached().copy(offline = true)
        val now = clock()
        prefs.edit().putString(KEY_JSON, json).putLong(KEY_AT, now).apply()
        return WeatherUiState(forecast, now)
    }

    private companion object {
        const val KEY_JSON = "forecast_json"
        const val KEY_AT = "forecast_at"
        const val KEY_LAT = "place_lat"
        const val KEY_LON = "place_lon"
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
