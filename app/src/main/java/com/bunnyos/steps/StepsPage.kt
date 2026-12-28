package com.bunnyos.steps

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.focusable
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.bunnyos.face.ClockDial
import com.bunnyos.face.ClockPalette
import com.bunnyos.face.Glyphs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.time.LocalDate
import kotlin.math.abs

/** The Steps page sits on the system colour, solid, and the words on it read on it; the Friend walking there wears candy. */
private val ground get() = Color(com.bunnyos.Accent.base)
private val ink get() = Color(com.bunnyos.Ground.ink)
private val accent get() = Color(ClockPalette.ORANGE)
private const val permission = Manifest.permission.ACTIVITY_RECOGNITION

@Composable
internal fun StepsPage(active: Boolean, onPage: (Int) -> Unit = {}) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val owner = LocalLifecycleOwner.current
    val reader = remember { StepReader(context) }
    fun hasPermission() = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    var allowed by remember { mutableStateOf(hasPermission()) }
    var requested by rememberSaveable { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    val store = remember { StepHistoryStore.get(context) }
    val history by store.history.collectAsState()
    val badges by store.badges.collectAsState()
    val goals by store.goals.collectAsState()
    val celebrated by store.celebrated.collectAsState()
    // a trail of bunny paw prints greets every arrival, then makes way by itself (a tap hurries it); leaving the page brings it back
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(active) {
        if (!active) started = false
        else if (!started) { delay(com.bunnyos.alarms.SPLASH_MS); started = true }
    }
    // the parent may have changed the goals since the watch last asked
    LaunchedEffect(active) {
        if (active) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { StepGoalSync.sync(context.applicationContext) }
    }
    var today by remember { mutableStateOf(LocalDate.now()) }
    var failed by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }

    LaunchedEffect(active, owner, allowed, retry) {
        if (!active) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            allowed = hasPermission()
            if (!allowed) return@repeatOnLifecycle
            StepHistoryRegistration.schedule(context)
            failed = false
            launch {
                while (true) {
                    today = LocalDate.now()
                    delay(1000L * (60 - java.time.LocalTime.now().second))
                }
            }
            try {
                reader.monitor()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("bunnyOS.steps", "steps unavailable", e)
                allowed = hasPermission()
                failed = true
            }
        }
    }

    val pager = rememberPagerState(initialPage = 4000) { 8000 }
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    var rotary by remember { mutableFloatStateOf(0f) }
    val page = StepsView.of(pager.currentPage)
    SideEffect { if (active) onPage(page.ordinal) }
    LaunchedEffect(active) { if (active) focus.requestFocus() }
    Box(Modifier.fillMaxSize()) {
    VerticalPager(pager, Modifier.fillMaxSize().onRotaryScrollEvent {
        if (!active || !allowed || !started) return@onRotaryScrollEvent false
        rotary += it.verticalScrollPixels
        if (abs(rotary) >= 48f) {
            val next = (pager.targetPage + if (rotary > 0) 1 else -1).coerceIn(0, pager.pageCount - 1)
            rotary = 0f
            scope.launch { pager.animateScrollToPage(next) }
        }
        true
    }.focusRequester(focus).focusable(active), userScrollEnabled = allowed && started) { virtual ->
        val view = if (allowed) StepsView.of(virtual) else StepsView.TODAY
        when (view) {
            StepsView.WEEK, StepsView.MONTH -> StepStatsPage(history, today, monthly = view == StepsView.MONTH)
            StepsView.MEDALS -> {
                val days = remember(badges, history, goals, today) { prizeRow(badges, history, goals, today) }
                MedalsPage(days, active && started && page == StepsView.MEDALS)
            }
            StepsView.TODAY -> TodaySteps(active && started && page == StepsView.TODAY, allowed, failed, history[today]?.count,
                today, badges[today] ?: Badge.NONE) {
                if (allowed) retry++
                else if (requested && activity?.shouldShowRequestPermissionRationale(permission) == false) {
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
                } else {
                    requested = true
                    request.launch(permission)
                }
            }
        }
    }
    // a reward the badges have just unlocked has its moment once, over the page
    val pending = remember(badges, celebrated) { Reward.toCelebrate(BadgeTally.of(badges), celebrated) }
    val next = pending.firstOrNull()
    if (active && started && next != null) key(next) { UnlockCelebration(next) { store.markCelebrated(next) } }
    if (!started) StepsSplash(running = active) { started = true }
    }
}

@Composable
private fun TodaySteps(active: Boolean, allowed: Boolean, failed: Boolean, count: Long?, today: LocalDate, badge: Badge, onEnable: () -> Unit) {
    val context = LocalContext.current
    val number = remember(java.util.Locale.getDefault()) { NumberFormat.getIntegerInstance() }
    val font = remember { FontFamily(Font("fonts/Fredoka.ttf", context.assets)) }
    val clock = remember { ClockDial() }
    val displayCount = count.takeIf { allowed && !failed }
    BoxWithConstraints(Modifier.fillMaxSize().background(ground), contentAlignment = Alignment.TopCenter) {
        val dial = minOf(maxWidth, maxHeight)
        val unit = with(LocalDensity.current) { dial.toSp() } / 200
        // without a count a label and a button need the room, so the Friend is smaller
        val friend = if (displayCount != null) .56f else .42f
        Canvas(Modifier.size(dial)) {
            val d = size.minDimension
            val feet = Offset(d * .50f, d * (.035f + friend * .965f))
            scale(1f, .16f, pivot = feet) {
                drawCircle(Brush.radialGradient(listOf(ink.copy(alpha = .16f), Color.Transparent),
                    center = feet, radius = d * friend * .27f), d * friend * .27f, feet)
            }
        }
        WalkingBunny(active, today, badge, Modifier.offset(y = dial * .05f).size(dial * friend))

        if (displayCount != null) {
            val digits = displayCount.toString()
            val label = "${number.format(displayCount)} steps today"
            Canvas(Modifier.offset(y = dial * .63f).fillMaxWidth().height(dial * .2f)
                .semantics { contentDescription = label }) {
                drawStepNumber(clock, dial.toPx(), digits, .8f, dial.toPx() * .62f)
            }
        } else {
            Column(Modifier.offset(y = dial * .48f).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                BasicText(if (failed && allowed) "Steps unavailable" else "Steps today",
                    style = TextStyle(color = ink, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = unit * 20))
                if (allowed && !failed) {
                    BasicText("Waiting for watch", style = TextStyle(color = ink, fontFamily = font, fontSize = unit * 15))
                    return@Column
                }
                Spacer(Modifier.height(dial * .04f))
                Box(Modifier.sizeIn(minHeight = 48.dp).clickable(role = Role.Button, onClick = onEnable),
                    contentAlignment = Alignment.Center) {
                    BasicText(if (allowed) "Retry" else "Allow activity", Modifier.clip(CircleShape).background(accent)
                        .padding(horizontal = 18.dp, vertical = 8.dp),
                        style = TextStyle(color = Color(com.bunnyos.Accent.onBase), fontFamily = font, fontWeight = FontWeight.Bold, fontSize = unit * 19, textAlign = TextAlign.Center))
                }
            }
        }
    }
}

internal fun DrawScope.drawStepNumber(
    clock: ClockDial, d: Float, text: String, maxScale: Float, maxWidth: Float = d * .76f
) {
    val widthAtFullSize = (Glyphs.width(text, ClockDial.DIGIT_GAP, tabular = true) *
        ClockDial.DIGIT_H / 10 + .1f) * d / 2
    val scale = minOf(maxScale, maxWidth / widthAtFullSize)
    // on the system colour: ink on a light one, white on a dark one
    clock.ground = com.bunnyos.Accent.base
    drawIntoCanvas { clock.drawPuffyText(it.nativeCanvas, d, text, center.x, center.y, scale, 1f) }
}
