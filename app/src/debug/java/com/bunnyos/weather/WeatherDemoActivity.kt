package com.bunnyos.weather

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import java.time.LocalDate
import java.time.ZoneId

/**
 * Debug-only harness for screenshots. Examples:
 *   adb shell am start -n com.bunnyos/.weather.WeatherDemoActivity --es sky rain --ei temp 27
 *   adb shell am start -n com.bunnyos/.weather.WeatherDemoActivity --es sky live
 *   adb shell am start -n com.bunnyos/.weather.WeatherDemoActivity --es sky offline
 *   adb shell am start -n com.bunnyos/.weather.WeatherDemoActivity --es sky sun --ei page 1
 * Shows faked data only; the shipped screen is [WeatherModule] (live). Sky names: sun, moon, peek, peeknight, cloud, fog, drizzle, rain, snow, storm, offline, stale, loading, live.
 */
class WeatherDemoActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val sky = intent.getStringExtra("sky") ?: "sun"
        val temp = intent.getIntExtra("temp", 31)
        val page = intent.getIntExtra("page", 0)
        val now = System.currentTimeMillis()
        setContent {
            when (sky) {
                "live" -> WeatherModule()
                "offline" -> WeatherScreen(WeatherUiState(offline = true))
                "loading" -> WeatherScreen(WeatherUiState())
                else -> {
                    val (code, day) = CODES[sky] ?: (0 to true)
                    val forecast = OpenMeteo.parse(DemoForecast.json(code, day, temp))
                    val age = if (sky == "stale") 3 * 60 * 60 * 1000L else 60_000L
                    WeatherScreen(
                        WeatherUiState(forecast, now - age, offline = sky == "stale"),
                        nowMillis = now,
                        initialPage = page,
                    )
                }
            }
        }
    }

    private companion object {
        val CODES = mapOf(
            "sun" to (0 to true),
            "stale" to (0 to true),
            "moon" to (0 to false),
            "peek" to (2 to true),
            "peeknight" to (2 to false),
            "cloud" to (3 to true),
            "fog" to (45 to true),
            "drizzle" to (53 to true),
            "rain" to (63 to true),
            "snow" to (73 to true),
            "storm" to (95 to true),
        )
    }
}

/** A faked Open-Meteo response, so every character can be shown without the network. */
object DemoForecast {
    private val week = intArrayOf(63, 0, 95, 2, 3, 73)

    fun json(code: Int, isDay: Boolean, temp: Int, start: LocalDate = LocalDate.now(ZoneId.systemDefault())): String {
        val dates = (0 until 7).joinToString(",") { "\"${start.plusDays(it.toLong())}\"" }
        val codes = (listOf(code) + week.toList()).joinToString(",")
        val highs = (0 until 7).joinToString(",") { (temp + 2 - it % 3).toString() }
        val lows = (0 until 7).joinToString(",") { (temp - 5 - it % 2).toString() }
        return """
            {"latitude":1.29,"longitude":103.85,"timezone":"Asia/Singapore",
             "current":{"time":"${start}T14:00","temperature_2m":$temp.3,"weather_code":$code,"is_day":${if (isDay) 1 else 0}},
             "daily":{"time":[$dates],"weather_code":[$codes],
                      "temperature_2m_max":[$highs],"temperature_2m_min":[$lows],
                      "precipitation_probability_max":[80,10,90,20,30,40,50]}}
        """.trimIndent()
    }
}
