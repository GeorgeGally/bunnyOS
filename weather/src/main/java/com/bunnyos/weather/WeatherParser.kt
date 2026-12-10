package com.bunnyos.weather

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlin.math.roundToInt

data class ForecastHour(val time: String, val temperatureCelsius: Int, val weatherCode: Int, val isDay: Boolean)

data class WeatherSnapshot(
    val temperatureCelsius: Int,
    val weatherCode: Int,
    val isDay: Boolean,
    val hours: List<ForecastHour>
) {
    val description get() = WeatherParser.description(weatherCode, isDay)
}

object WeatherParser {
    fun parse(json: String): WeatherSnapshot {
        val root = JsonParser.parseString(json).asJsonObject
        val current = root.requiredObject("current")
        val hourly = root.requiredObject("hourly")
        val currentTime = current.requiredString("time")
        val temperature = current.requiredNumber("temperature_2m").roundToInt()
        val code = current.requiredNumber("weather_code").toInt()
        val isDay = current.requiredNumber("is_day").toInt() == 1
        val times = hourly.requiredArray("time").map { it.asString }
        val temperatures = hourly.requiredArray("temperature_2m").map { it.asDouble.roundToInt() }
        val codes = hourly.requiredArray("weather_code").map { it.asInt }
        val dayFlags = hourly.requiredArray("is_day").map { it.asInt == 1 }
        require(times.isNotEmpty() && times.size == temperatures.size && times.size == codes.size && times.size == dayFlags.size)
        val currentIndex = times.indexOf(currentTime).takeIf { it >= 0 }
            ?: times.indexOfFirst { it >= currentTime }.takeIf { it >= 0 }
            ?: 0
        return WeatherSnapshot(
            temperatureCelsius = temperature,
            weatherCode = code,
            isDay = isDay,
            hours = (currentIndex + 1 until minOf(currentIndex + 5, times.size)).map { index ->
                ForecastHour(times[index].substringAfter('T').take(2), temperatures[index], codes[index], dayFlags[index])
            }
        )
    }

    fun description(code: Int, isDay: Boolean): String = when (code) {
        0 -> if (isDay) "Clear skies" else "Clear night"
        1 -> if (isDay) "Mostly sunny" else "Mostly clear"
        2 -> "Clouds and sun"
        3 -> "Cloudy skies"
        45, 48 -> "Misty out"
        in 51..67, in 80..82 -> "Rain nearby"
        in 71..77, in 85..86 -> "Snow falling"
        in 95..99 -> "Stormy skies"
        else -> "Weather nearby"
    }

    private fun JsonObject.requiredObject(key: String): JsonObject {
        val value = get(key)
        require(value != null && value.isJsonObject)
        return value.asJsonObject
    }

    private fun JsonObject.requiredArray(key: String) =
        get(key)?.takeIf { it.isJsonArray }?.asJsonArray ?: throw IllegalArgumentException("Missing $key")

    private fun JsonObject.requiredString(key: String) =
        get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
            ?: throw IllegalArgumentException("Missing $key")

    private fun JsonObject.requiredNumber(key: String) =
        get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asDouble
            ?: throw IllegalArgumentException("Missing $key")
}
