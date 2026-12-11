package com.bunnyos.alarms

import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bunnyos.R
import java.time.DayOfWeek
import java.util.UUID
import kotlinx.coroutines.launch

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private val fredoka = FontFamily(
    *listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold).map { weight ->
        Font(R.font.alarm_fredoka, weight = weight, variationSettings = FontVariation.Settings(weight, FontStyle.Normal))
    }.toTypedArray()
)

internal val LocalAlarmActive = staticCompositionLocalOf { true }

internal object AlarmPreview {
    var sound by mutableStateOf<AlarmSound?>(null)
        private set
    private var player: MediaPlayer? = null
    private val handler = Handler(Looper.getMainLooper())
    private val timeout = Runnable { stop() }
    fun play(context: android.content.Context, selected: AlarmSound) {
        val wasPlaying = sound == selected
        stop()
        if (wasPlaying) return
        player = alarmPlayer(context, selected, false).apply {
            setVolume(.55f, .55f)
            setOnCompletionListener { stop() }
            start()
        }
        sound = selected
        handler.postDelayed(timeout, 5000)
    }
    fun stop() {
        handler.removeCallbacks(timeout)
        player?.release()
        player = null
        sound = null
    }
}

@Composable
internal fun AlarmText(
    text: String, size: Int = 13, color: Color = cream, modifier: Modifier = Modifier,
    weight: FontWeight = FontWeight.Medium, align: TextAlign = TextAlign.Center
) {
    BasicText(text, modifier, style = TextStyle(fontFamily = fredoka, fontWeight = weight,
        fontSize = size.sp, color = color, textAlign = align), maxLines = 1,
        autoSize = TextAutoSize.StepBased(minOf(size, 10).sp, size.sp, 1.sp))
}

@Composable
private fun IconButton(label: String, icon: String, onClick: () -> Unit) {
    Box(Modifier.size(44.dp, 44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(16.dp)) {
            val s = size.width
            if (icon == "delete") {
                drawPath(Path().apply {
                    moveTo(s * .3f, s * .35f); lineTo(s * .35f, s * .85f)
                    lineTo(s * .7f, s * .85f); lineTo(s * .75f, s * .35f)
                    moveTo(s * .2f, s * .25f); lineTo(s * .85f, s * .25f)
                    moveTo(s * .43f, s * .1f); lineTo(s * .62f, s * .1f)
                }, muted, style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round))
            } else {
                val right = icon == "next"
                drawPath(Path().apply {
                    moveTo(s * if (right) .4f else .65f, s * .2f)
                    lineTo(s * if (right) .7f else .35f, s * .5f)
                    lineTo(s * if (right) .4f else .65f, s * .8f)
                }, cream, style = Stroke(1.7.dp.toPx(), cap = StrokeCap.Round))
            }
        }
    }
}

@Composable
private fun PrimaryAction(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.height(48.dp).widthIn(min = 96.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick)
        .padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxHeight().fillMaxWidth().clip(CircleShape).background(orange), contentAlignment = Alignment.Center) {
            AlarmText(label, 13, modifier = Modifier.padding(horizontal = 12.dp), weight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun RoundScreen(
    title: String, onBack: (() -> Unit)? = null, onDelete: (() -> Unit)? = null,
    footer: @Composable () -> Unit, content: @Composable BoxScope.() -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val contentWidth = (maxWidth - 40.dp).coerceAtMost(184.dp)
        Column(Modifier.fillMaxSize().padding(bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.width(140.dp).height(40.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center) {
                if (onBack == null) Spacer(Modifier.width(44.dp)) else IconButton("Back", "back", onBack)
                AlarmText(title, 12, muted, Modifier.weight(1f))
                if (onDelete == null) Spacer(Modifier.width(44.dp)) else IconButton("Delete alarm", "delete", onDelete)
            }
            Box(Modifier.width(contentWidth).weight(1f), contentAlignment = Alignment.Center, content = content)
            Box(Modifier.height(48.dp).width(144.dp), contentAlignment = Alignment.Center) { footer() }
        }
    }
}

@Composable
private fun SettingsRow(label: String, value: String? = null, selected: Boolean = false, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp))
        .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AlarmText(label, 13, if (selected) orange else cream, Modifier.weight(1f), align = TextAlign.Start)
        if (value != null) AlarmText(value, 11, muted)
        else if (selected) Canvas(Modifier.size(6.dp)) { drawCircle(orange) }
    }
}

@Composable
private fun ScrollBody(content: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    val active = LocalAlarmActive.current
    LaunchedEffect(active) { if (active) focus.requestFocus() }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll).onRotaryScrollEvent {
            val target = (scroll.value + it.verticalScrollPixels).toInt()
            scope.launch { scroll.scrollTo(target) }
            true
        }.focusRequester(focus).focusable(), content = content)
        Canvas(Modifier.fillMaxSize()) {
            if (scroll.maxValue > 0) {
                val thumb = size.height * .24f
                val travel = size.height - thumb - 12.dp.toPx()
                val top = 6.dp.toPx() + travel * scroll.value / scroll.maxValue
                drawLine(muted.copy(alpha = .5f), Offset(size.width - 1.dp.toPx(), top),
                    Offset(size.width - 1.dp.toPx(), top + thumb), 1.5.dp.toPx(), StrokeCap.Round)
            }
        }
    }
}

@Composable
internal fun AlarmScreen(
    canNotify: Boolean, accessRevision: Int, onRequestNotifications: () -> Unit,
    onRequestExact: () -> Unit, onClose: () -> Unit
) {
    val context = LocalContext.current
    val store = remember { AlarmStore(context) }
    var revision by remember { mutableIntStateOf(0) }
    val alarms = remember(revision) { store.all().sortedWith(compareBy({ it.hour }, { it.minute })) }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var hour by rememberSaveable { mutableIntStateOf(7) }
    var minute by rememberSaveable { mutableIntStateOf(0) }
    var soundName by rememberSaveable { mutableStateOf(AlarmSound.BUNNY.name) }
    var auditionName by rememberSaveable { mutableStateOf(AlarmSound.BUNNY.name) }
    var dayMask by rememberSaveable { mutableIntStateOf(0) }
    var page by rememberSaveable { mutableStateOf("list") }
    var field by rememberSaveable { mutableStateOf("hour") }
    var error by remember { mutableStateOf<String?>(null) }
    var pendingSave by remember { mutableStateOf<Alarm?>(null) }
    val sound = AlarmSound.valueOf(soundName)
    val days = DayOfWeek.entries.filter { dayMask and (1 shl it.ordinal) != 0 }.toSet()
    val draft = Alarm(editingId ?: "draft", hour, minute, sound, days)
    val repeatLabel = when (dayMask) { 0 -> "Once"; 127 -> "Daily"; 31 -> "Weekdays"; else -> "Custom" }
    val shortSound = when (sound) { AlarmSound.BUNNY -> "Bunny"; AlarmSound.ROOSTER -> "Rooster"; AlarmSound.TRUMPET -> "Trumpet" }

    fun edit(alarm: Alarm) {
        editingId = alarm.id; hour = alarm.hour; minute = alarm.minute; soundName = alarm.sound.name
        dayMask = alarm.days.fold(0) { mask, day -> mask or (1 shl day.ordinal) }
        error = null; page = "edit"
    }
    fun back() {
        AlarmPreview.stop()
        pendingSave = null
        error = null
        page = when (page) { "time", "sound", "days" -> "edit"; "week" -> "days"; else -> "list" }
    }
    fun commit(alarm: Alarm) {
        runCatching { store.save(alarm) }.onSuccess {
            pendingSave = null; error = null; revision++; page = "list"
        }.onFailure { error = "Couldn't save. Please retry." }
    }
    fun persist(alarm: Alarm) {
        error = null
        pendingSave = alarm
        if (alarm.enabled && !canNotify) { error = "Allow notifications to ring."; onRequestNotifications(); return }
        if (alarm.enabled && !store.canSchedule()) { error = "Allow alarms in Settings."; onRequestExact(); return }
        commit(alarm)
    }
    LaunchedEffect(canNotify, accessRevision) {
        pendingSave?.let { if (canNotify && store.canSchedule()) commit(it) }
    }
    BackHandler(enabled = LocalAlarmActive.current) { if (page == "list") onClose() else back() }
    DisposableEffect(Unit) { onDispose { AlarmPreview.stop() } }

    if (error != null) {
        RoundScreen("Alarms", onBack = { pendingSave = null; error = null }, footer = { PrimaryAction("Try again", { pendingSave?.let { persist(it) } ?: run { error = null } }, Modifier.width(104.dp)) }) {
            AlarmText(error!!, 12, orange, Modifier.fillMaxWidth())
        }
        return
    }
    when (page) {
        "list" -> RoundScreen("Alarms", onBack = onClose,
            footer = { PrimaryAction("+ Alarm", { edit(Alarm(UUID.randomUUID().toString())) }, Modifier.width(104.dp)) }) {
            if (alarms.isEmpty()) Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AlarmCharacter(AlarmSound.BUNNY, false, Modifier.size(48.dp))
                AlarmText("No alarms yet", 12, muted)
            } else ScrollBody {
                if (!canNotify && alarms.any { it.enabled || it.snoozedUntil > 0 }) {
                    SettingsRow("Allow notifications", onClick = onRequestNotifications)
                }
                alarms.forEach { alarm ->
                    val active = alarm.enabled || alarm.snoozedUntil > System.currentTimeMillis()
                    Row(Modifier.fillMaxWidth().heightIn(min = 84.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { edit(alarm) }
                            .padding(start = 6.dp, top = 8.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            AlarmText(alarm.timeText, 32, if (active) cream else muted, weight = FontWeight.SemiBold)
                            AlarmText(if (alarm.snoozedUntil > System.currentTimeMillis()) "Snoozed · 5 min" else alarm.repeatText,
                                10, muted, Modifier.fillMaxWidth(), align = TextAlign.Start)
                        }
                        Box(Modifier.size(48.dp).toggleable(active, role = Role.Switch) {
                            persist(alarm.copy(enabled = it, snoozedUntil = 0))
                        }.semantics { contentDescription = "Alarm ${alarm.timeText}" }, contentAlignment = Alignment.Center) {
                            Box(Modifier.size(30.dp, 18.dp).clip(CircleShape).background(if (active) orange else charcoal)) {
                                Box(Modifier.padding(3.dp).size(12.dp).align(if (active) Alignment.CenterEnd else Alignment.CenterStart)
                                    .background(cream, CircleShape))
                            }
                        }
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(charcoal))
                }
            }
        }
        "edit" -> RoundScreen("Alarm", onBack = { back() },
            onDelete = if (alarms.any { it.id == editingId }) ({ page = "delete" }) else null,
            footer = { PrimaryAction("Save", { persist(draft) }, Modifier.width(96.dp)) }) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { page = "time" }
                    .semantics { contentDescription = "Change time, ${draft.timeText}" }, contentAlignment = Alignment.Center) {
                    AlarmText(draft.timeText, 38, weight = FontWeight.SemiBold)
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button) { auditionName = soundName; page = "sound" },
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        AlarmText("Sound", 10, muted)
                        AlarmText(shortSound, 12, orange)
                    }
                    Box(Modifier.width(1.dp).height(22.dp).background(charcoal))
                    Column(Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button) { page = "days" },
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        AlarmText("Repeat", 10, muted)
                        AlarmText(repeatLabel, 12)
                    }
                }
            }
        }
        "time" -> RoundScreen("Time", onBack = { back() },
            footer = { PrimaryAction("Done", { back() }, Modifier.width(96.dp)) }) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                TimeWheel("Hour", hour, 24, field == "hour", { field = "hour" }) { hour = (hour + it + 24) % 24 }
                AlarmText(":", 28, muted, Modifier.padding(horizontal = 2.dp))
                TimeWheel("Minute", minute, 60, field == "minute", { field = "minute" }) { minute = (minute + it + 60) % 60 }
            }
        }
        "sound" -> RoundScreen("Sound", onBack = { back() },
            footer = { PrimaryAction("Choose", { soundName = auditionName; back() }, Modifier.width(96.dp)) }) {
            val audition = AlarmSound.valueOf(auditionName)
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    fun move(step: Int) {
                        val next = AlarmSound.entries[(audition.ordinal + step + AlarmSound.entries.size) % AlarmSound.entries.size]
                        auditionName = next.name; AlarmPreview.play(context, next)
                    }
                    IconButton("Previous sound", "back", { move(-1) })
                    Box(Modifier.size(60.dp).clip(CircleShape).clickable(role = Role.Button) { AlarmPreview.play(context, audition) }
                        .semantics { contentDescription = "Play ${audition.title}" }, contentAlignment = Alignment.Center) {
                        AlarmCharacter(audition, AlarmPreview.sound == audition, Modifier.size(56.dp))
                    }
                    IconButton("Next sound", "next", { move(1) })
                }
                AlarmText(audition.title, 14)
                AlarmText(if (AlarmPreview.sound == audition) "Playing" else "Tap to hear", 10, muted)
            }
        }
        "days" -> RoundScreen("Repeat", onBack = { back() },
            footer = { PrimaryAction("Done", { back() }, Modifier.width(96.dp)) }) {
            ScrollBody {
                SettingsRow("Once", selected = dayMask == 0) { dayMask = 0 }
                SettingsRow("Every day", selected = dayMask == 127) { dayMask = 127 }
                SettingsRow("Weekdays", selected = dayMask == 31) { dayMask = 31 }
                SettingsRow("Choose days", if (dayMask !in listOf(0, 31, 127)) "Custom" else null) { page = "week" }
            }
        }
        "week" -> RoundScreen("Days", onBack = { back() },
            footer = { PrimaryAction("Done", { page = "days" }, Modifier.width(96.dp)) }) {
            ScrollBody {
                DayOfWeek.entries.forEach { day ->
                    SettingsRow(day.name.lowercase().replaceFirstChar(Char::uppercase), selected = day in days) {
                        dayMask = dayMask xor (1 shl day.ordinal)
                    }
                }
            }
        }
        "delete" -> RoundScreen("Delete?", onBack = { page = "edit" },
            footer = { PrimaryAction("Delete", { store.delete(draft.id); revision++; page = "list" }, Modifier.width(96.dp)) }) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                AlarmText(draft.timeText, 34, weight = FontWeight.SemiBold)
                AlarmText("Remove this alarm?", 12, muted)
            }
        }
    }
}

@Composable
private fun TimeWheel(label: String, value: Int, count: Int, active: Boolean, onActivate: () -> Unit, onStep: (Int) -> Unit) {
    val focus = remember { FocusRequester() }
    val step by rememberUpdatedState(onStep)
    val activate by rememberUpdatedState(onActivate)
    var rotaryRemainder by remember { mutableFloatStateOf(0f) }
    val pageActive = LocalAlarmActive.current
    LaunchedEffect(active, pageActive) { if (active && pageActive) focus.requestFocus() }
    Column(Modifier.width(60.dp).fillMaxHeight().focusRequester(focus).onRotaryScrollEvent {
        rotaryRemainder += it.verticalScrollPixels
        if (kotlin.math.abs(rotaryRemainder) >= 24) {
            step(if (rotaryRemainder > 0) 1 else -1); rotaryRemainder = 0f
        }
        true
    }.focusable().pointerInput(label) {
        var drag = 0f
        detectDragGestures(onDragStart = { activate(); drag = 0f }, onDrag = { change, amount ->
            change.consume(); drag += amount.y
            if (kotlin.math.abs(drag) > 18.dp.toPx()) { step(if (drag < 0) 1 else -1); drag = 0f }
        })
    }.pointerInput(label) { detectTapGestures { activate() } }
        .semantics {
            contentDescription = label
            stateDescription = value.toString()
            customActions = listOf(CustomAccessibilityAction("Increase $label") { step(1); true },
                CustomAccessibilityAction("Decrease $label") { step(-1); true })
        }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        AlarmText(label, 10, if (active) orange else muted)
        AlarmText("%02d".format((value + count - 1) % count), 12, muted.copy(alpha = .4f))
        AlarmText("%02d".format(value), 35, cream, weight = FontWeight.SemiBold)
        AlarmText("%02d".format((value + 1) % count), 12, muted.copy(alpha = .4f))
    }
}

@Composable
internal fun AlarmRingingScreen(alarm: Alarm, onSnooze: () -> Unit, onDismiss: () -> Unit) {
    RoundScreen("Wake up!", footer = {
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).height(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onSnooze),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                AlarmText("Snooze", 12)
                AlarmText("5 min", 10, muted)
            }
            PrimaryAction("I'm up!", onDismiss, Modifier.width(72.dp))
        }
    }) {
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val characterSize = if (maxHeight < 100.dp) 46.dp else 62.dp
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                AlarmCharacter(alarm.sound, true, Modifier.size(characterSize))
                AlarmText(alarm.timeText, 28, weight = FontWeight.SemiBold)
            }
        }
    }
}
