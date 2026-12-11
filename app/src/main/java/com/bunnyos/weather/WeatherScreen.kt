package com.bunnyos.weather

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs

/**
 * The weather module: today as one big clay character on the compass-family dial; swipe up
 * (or turn the crown) for the next days. Fetches live Open-Meteo data for where the watch is,
 * refreshing at most every 30 minutes, and keeps the last good forecast for offline use.
 * Asks for coarse location once; if it is refused, the "Where am I?" page asks again on tap.
 */
@Composable
fun WeatherModule(modifier: Modifier = Modifier, active: Boolean = true) {
    val context = LocalContext.current
    val repository = remember { WeatherRepository(context) }
    val location = remember { DeviceLocation(context) }
    val prefs = remember { context.getSharedPreferences("bunnyos_weather", android.content.Context.MODE_PRIVATE) }
    var state by remember { mutableStateOf(repository.cached()) }
    var attempt by remember { mutableIntStateOf(0) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { attempt++ }
    // only once the page is really on screen: the pager composes its neighbours ahead of time
    LaunchedEffect(active) {
        if (active && !location.allowed() && !prefs.getBoolean("asked_location", false)) {
            prefs.edit().putBoolean("asked_location", true).apply()
            ask.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
    }
    LaunchedEffect(repository, attempt) {
        while (true) {
            if (attempt > 0 || state.offline || state.needsLocation || repository.needsRefresh(state)) state = repository.refresh()
            delay(WeatherConfig.REFRESH_AFTER_MS)
        }
    }
    WeatherScreen(state, modifier, onAskLocation = { ask.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }, active = active)
}

/** Seconds since the screen appeared, advanced every frame while it is visible. */
@Composable
private fun rememberClock(): State<Float> = produceState(0f) {
    val start = withFrameNanos { it }
    while (true) withFrameNanos { value = (it - start) / 1e9f }
}

/** Where the weather's day stack is, for the shared edge indicator. */
object WeatherNav {
    var count by mutableIntStateOf(1)
        internal set
    var index by mutableIntStateOf(0)
        internal set
}

/** A long run of virtual pages for the looping day stack; divisible by every count up to 10. */
private const val LOOP_PAGES = 100_800

/** Stateless weather screen; [state] comes from [WeatherRepository] or a test fixture. */
@Composable
fun WeatherScreen(
    state: WeatherUiState,
    modifier: Modifier = Modifier,
    nowMillis: Long = System.currentTimeMillis(),
    zone: ZoneId = ZoneId.systemDefault(),
    initialPage: Int = 0,
    onAskLocation: () -> Unit = {},
    /** Visible page: only then does it take crown focus, which would scroll the app pager to it. */
    active: Boolean = true,
) {
    val forecast = state.forecast
    // Use the date where the forecast is for; the watch's clock may be in another time zone.
    val today = forecast?.localDate ?: Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
    val fresh = forecast != null && state.updatedAt != null && nowMillis - state.updatedAt < WeatherConfig.STALE_AFTER_MS
    val days = forecast?.upcoming(today).orEmpty()
    // the days loop: past the last day comes today again, sliding on in the same direction
    val count = 1 + days.size
    val pager = rememberPagerState(LOOP_PAGES / 2 + initialPage) { if (count > 1) LOOP_PAGES else 1 }
    val page = if (count > 1) pager.currentPage.mod(count) else 0
    SideEffect { WeatherNav.count = count; WeatherNav.index = page }
    val time by rememberClock()
    val focus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    var crown by remember { mutableFloatStateOf(0f) }
    val focusManager = LocalFocusManager.current
    LaunchedEffect(active) { if (active) runCatching { focus.requestFocus() } else focusManager.clearFocus() }

    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .drawWithContent {
                val ring = ringFor(forecast, today, page, days, fresh)
                drawDial(ring)
                drawContent()
                drawGaugeMarks(ring)
            }
            .onRotaryScrollEvent {
                crown += it.verticalScrollPixels
                if (abs(crown) > 48f) {
                    val target = pager.currentPage + if (crown > 0) 1 else -1
                    crown = 0f
                    scope.launch { pager.animateScrollToPage(target) }
                }
                true
            }
            .focusRequester(focus)
            .focusable(),
        contentAlignment = Alignment.Center,
    ) {
        val r = minOf(maxWidth, maxHeight) / 2
        VerticalPager(
            state = pager,
            modifier = Modifier.fillMaxSize(PLATE).clip(CircleShape),
        ) { virtual ->
            val day = if (count > 1) virtual.mod(count) else 0
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                when {
                    day > 0 -> DayCard(days[day - 1], today, time, r)
                    forecast == null && state.needsLocation -> WhereAmIPage(time, r, onAskLocation)
                    fresh -> TodayPage(forecast!!, today, time, stale(state, nowMillis, zone), r)
                    else -> AsleepPage(state, time, zone, loading = !state.offline && forecast == null, r)
                }
            }
        }
    }
}

/** The gauge for [page], on a scale spanning the whole week: now (today) or the day's high. */
private fun ringFor(forecast: Forecast?, today: LocalDate, page: Int, days: List<DayForecast>, fresh: Boolean): Ring? {
    if (forecast == null) return null
    val day = if (page == 0) (if (fresh) forecast.day(today) else null) else days.getOrNull(page - 1)
    day ?: return null
    val week = forecast.days.filter { !it.date.isBefore(today) }
    val now = if (page == 0) forecast.temperature else null
    val min = minOf(week.minOfOrNull { it.low } ?: day.low, now ?: day.low) - 1
    val max = maxOf(week.maxOfOrNull { it.high } ?: day.high, now ?: day.high) + 1
    return Ring(min, max, now ?: day.high, now, day.low, day.high)
}

private fun stale(state: WeatherUiState, nowMillis: Long, zone: ZoneId): String? {
    val at = state.updatedAt ?: return null
    if (!state.offline && nowMillis - at < 2 * 60 * 60 * 1000L) return null
    return "At " + Instant.ofEpochMilli(at).atZone(zone).format(DateTimeFormatter.ofPattern("HH:mm"))
}

/** Text centred at [y] times the screen radius below the screen centre. */
@Composable
private fun Label(text: String, y: Float, r: Dp, size: TextUnit, color: Color = Toy.ink, weight: FontWeight = FontWeight.Bold) {
    BasicText(
        text,
        style = TextStyle(color = color, fontSize = size, fontWeight = weight, textAlign = TextAlign.Center),
        modifier = Modifier.offset(y = r * y),
    )
}

/** Canvas covering the plate; [draw] gets the screen centre and radius in pixels. */
@Composable
private fun PlateCanvas(draw: DrawScope.(c: Offset, r: Float) -> Unit) {
    Canvas(Modifier.fillMaxSize()) {
        val r = size.minDimension / 2f / PLATE
        draw(center, r)
    }
}

/**
 * One page: a word on top, the clay character in the middle, and one fat number flanked by
 * the low and high chips. The number shrinks if a long reading (like -12) would push the
 * chips within ten pixels of the ring.
 */
@Composable
private fun Page(word: String, sky: Sky, number: Int?, time: Float, r: Dp, note: String? = null, low: Int? = null, high: Int? = null) {
    PlateCanvas { c, rr ->
        drawSky(sky, Offset(c.x, c.y - rr * 0.12f), rr * 0.88f, time)
        if (number == null) return@PlateCanvas
        val y = c.y + rr * 0.52f
        val clearance = maxOf(10f, rr * 0.045f)
        var h = rr * 0.23f
        var half = 0f
        while (true) {
            val digits = Numerals.width(number.toString(), h)
            half = digits / 2f + Numerals.degreeWidth(h)
            val widest = maxOf(low?.let { chipWidth(it, rr) } ?: 0f, high?.let { chipWidth(it, rr) } ?: 0f)
            val chipFar = half + rr * 0.04f + widest - rr * CHIP_H / 2f
            val reach = kotlin.math.hypot(chipFar, rr * 0.52f) + rr * CHIP_H / 2f
            if (low == null || reach <= rr * RING_INNER - clearance || h < rr * 0.14f) break
            h *= 0.94f
        }
        fatTemperature(number, Offset(c.x, y), h)
        if (low != null) chip(Offset(c.x - half - rr * 0.04f - chipWidth(low, rr) / 2f, y), rr, low, up = false)
        if (high != null) chip(Offset(c.x + half + rr * 0.04f + chipWidth(high, rr) / 2f, y), rr, high, up = true)
    }
    Label(word, -0.64f, r, 16.sp)
    if (note != null) Label(note, 0.52f, r, 11.sp, Toy.ink.copy(alpha = 0.55f), FontWeight.Medium)
}

/** Today; when the forecast is old the word slot shows when it was fetched instead. */
@Composable
private fun TodayPage(forecast: Forecast, today: LocalDate, time: Float, stale: String?, r: Dp) {
    val day = forecast.day(today)
    Page(stale ?: wordFor(forecast.sky, forecast.temperature), forecast.sky, forecast.temperature, time, r, low = day?.low, high = day?.high)
}

@Composable
private fun DayCard(day: DayForecast, today: LocalDate, time: Float, r: Dp) =
    Page(dayName(day.date, today), day.sky, day.high, time, r, low = day.low, high = day.high)

@Composable
private fun AsleepPage(state: WeatherUiState, time: Float, zone: ZoneId, loading: Boolean, r: Dp) {
    val at = state.updatedAt
    val note = when {
        loading -> null
        at == null -> "Needs Wi-Fi"
        else -> "Updated " + Instant.ofEpochMilli(at).atZone(zone).format(DateTimeFormatter.ofPattern("EEE HH:mm"))
    }
    Page(if (loading) "Looking" else wordFor(Sky.ASLEEP, null), if (loading) Sky.CLOUD else Sky.ASLEEP, null, time, r, note)
}

/** No location known yet: a curious cloud asks a grown-up to turn location on. Tap to ask. */
@Composable
private fun WhereAmIPage(time: Float, r: Dp, onAsk: () -> Unit) {
    Box(Modifier.fillMaxSize().clickable(onClick = onAsk), contentAlignment = Alignment.Center) {
        Page("Where am I?", Sky.CLOUD, null, time, r, "Ask a grown-up for location")
    }
}

