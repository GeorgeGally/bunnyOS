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
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.DayOfWeek
import java.util.UUID
import kotlinx.coroutines.launch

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
                }, alarmInk, style = Stroke(1.7.dp.toPx(), cap = StrokeCap.Round))
            }
        }
    }
}

@Composable
private fun PrimaryAction(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    MouldedPress(label, onClick, modifier.height(48.dp).widthIn(min = 72.dp)) {
        MouldedSurface(true, Modifier.fillMaxSize())
        AlarmText(label, 13, Color(com.bunnyos.Accent.onBase), Modifier.padding(horizontal = 14.dp))
    }
}

@Composable
private fun RoundScreen(
    title: String, onBack: (() -> Unit)? = null, onDelete: (() -> Unit)? = null, hero: Boolean = false,
    center: (@Composable () -> Unit)? = null,
    footer: @Composable () -> Unit, content: @Composable BoxScope.() -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        AlarmPlate(Modifier.fillMaxSize())
        val bottomSpace = maxHeight * if (hero) .06f else .08f
        val contentWidth = (maxWidth - 40.dp).coerceAtMost(184.dp)
        val diameter = with(androidx.compose.ui.platform.LocalDensity.current) { maxWidth.toPx() }
        CompositionLocalProvider(LocalAlarmDiameter provides diameter) {
        Column(Modifier.fillMaxSize().padding(top = 8.dp, bottom = bottomSpace), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.width(140.dp).height(if (hero) 32.dp else 40.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center) {
                if (onBack == null) Spacer(Modifier.width(44.dp)) else IconButton("Back", "back", onBack)
                if (center != null) Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { center() }
                else AlarmText(title, 13, alarmInk, Modifier.weight(1f))
                if (onDelete == null) Spacer(Modifier.width(44.dp)) else IconButton("Delete alarm", "delete", onDelete)
            }
            Box(Modifier.width(contentWidth).weight(1f), contentAlignment = Alignment.Center, content = content)
            Box(Modifier.height(48.dp).width(144.dp), contentAlignment = Alignment.Center) { footer() }
        }
        }
    }
}

@Composable
private fun SettingsRow(label: String, value: String? = null, selected: Boolean = false, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp))
        .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AlarmText(label, 13, alarmInk, Modifier.weight(1f), align = TextAlign.Start)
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
    // the clock stack asks before it moves on: the list keeps the crown while it can still scroll
    DisposableEffect(scroll) {
        AlarmNav.scrollStep = { dir -> if (dir > 0) scroll.value < scroll.maxValue else scroll.value > 0 }
        onDispose { AlarmNav.scrollStep = null }
    }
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
    canNotify: Boolean, accessRevision: Int, startNew: Boolean, onRequestNotifications: () -> Unit,
    onRequestExact: () -> Unit, onClose: () -> Unit
) {
    val context = LocalContext.current
    val store = remember { AlarmStore(context) }
    var revision by remember { mutableIntStateOf(0) }
    val outside = AlarmNav.external
    val alarms = remember(revision, outside) { store.all().sortedWith(compareBy({ it.hour }, { it.minute })) }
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
    val shortSound = when (sound) { AlarmSound.BUNNY -> "Bunny"; AlarmSound.ROOSTER -> "Rooster"; AlarmSound.TRUMPET -> "Trumpet"; AlarmSound.ROBOT -> "Robot" }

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
    LaunchedEffect(startNew) { if (startNew) edit(Alarm(UUID.randomUUID().toString())) }
    LaunchedEffect(outside) { if (outside > 0) { page = "list"; error = null; pendingSave = null } }
    LaunchedEffect(canNotify, accessRevision) {
        pendingSave?.let { if (canNotify && store.canSchedule()) commit(it) }
    }
    BackHandler(enabled = LocalAlarmActive.current) { if (page == "list") onClose() else back() }
    DisposableEffect(Unit) { onDispose { AlarmPreview.stop() } }
    SideEffect { AlarmNav.onList = page == "list" && error == null }
    DisposableEffect(Unit) { onDispose { AlarmNav.onList = true } }

    if (error != null) {
        RoundScreen("Alarms", onBack = { pendingSave = null; error = null }, footer = { PrimaryAction("Try again", { pendingSave?.let { persist(it) } ?: run { error = null } }, Modifier.width(104.dp)) }) {
            AlarmText(error!!, 12, alarmInk, Modifier.fillMaxWidth())
        }
        return
    }
    when (page) {
        "list" -> RoundScreen("Alarms", onBack = onClose, hero = alarms.isEmpty(),
            footer = { PrimaryAction("+ Add alarm", { edit(Alarm(UUID.randomUUID().toString())) }, Modifier.width(116.dp)) }) {
            if (alarms.isEmpty()) BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment=Alignment.Center) {
                val bunnySize=(maxHeight-29.dp).coerceAtMost(94.dp)
                Column(horizontalAlignment=Alignment.CenterHorizontally) {
                    AlarmClockHero(Modifier.size(bunnySize))
                    Spacer(Modifier.height(3.dp))
                    AlarmText("No alarms yet",14)
                }
            } else BoxWithConstraints(Modifier.fillMaxSize()) {
                val rowHeight=((maxHeight-4.dp)/2).coerceIn(46.dp,64.dp)
                ScrollBody {
                    if (!canNotify && alarms.any { it.enabled || it.snoozedUntil > 0 }) {
                        SettingsRow("Allow notifications", onClick = onRequestNotifications)
                    }
                    Spacer(Modifier.height(4.dp))
                    alarms.forEach { alarm ->
                        val active=alarm.enabled || alarm.snoozedUntil > System.currentTimeMillis()
                        val schedule=if(alarm.snoozedUntil > System.currentTimeMillis()) "Snoozed · 5 min" else if(alarm.days.isEmpty() && alarm.enabled) alarm.ringsText(java.time.Instant.now(), java.time.ZoneId.systemDefault()).removePrefix("Rings ").replaceFirstChar(Char::uppercase) else alarm.repeatText
                        Row(Modifier.fillMaxWidth().height(rowHeight).padding(horizontal=8.dp),verticalAlignment=Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                                .clickable(role=Role.Button) { edit(alarm) }
                                .semantics { contentDescription="Edit alarm ${alarm.timeText}" }
                                .alpha(if(active) 1f else .38f)) {
                                AlarmDigits(alarm.timeText,Modifier.fillMaxWidth().height(30.dp),alignStart=true,colonColor=alarmInk)
                                AlarmText(schedule,10,alarmInk,Modifier.fillMaxWidth(),align=TextAlign.Start)
                            }
                            AlarmSwitch(active,Modifier.size(44.dp).toggleable(active,role=Role.Switch) {
                                persist(alarm.copy(enabled=it,snoozedUntil=0))
                            }.semantics { contentDescription="Alarm ${alarm.timeText}" })
                        }
                        if (alarm != alarms.last()) Box(Modifier.fillMaxWidth().padding(horizontal=8.dp).height(1.dp).background(muted.copy(alpha=.18f)))
                    }
                }
            }
        }

        "edit" -> RoundScreen("Alarm", onBack = { back() },
            center = { AlarmClockHero(Modifier.size(40.dp).offset(y = 3.dp), hour = hour, minute = minute) },
            onDelete = if (alarms.any { it.id == editingId }) ({ page = "delete" }) else null,
            footer = { PrimaryAction("Save", { persist(draft) }, Modifier.width(112.dp)) }) {
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val compact = maxHeight < 100.dp
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement=Arrangement.spacedBy(if(compact) 3.dp else 4.dp)) {
                    Box(Modifier.width(if(compact) 130.dp else 140.dp).height(if (compact) 34.dp else 40.dp)
                        .clickable(role = Role.Button) { page = "time" }
                        .semantics { contentDescription = "Change time, ${draft.timeText}" }, contentAlignment = Alignment.Center) {
                        AlarmDigits(draft.timeText, Modifier.fillMaxSize())
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AlarmSetting("Sound", shortSound, compact) { auditionName = soundName; page = "sound" }
                        AlarmSetting("Repeat", repeatLabel, compact) { page = "days" }
                    }
                    if (!compact) AlarmText(draft.ringsText(java.time.Instant.now(), java.time.ZoneId.systemDefault()), 12, alarmInk, Modifier.offset(y = (-2).dp))
                }
            }
        }

        "time" -> RoundScreen("Time", onBack = { back() },
            footer = { PrimaryAction("Done", { back() }, Modifier.width(96.dp)) }) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                TimeWheel("Hour", hour, 24, field == "hour", { field = "hour" }) { hour = (hour + it + 24) % 24 }
                Canvas(Modifier.width(8.dp).height(40.dp).offset(y=8.dp)) {
                    for (dy in listOf(-5f,5f)) drawCircle(alarmPink,1.8.dp.toPx(),Offset(center.x,center.y+dy.dp.toPx()))
                }
                TimeWheel("Minute", minute, 60, field == "minute", { field = "minute" }) { minute = (minute + it + 60) % 60 }
            }
        }
        "sound" -> RoundScreen("Sound", onBack = { back() }, hero = true,
            footer = { PrimaryAction("Choose", { soundName = auditionName; back() }, Modifier.width(96.dp)) }) {
            val audition = AlarmSound.valueOf(auditionName)
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val figureSize = (maxHeight - 24.dp).coerceAtMost(136.dp)
                fun move(step: Int) {
                    val next = AlarmSound.entries[(audition.ordinal + step + AlarmSound.entries.size) % AlarmSound.entries.size]
                    auditionName = next.name; AlarmPreview.play(context, next)
                }
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        Box(Modifier.size(figureSize)) {
                            AlarmCharacter(audition, AlarmPreview.sound == audition, Modifier.fillMaxSize(), interactive = true,
                                onPreview = { AlarmPreview.play(context, audition) })
                        }
                        Box(Modifier.align(Alignment.CenterStart)) { IconButton("Previous sound", "back", { move(-1) }) }
                        Box(Modifier.align(Alignment.CenterEnd)) { IconButton("Next sound", "next", { move(1) }) }
                    }
                    AlarmText(audition.title, 14)
                }
            }
        }
        "days" -> RoundScreen("Repeat", onBack = { back() },
            footer = { PrimaryAction("Done", { back() }, Modifier.width(96.dp)) }) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (row in listOf(listOf("Once" to 0, "Every day" to 127), listOf("Weekdays" to 31, "Custom" to -1))) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        row.forEach { (label, mask) ->
                            val chosen = if (mask == -1) dayMask !in listOf(0,31,127) else dayMask == mask
                            MouldedPress(label, { if(mask == -1) page = "week" else dayMask = mask },
                                Modifier.size(72.dp, 38.dp).semantics { stateDescription = if(chosen) "Selected" else "Not selected" }) {
                                MouldedSurface(chosen, Modifier.fillMaxSize())
                                AlarmText(label, 10, if(chosen) Color(com.bunnyos.Accent.onBase) else alarmInk)
                            }
                        }
                    }
                }
            }
        }
        "week" -> RoundScreen("Days", onBack = { back() },
            footer = { PrimaryAction("Done", { page = "days" }, Modifier.width(96.dp)) }) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (row in listOf(DayOfWeek.entries.take(4),DayOfWeek.entries.drop(4))) {
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        row.forEach { day ->
                            val selected = day in days
                            val name=day.name.lowercase().replaceFirstChar(Char::uppercase)
                            Box(Modifier.size(34.dp,34.dp)
                                .toggleable(selected, role=Role.Checkbox) { dayMask = dayMask xor (1 shl day.ordinal) }
                                .semantics { contentDescription=name }, contentAlignment=Alignment.Center) {
                                MouldedSurface(selected,Modifier.fillMaxSize())
                                AlarmText(name.take(3),10,if(selected) Color(com.bunnyos.Accent.onBase) else alarmInk)
                            }
                        }
                    }
                }
            }
        }
        "delete" -> RoundScreen("Delete?", onBack = { page = "edit" },
            footer = { PrimaryAction("Delete", { store.delete(draft.id); revision++; page = "list" }, Modifier.width(96.dp)) }) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                AlarmDigits(draft.timeText, Modifier.fillMaxWidth().height(46.dp))
                AlarmText("Remove this alarm?", 13, alarmInk)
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
    Column(Modifier.width(52.dp).fillMaxHeight().focusRequester(focus).onRotaryScrollEvent {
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
        AlarmText(label, 10, if (active) alarmInk else muted)
        AlarmText("%02d".format((value + count - 1) % count), 12, muted.copy(alpha = .4f))
        AlarmDigits("%02d".format(value), Modifier.width(52.dp).height(40.dp), selected = active)
        AlarmText("%02d".format((value + 1) % count), 12, muted.copy(alpha = .4f))
    }
}

@Composable
internal fun AlarmRingingScreen(alarm: Alarm, onSnooze: () -> Unit, onDismiss: () -> Unit) {
    RoundScreen("Wake up!", hero = true, footer = {
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            MouldedPress("Snooze for 5 minutes", onSnooze, Modifier.weight(1f).height(48.dp)) {
                MouldedSurface(false, Modifier.fillMaxSize())
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    AlarmText("Snooze", 11)
                    AlarmText("5 min", 10, muted)
                }
            }
            PrimaryAction("I'm up!", onDismiss, Modifier.width(72.dp))
        }
    }) {
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val compact = maxHeight < 115.dp
            val digitHeight = if (compact) 28.dp else 36.dp
            val characterSize = (maxHeight - digitHeight - 2.dp).coerceAtMost(128.dp)
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                AlarmClockHero(Modifier.size(characterSize), ringing = true, hour = alarm.hour, minute = alarm.minute)
                AlarmDigits(alarm.timeText, Modifier.width(142.dp).height(digitHeight))
            }
        }
    }
}
