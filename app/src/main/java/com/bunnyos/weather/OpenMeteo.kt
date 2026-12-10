package com.bunnyos.weather

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToInt

/** Open-Meteo forecast API: no key, no account. */
object OpenMeteo {
    fun url(latitude: Double, longitude: Double): String =
        String.format(
            Locale.US,
            "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f" +
                "&current=temperature_2m,weather_code,is_day" +
                "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max" +
                "&timezone=auto&forecast_days=%d",
            latitude,
            longitude,
            WeatherConfig.FORECAST_DAYS,
        )

    /** Parses an Open-Meteo response. Throws [IllegalArgumentException] when it is unusable. */
    fun parse(json: String): Forecast = try {
        parseOrThrow(json)
    } catch (e: IllegalArgumentException) {
        throw e
    } catch (e: RuntimeException) {
        throw IllegalArgumentException("Unusable forecast", e)
    }

    private fun parseOrThrow(json: String): Forecast {
        val root = runCatching { JsonParser.parseString(json).asJsonObject }
            .getOrElse { throw IllegalArgumentException("Not a JSON object", it) }
        val current = root.obj("current")
        val daily = root.obj("daily")

        val dates = daily.array("time").map { LocalDate.parse(it.asString) }
        val codes = daily.array("weather_code").map { it.asInt }
        val highs = daily.array("temperature_2m_max").map { it.asDouble.roundToInt() }
        val lows = daily.array("temperature_2m_min").map { it.asDouble.roundToInt() }
        val rain = daily.optArray("precipitation_probability_max")
            ?.map { if (it.isJsonNull) null else it.asDouble.roundToInt() }
        require(dates.isNotEmpty()) { "No days" }
        require(codes.size == dates.size && highs.size == dates.size && lows.size == dates.size) {
            "Daily arrays differ in length"
        }

        return Forecast(
            temperature = current.number("temperature_2m").roundToInt(),
            code = current.number("weather_code").toInt(),
            isDay = current.number("is_day").toInt() == 1,
            localDate = current.get("time")?.takeIf { it.isJsonPrimitive }?.asString
                ?.let { runCatching { LocalDate.parse(it.substringBefore('T')) }.getOrNull() },
            days = dates.indices.map { i ->
                DayForecast(dates[i], codes[i], highs[i], lows[i], rain?.getOrNull(i))
            },
        )
    }

    private fun JsonObject.obj(key: String): JsonObject =
        get(key)?.takeIf { it.isJsonObject }?.asJsonObject ?: throw IllegalArgumentException("Missing $key")

    private fun JsonObject.array(key: String): JsonArray =
        optArray(key) ?: throw IllegalArgumentException("Missing $key")

    private fun JsonObject.optArray(key: String): JsonArray? =
        get(key)?.takeIf { it.isJsonArray }?.asJsonArray

    private fun JsonObject.number(key: String): Double =
        get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asDouble
            ?: throw IllegalArgumentException("Missing $key")
}
