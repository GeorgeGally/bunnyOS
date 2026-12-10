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
)

/**
 * Fetches the forecast from Open-Meteo and keeps the last good response, with its fetch
 * time, in private app storage. Nothing about the child or the device is sent.
 */
class WeatherRepository(
    context: Context,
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

    /** Fetches a fresh forecast; on failure returns the cache marked offline. */
    suspend fun refresh(): WeatherUiState {
        val json = runCatching { fetch(OpenMeteo.url()) }.getOrNull()
        val forecast = json?.let { runCatching { OpenMeteo.parse(it) }.getOrNull() }
        if (json == null || forecast == null) return cached().copy(offline = true)
        val now = clock()
        prefs.edit().putString(KEY_JSON, json).putLong(KEY_AT, now).apply()
        return WeatherUiState(forecast, now)
    }

    private companion object {
        const val KEY_JSON = "forecast_json"
        const val KEY_AT = "forecast_at"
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
