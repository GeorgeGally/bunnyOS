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

private val ink = Color(ClockPalette.INK)
private val accent get() = Color(ClockPalette.ORANGE)
private const val permission = Manifest.permission.ACTIVITY_RECOGNITION
private const val goal = 5000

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
    val history by remember { StepHistoryStore.get(context) }.history.collectAsState()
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

    val pager = rememberPagerState(initialPage = 3000) { 6000 }
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    var rotary by remember { mutableFloatStateOf(0f) }
    val page = pager.currentPage.mod(3)
    SideEffect { if (active) onPage(page) }
    LaunchedEffect(active) { if (active) focus.requestFocus() }
    VerticalPager(pager, Modifier.fillMaxSize().onRotaryScrollEvent {
        if (!active || !allowed) return@onRotaryScrollEvent false
        rotary += it.verticalScrollPixels
        if (abs(rotary) >= 48f) {
            val next = (pager.targetPage + if (rotary > 0) 1 else -1).coerceIn(0, pager.pageCount - 1)
            rotary = 0f
            scope.launch { pager.animateScrollToPage(next) }
        }
        true
    }.focusRequester(focus).focusable(active), userScrollEnabled = allowed) { virtual ->
        val level = virtual.mod(3)
        if (level != 0 && allowed) {
            StepStatsPage(history, today, monthly = level == 2)
        } else {
            TodaySteps(active && page == 0, allowed, failed, history[today]?.count) {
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
}

@Composable
private fun TodaySteps(active: Boolean, allowed: Boolean, failed: Boolean, count: Long?, onEnable: () -> Unit) {
    val context = LocalContext.current
    val number = remember(java.util.Locale.getDefault()) { NumberFormat.getIntegerInstance() }
    val font = remember { FontFamily(Font("fonts/Fredoka.ttf", context.assets)) }
    val clock = remember { ClockDial() }
    val displayCount = count.takeIf { allowed && !failed }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.TopCenter) {
        val dial = minOf(maxWidth, maxHeight)
        val unit = with(LocalDensity.current) { dial.toSp() } / 200
        Canvas(Modifier.size(dial)) {
            val d = size.minDimension
            drawIntoCanvas { clock.drawDial(it.nativeCanvas, d, 0f, 0f) }
            displayCount?.let {
                val inset = d * .032f
                val arc = Size(d - 2 * inset, d - 2 * inset)
                val stroke = Stroke(d * .014f, cap = StrokeCap.Round)
                drawArc(ink.copy(alpha = .10f), 110f, 320f, false, Offset(inset, inset), arc, style = stroke)
                val progress = (it.toFloat() / goal).coerceIn(0f, 1f)
                if (progress > 0f) drawArc(accent, 110f, 320f * progress, false, Offset(inset, inset), arc, style = stroke)
            }
            val feet = Offset(d * .50f, d * .525f)
            scale(1f, .16f, pivot = feet) {
                drawCircle(Brush.radialGradient(listOf(ink.copy(alpha = .16f), Color.Transparent),
                    center = feet, radius = d * .103f), d * .103f, feet)
            }
        }
        WalkingBunny(active, Modifier.offset(y = dial * .079f).size(dial * .463f))

        if (displayCount != null) {
            val digits = displayCount.toString()
            val label = "${number.format(displayCount)} steps today"
            Canvas(Modifier.offset(y = dial * .55f).fillMaxWidth().height(dial * .21f)
                .semantics { contentDescription = label }) {
                drawStepNumber(clock, dial.toPx(), digits, .89f)
            }
            BasicText(if (displayCount >= goal) "Daily goal reached" else "of ${number.format(goal)} steps today",
                Modifier.offset(y = dial * .785f),
                style = TextStyle(color = ink, fontFamily = font, fontSize = unit * 11))
        } else {
            Column(Modifier.offset(y = dial * .57f).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                BasicText(if (failed && allowed) "Steps unavailable" else "Steps today",
                    style = TextStyle(color = ink, fontFamily = font, fontWeight = FontWeight.Bold, fontSize = unit * 20))
                if (allowed && !failed) {
                    BasicText("Waiting for watch", style = TextStyle(color = ink, fontFamily = font, fontSize = unit * 15))
                    return@Column
                }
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
    clock: ClockDial, d: Float, text: String, maxScale: Float
) {
    val widthAtFullSize = (Glyphs.width(text, ClockDial.DIGIT_GAP, tabular = true) *
        ClockDial.DIGIT_H / 10 + .1f) * d / 2
    val scale = minOf(maxScale, d * .76f / widthAtFullSize)
    drawIntoCanvas { clock.drawPuffyText(it.nativeCanvas, d, text, center.x, center.y, scale, 1f) }
}
