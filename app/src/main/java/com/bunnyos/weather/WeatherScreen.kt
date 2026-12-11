package com.bunnyos.weather

import android.Manifest
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.Lifecycle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.background
import androidx.activity.compose.BackHandler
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
 *
 * Asks for coarse location once. While it looks for a fix the page says "Finding you"; if it
 * cannot, it says why (no permission, location off, no fix) and offers a town to pin the
 * weather to. A long press on any weather page opens the town list. It tries again whenever
 * the page comes back on screen.
 */
@Composable
fun WeatherModule(modifier: Modifier = Modifier, active: Boolean = true) {
    val context = LocalContext.current
    val repository = remember { WeatherRepository(context) }
    val location = remember { DeviceLocation(context) }
    val prefs = remember { context.getSharedPreferences("bunnyos_weather", android.content.Context.MODE_PRIVATE) }
    var state by remember { mutableStateOf(repository.cached()) }
    var searching by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { attempt++ }
    // only once the page is really on screen: the pager composes its neighbours ahead of time
    LaunchedEffect(active) {
        if (active && state.town == null && !location.allowed() && !prefs.getBoolean("asked_location", false)) {
            prefs.edit().putBoolean("asked_location", true).apply()
            ask.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
    }
    // Try again whenever the page comes back on screen and the weather still has no place.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && (state.forecast == null || state.where != Where.KNOWN)) attempt++
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(repository, attempt) {
        while (true) {
            if (attempt > 0 || state.offline || state.forecast == null || repository.needsRefresh(state)) {
                searching = state.forecast == null && state.town == null && location.allowed()
                state = repository.refresh()
                searching = false
            }
            delay(WeatherConfig.REFRESH_AFTER_MS)
        }
    }
    Box(modifier.fillMaxSize()) {
        WeatherScreen(
            if (searching) state.copy(where = Where.SEARCHING) else state,
            onAskLocation = { ask.launch(Manifest.permission.ACCESS_COARSE_LOCATION) },
            onPickTown = { picking = true },
            active = active,
        )
        SideEffect { WeatherNav.picking = picking }
        if (picking) {
            TownPicker(
                current = state.town,
                onPick = { town ->
                    repository.pickTown(town)
                    state = repository.cached()
                    picking = false
                    attempt++
                },
                onClose = { picking = false },
            )
        }
    }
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
    /** The town picker is open: a list, not a day, so no day indicator. */
    var picking by mutableStateOf(false)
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
    onPickTown: () -> Unit = {},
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
            Box(
                Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures(onLongPress = { onPickTown() }) },
                contentAlignment = Alignment.Center,
            ) {
                when {
                    day > 0 -> DayCard(days[day - 1], today, time, r)
                    forecast == null && state.where != Where.KNOWN -> LocationPage(state.where, time, r, onAskLocation, onPickTown)
                    fresh -> TodayPage(forecast!!, today, time, stale(state, nowMillis, zone) ?: state.town?.name, r)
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
private fun Page(word: String, sky: Sky, number: Int?, time: Float, r: Dp, note: String? = null, low: Int? = null, high: Int? = null, noteY: Float = 0.52f) {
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
    if (note != null) Label(note, noteY, r, 11.sp, Toy.ink.copy(alpha = 0.55f), FontWeight.Medium)
}

/**
 * Today. The word slot shows the weather word, or the picked town's name when the weather is
 * pinned to one, or when the data was fetched when it is old.
 */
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

/** No place to ask about: say honestly why, and offer a town. */
@Composable
private fun LocationPage(where: Where, time: Float, r: Dp, onAsk: () -> Unit, onPickTown: () -> Unit) {
    val (word, note) = when (where) {
        Where.SEARCHING -> "Finding you" to null
        Where.NO_PERMISSION -> "Where am I?" to "Ask a grown-up for location"
        Where.LOCATION_OFF -> "Location is off" to "Turn it on in Settings"
        else -> "Can't find you" to null
    }
    Box(
        Modifier.fillMaxSize().then(
            if (where == Where.NO_PERMISSION) Modifier.pointerInput(Unit) { detectTapGestures(onTap = { onAsk() }, onLongPress = { onPickTown() }) } else Modifier,
        ),
        contentAlignment = Alignment.Center,
    ) {
        Page(word, Sky.CLOUD, null, time, r, note, noteY = 0.29f)
        if (where != Where.SEARCHING) {
            Pill("Pick a town", selected = true, onClick = onPickTown, modifier = Modifier.offset(y = r * 0.55f))
        }
    }
}

private val Orange = Color(0xFFFF5A1F)

@Composable
private fun Pill(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) Orange else Toy.groove)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        BasicText(
            text,
            style = TextStyle(color = if (selected) Color.White else Toy.ink, fontSize = 14.sp, fontWeight = FontWeight.Bold),
        )
    }
}

/** Pick a town to pin the weather to, or go back to the watch's own location. Kept until changed. */
@Composable
private fun TownPicker(current: Town?, onPick: (Town?) -> Unit, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind { drawDial(null) }
            .onRotaryScrollEvent {
                scope.launch { scroll.scrollBy(it.verticalScrollPixels) }
                true
            }
            .focusRequester(focus)
            .focusable(),
    ) {
        Column(
            Modifier.fillMaxSize().verticalScroll(scroll).padding(vertical = 34.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            BasicText("Pick a town", style = TextStyle(color = Toy.ink, fontSize = 16.sp, fontWeight = FontWeight.Bold))
            Spacer(Modifier.height(4.dp))
            Pill("My location", selected = current == null, onClick = { onPick(null) })
            WeatherConfig.TOWNS.forEach { town -> Pill(town.name, selected = town == current, onClick = { onPick(town) }) }
        }
    }
}
