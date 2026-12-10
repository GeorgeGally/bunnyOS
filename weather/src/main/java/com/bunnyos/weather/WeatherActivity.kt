package com.bunnyos.weather

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class WeatherActivity : ComponentActivity() {
    private val handler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private var snapshot by mutableStateOf<WeatherSnapshot?>(null)
    private var updatedAt by mutableStateOf(0L)
    private var message by mutableStateOf("")
    private var loading by mutableStateOf(true)
    private val refreshInterval = 30 * 60 * 1000L
    private val refreshTick = object : Runnable {
        override fun run() {
            refresh()
            handler.postDelayed(this, refreshInterval)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val preferences = getPreferences(MODE_PRIVATE)
        preferences.getString("weather", null)?.let { cached ->
            runCatching { WeatherParser.parse(cached) }.onSuccess {
                snapshot = it
                updatedAt = preferences.getLong("updated_at", 0L)
                loading = false
            }
        }
        setContent {
            WeatherScreen(
                snapshot = snapshot,
                updatedAt = updatedAt,
                message = message,
                loading = loading
            )
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
        handler.removeCallbacks(refreshTick)
        handler.postDelayed(refreshTick, refreshInterval)
    }

    override fun onPause() {
        handler.removeCallbacks(refreshTick)
        super.onPause()
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }

    private fun refresh() {
        if (WeatherLocation.latitude !in -90.0..90.0 || WeatherLocation.longitude !in -180.0..180.0) {
            message = "Set home coordinates"
            loading = false
            return
        }
        executor.execute {
            runCatching { fetchForecast() }
                .onSuccess { raw ->
                    runCatching { WeatherParser.parse(raw) }
                        .onSuccess { forecast ->
                            val now = System.currentTimeMillis()
                            getPreferences(MODE_PRIVATE).edit()
                                .putString("weather", raw)
                                .putLong("updated_at", now)
                                .apply()
                            handler.post {
                                snapshot = forecast
                                updatedAt = now
                                message = ""
                                loading = false
                            }
                        }
                        .onFailure { showOffline() }
                }
                .onFailure { showOffline() }
        }
    }

    private fun fetchForecast(): String {
        val url = URL(
            "https://api.open-meteo.com/v1/forecast" +
                "?latitude=${WeatherLocation.latitude}&longitude=${WeatherLocation.longitude}" +
                "&current=temperature_2m,weather_code,is_day" +
                "&hourly=temperature_2m,weather_code,is_day&forecast_hours=6&timezone=auto"
        )
        val connection = url.openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000
        return try {
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun showOffline() {
        handler.post {
            message = if (snapshot == null) "No forecast · check Wi-Fi" else "Offline · showing saved weather"
            loading = false
        }
    }
}

@androidx.compose.runtime.Composable
private fun WeatherScreen(
    snapshot: WeatherSnapshot?,
    updatedAt: Long,
    message: String,
    loading: Boolean
) {
    val cream = Color(0xFFF2EBDD)
    val muted = Color(0xFFA9B4B0)
    val orange = Color(0xFFFF784F)
    Column(
        Modifier.fillMaxSize().background(Color(0xFF151B1C)).padding(horizontal = 22.dp, vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        if (snapshot != null) {
            PixelWeatherIcon(snapshot.weatherCode, snapshot.isDay, Modifier.size(34.dp))
            BasicText(
                "${snapshot.temperatureCelsius}°",
                Modifier.padding(top = 1.dp),
                TextStyle(color = cream, fontSize = 43.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            )
            BasicText(
                snapshot.description,
                Modifier.padding(top = 0.dp),
                TextStyle(color = muted, fontSize = 12.sp, textAlign = TextAlign.Center)
            )
            Row(
                Modifier.padding(top = 13.dp).fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                snapshot.hours.take(4).forEach { hour ->
                    Column(
                        Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        BasicText(hour.time, style = TextStyle(color = muted, fontSize = 10.sp))
                        PixelWeatherIcon(hour.weatherCode, hour.isDay, Modifier.padding(top = 3.dp).size(19.dp))
                        BasicText(
                            "${hour.temperatureCelsius}°",
                            Modifier.padding(top = 3.dp),
                            TextStyle(color = cream, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        )
                    }
                }
            }
            if (updatedAt > 0L) {
                BasicText(
                    "Open-Meteo · Updated ${SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(updatedAt))}",
                    Modifier.padding(top = 6.dp),
                    TextStyle(color = muted.copy(alpha = 0.75f), fontSize = 8.sp)
                )
            }
            if (message.isNotEmpty()) {
                BasicText(message, Modifier.padding(top = 3.dp), TextStyle(color = orange, fontSize = 9.sp, textAlign = TextAlign.Center))
            }
        } else {
            PixelWeatherIcon(3, true, Modifier.size(42.dp))
            BasicText(
                if (loading) "Finding the sky" else message.ifEmpty { "No forecast yet" },
                Modifier.padding(top = 14.dp),
                TextStyle(color = if (message.isNotEmpty()) orange else cream, fontSize = 12.sp, textAlign = TextAlign.Center)
            )
        }
    }
}

@androidx.compose.runtime.Composable
private fun PixelWeatherIcon(code: Int, isDay: Boolean, modifier: Modifier = Modifier) {
    val pattern = when {
        code in 0..1 && !isDay -> listOf("....MMMM....", "..MMMMMMM...", ".MMMMMMMMM..", ".MMMMMMMMM..", "MMMMMMMMMm..", "MMMMMMMMmm..", "MMMMMMMMmm..", "MMMMMMMMMm..", ".MMMMMMMMM..", ".MMMMMMMMM..", "..MMMMMMM...", "....MMMM....")
        code in 0..1 -> listOf("....SS......", "............", "SS........SS", "...SSSSSS...", "..SSSSSSSS..", "..SSSSSSSS..", "..SSSSSSSS..", "...SSSSSS...", "SS........SS", "............", "....SS......", "....SS......")
        code in 51..67 || code in 80..82 -> listOf("............", "....CCCC....", "...CCCCCC...", "..CCCCCCCC..", ".CCCCCCCCCC.", "CCCCCCCCCCCC", "CCCCCCCCCCCC", "............", "..B....B....", "...B....B...", "............", "............")
        code in 71..77 || code in 85..86 -> listOf("............", "....CCCC....", "...CCCCCC...", "..CCCCCCCC..", ".CCCCCCCCCC.", "CCCCCCCCCCCC", "CCCCCCCCCCCC", "............", "..W...W.....", "...W.W......", "..W...W.....", "............")
        code in 95..99 -> listOf("............", "....CCCC....", "...CCCCCC...", "..CCCCCCCC..", ".CCCCCCCCCC.", "CCCCCCCCCCCC", "CCCCCCCCCCCC", "......L.....", ".....LL.....", "....LL......", ".....L......", "............")
        code in 2..3 || code in 45..48 -> listOf("............", "....CCCC....", "...CCCCCC...", "..CCCCCCCC..", ".CCCCCCCCCC.", "CCCCCCCCCCCC", "CCCCCCCCCCCC", "............", "............", "............", "............", "............")
        else -> listOf("...S..S.....", "...S..S.....", "....SS......", "SS..SS..SSSS", "S.SSSSSSSS.S", "SSSSSSSSSSSS", "SSSSSSSSSSSS", "SSSSSSSSSSSS", ".SSSSSSSSSS.", "..SSSSSSSS..", "............", "............")
    }
    val colors = mapOf(
        'S' to Color(0xFFFF784F),
        'C' to Color(0xFFBBC9C5),
        'B' to Color(0xFF8EC8D8),
        'W' to Color(0xFFF2EBDD),
        'L' to Color(0xFFFF784F),
        'M' to Color(0xFFF2EBDD),
        'm' to Color(0xFF151B1C)
    )
    Canvas(modifier) {
        val cell = size.minDimension / 12f
        pattern.forEachIndexed { y, row ->
            row.forEachIndexed { x, pixel ->
                colors[pixel]?.let { color ->
                    drawRect(color, Offset(x * cell, y * cell), Size(cell, cell))
                }
            }
        }
    }
}
