package com.bunnyos.weather

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.launch

/**
 * The weather module: today as one clay character on a cream field; swipe up
 * (or turn the crown) for the next days. Fetches live Open-Meteo data for where the watch is,
 * refreshing every 30 minutes once it has one, and keeps the last good forecast for offline use. Without a
 * forecast, or when the last try failed, it tries again sooner, and at once when a network comes up.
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
    // a fetch is under way, and whether a network came up during it (so a failure is tried again at once)
    val refreshing = remember { booleanArrayOf(false, false) }
    fun retryNow(networkUp: Boolean = false) { if (!refreshing[0]) attempt++ else if (networkUp) refreshing[1] = true }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { attempt++ }
    DisposableEffect(active) { onDispose { if (active) WeatherNav.wanted = null } }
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
        // the first resume is the page opening, which the loop below already fetches for
        var opened = false
        val observer = LifecycleEventObserver { _, event ->
            if (event != Lifecycle.Event.ON_RESUME) return@LifecycleEventObserver
            if (opened && (state.forecast == null || state.where != Where.KNOWN)) retryNow()
            opened = true
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    // A network coming up (Wi-Fi joined, or back in range) is a reason to try at once rather than at the next retry.
    DisposableEffect(context) {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val online = mutableSetOf<Network>()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                val validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                if (validated && online.add(network) && (state.offline || state.forecast == null)) retryNow(networkUp = true)
                if (!validated) online.remove(network)
            }
            override fun onLost(network: Network) { online.remove(network) }
        }
        runCatching { connectivity?.registerDefaultNetworkCallback(callback, Handler(Looper.getMainLooper())) }
        onDispose { runCatching { connectivity?.unregisterNetworkCallback(callback) } }
    }
    // Only while the page is on screen: off-screen the loop (and its GPS search) stops.
    LaunchedEffect(repository, attempt, active) {
        if (!active) return@LaunchedEffect
        var misses = 0
        while (true) {
            if (attempt > 0 || state.offline || state.forecast == null || repository.needsRefresh(state)) {
                searching = state.forecast == null && state.town == null && location.allowed()
                refreshing[0] = true; refreshing[1] = false
                try { state = repository.refresh() } finally { refreshing[0] = false }
                searching = false
                if (refreshing[1] && (state.offline || state.forecast == null)) { refreshing[1] = false; continue }
            }
            val wait = retryAfter(state, misses)
            val good = !state.offline && state.forecast != null && state.where == Where.KNOWN
            misses = if (good) 0 else misses + 1
            delay(wait)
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

/** Where the weather's day stack is, for the shared edge indicator. */
object WeatherNav {
    var count by mutableIntStateOf(1)
        internal set
    var index by mutableIntStateOf(0)
        internal set
    /** The day to show, set by whoever opens the page; taken once the forecast has that day, dropped when the page is left. */
    var wanted by mutableStateOf<LocalDate?>(null)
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
    val today = state.today(Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate(), zone)
    val fresh = forecast != null && state.updatedAt != null && nowMillis - state.updatedAt < WeatherConfig.STALE_AFTER_MS
    val days = forecast?.upcoming(today).orEmpty()
    // the days loop: past the last day comes today again, sliding on in the same direction
    val count = 1 + days.size
    val pager = rememberPagerState(LOOP_PAGES / 2 + initialPage) { if (count > 1) LOOP_PAGES else 1 }
    val page = if (count > 1) pager.currentPage.mod(count) else 0
    SideEffect { WeatherNav.count = count; WeatherNav.index = page }
    LaunchedEffect(WeatherNav.wanted, today, days) {
        val wanted = WeatherNav.wanted ?: return@LaunchedEffect
        val at = if (wanted == today) 0 else days.indexOfFirst { it.date == wanted } + 1
        if (forecast == null || at == 0 && wanted != today) return@LaunchedEffect
        pager.scrollToPage(pager.currentPage - page + at)
        WeatherNav.wanted = null
    }
    val focus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    var crown by remember { mutableFloatStateOf(0f) }
    val focusManager = LocalFocusManager.current
    LaunchedEffect(active) { if (active) runCatching { focus.requestFocus() } else focusManager.clearFocus() }

    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .background(Porcelain)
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
            modifier = Modifier.fillMaxSize(),
        ) { virtual ->
            val day = if (count > 1) virtual.mod(count) else 0
            // the pager composes neighbours ahead of time: only the page in view animates
            val raining = active && pager.currentPage == virtual
            Box(
                Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures(onLongPress = { onPickTown() }) },
                contentAlignment = Alignment.Center,
            ) {
                when {
                    day > 0 -> DayCard(days[day - 1], today, r, onPickTown, raining)
                    forecast == null && state.where != Where.KNOWN -> LocationPage(state.where, r, onAskLocation, onPickTown)
                    fresh -> TodayPage(forecast!!, today, stale(state, nowMillis, zone) ?: "Weather today", r, onPickTown, raining)
                    else -> AsleepPage(state, zone, loading = !state.offline && forecast == null, r)
                }
            }
        }
    }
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

private val Porcelain get() = com.bunnyos.Ground.color

@Composable
private fun Page(
    word: String, sky: Sky, number: Int?, r: Dp, note: String? = null,
    low: Int? = null, high: Int? = null, noteY: Float = .54f, onPickTown: () -> Unit = {}, raining: Boolean = false,
) {
    Label(word, -.70f, r, 16.sp)
    val turn = remember(sky) { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var yaw by remember(sky) { mutableFloatStateOf(0f) }
    val pixels = with(LocalDensity.current) { (r * 1.12f).roundToPx().coerceIn(96,256) }
    val model = remember(sky,pixels) { WeatherSculpture(sky,pixels) }
    val hero = Modifier.offset(y = -r * .115f).size(r * 1.12f)
    // behind the model, so the drops fall out from under the cloud
    if (sky == Sky.RAIN || sky == Sky.DRIZZLE) RainLayer(heavy = sky == Sky.RAIN, running = raining, modifier = hero)
    Canvas(hero.then(if (number == null) Modifier else Modifier
        .semantics { contentDescription = wordFor(sky, number) }
        .draggable(
            orientation = Orientation.Horizontal,
            state = rememberDraggableState { delta -> yaw += delta * Math.PI.toFloat() / pixels },
            onDragStarted = { turn.stop() },
        )
        .combinedClickable(
            interactionSource = remember { MutableInteractionSource() }, indication = null, onClickLabel = "Spin", onLongClickLabel = "Pick a town", onLongClick = onPickTown,
            onClick = { if (!turn.isRunning) scope.launch {
                yaw += turn.value
                turn.snapTo(0f)
                turn.animateTo((2 * Math.PI).toFloat(), tween(1050))
            } },
        ))) {
        val shadow = Brush.radialGradient(listOf(Color(0x30835E42), Color.Transparent), center, size.width*.34f)
        withTransform({ translate(0f,size.height*.41f); scale(1f,.18f,center) }) {
            drawCircle(shadow,size.width*.34f,center)
        }
        drawImage(model.render(yaw + turn.value).asImageBitmap(), dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
    }
    if (number != null) TemperatureReading(number, low, high)
    if (note != null) Label(note, noteY, r, 11.sp, Toy.ink.copy(alpha = .55f), FontWeight.Medium)
}

@Composable
private fun TemperatureReading(number: Int, low: Int?, high: Int?) {
    val reading = listOfNotNull("${number}°", low?.let { "Low ${it}°" }, high?.let { "High ${it}°" }).joinToString(", ")
    Canvas(Modifier.fillMaxSize().semantics { contentDescription = reading }) {
        val c = center
        val rr = size.minDimension / 2f
        val y = c.y + rr * 0.56f
        val clearance = maxOf(10f, rr * 0.045f)
        var h = rr * 0.23f
        var half = 0f
        while (true) {
            val digits = Numerals.width(number.toString(), h)
            half = digits / 2f + Numerals.degreeWidth(h)
            val widest = maxOf(low?.let { chipWidth(it, rr) } ?: 0f, high?.let { chipWidth(it, rr) } ?: 0f)
            val chipFar = half + rr * 0.04f + widest - rr * CHIP_H / 2f
            val reach = kotlin.math.hypot(chipFar, rr * 0.56f) + rr * CHIP_H / 2f
            if (low == null || reach <= rr * RING_INNER - clearance || h < rr * 0.14f) break
            h *= 0.94f
        }
        fatTemperature(number, Offset(c.x, y), h)
        if (low != null) chip(Offset(c.x - half - rr * 0.04f - chipWidth(low, rr) / 2f, y), rr, low, up = false)
        if (high != null) chip(Offset(c.x + half + rr * 0.04f + chipWidth(high, rr) / 2f, y), rr, high, up = true)
    }
}

@Composable
private fun TodayPage(forecast: Forecast, today: LocalDate, stale: String?, r: Dp, onPickTown: () -> Unit, raining: Boolean) {
    val day = forecast.day(today)
    Page(stale ?: wordFor(forecast.sky, forecast.temperature), forecast.sky, forecast.temperature, r, low = day?.low, high = day?.high, onPickTown = onPickTown, raining = raining)
}

@Composable
private fun DayCard(day: DayForecast, today: LocalDate, r: Dp, onPickTown: () -> Unit, raining: Boolean) =
    Page(dayName(day.date, today), day.sky, day.high, r, low = day.low, high = day.high, onPickTown = onPickTown, raining = raining)

@Composable
private fun AsleepPage(state: WeatherUiState, zone: ZoneId, loading: Boolean, r: Dp) {
    val at = state.updatedAt
    val note = when {
        loading -> null
        at == null -> "Needs Wi-Fi"
        else -> "Updated " + Instant.ofEpochMilli(at).atZone(zone).format(DateTimeFormatter.ofPattern("EEE HH:mm"))
    }
    Page(if (loading) "Looking" else wordFor(Sky.ASLEEP, null), if (loading) Sky.CLOUD else Sky.ASLEEP, null, r, note)
}

/** No place to ask about: say honestly why, and offer a town. */
@Composable
private fun LocationPage(where: Where, r: Dp, onAsk: () -> Unit, onPickTown: () -> Unit) {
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
        Page(word, Sky.CLOUD, null, r, note, noteY = 0.40f)
        if (where != Where.SEARCHING) {
            Pill("Pick a town", selected = true, onClick = onPickTown, modifier = Modifier.offset(y = r * 0.68f))
        }
    }
}

private val Orange get() = com.bunnyos.Ground.candyColor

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
            style = TextStyle(color = if (selected) Color(com.bunnyos.Candy.ink(com.bunnyos.Ground.candy)) else Toy.ink, fontSize = 14.sp, fontWeight = FontWeight.Bold),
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
            .background(Porcelain)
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
