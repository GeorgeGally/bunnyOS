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
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Path
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.DayOfWeek
import kotlinx.coroutines.delay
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
private fun PrimaryAction(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    MouldedPress(label, onClick, modifier.height(48.dp).widthIn(min = 72.dp)) {
        MouldedSurface(true, Modifier.fillMaxSize())
        AlarmText(label, 13, Color(com.bunnyos.Accent.onBase), Modifier.padding(horizontal = 14.dp))
    }
}

/** The ringing screen's frame: a heading, the clock, and the two answers. */
@Composable
private fun RoundScreen(title: String, footer: @Composable () -> Unit, content: @Composable BoxScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        AlarmPlate(Modifier.fillMaxSize())
        val contentWidth = (maxWidth - 40.dp).coerceAtMost(184.dp)
        Column(Modifier.fillMaxSize().padding(top = 8.dp, bottom = maxHeight * .06f), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.width(52.dp).height(32.dp), contentAlignment = Alignment.Center) { AlarmText(title, 13, alarmInk, Modifier.fillMaxWidth()) }
            Box(Modifier.width(contentWidth).weight(1f), contentAlignment = Alignment.Center, content = content)
            Box(Modifier.height(48.dp).width(144.dp), contentAlignment = Alignment.Center) { footer() }
        }
    }
}

/** Sideways swipes inside the alarms: rightwards goes back a step. With [hold], leftwards is kept too, so a half-made alarm is not swiped away. */
private fun Modifier.swipeBack(hold: Boolean, onBack: () -> Unit): Modifier = composed {
    val back by rememberUpdatedState(onBack)
    pointerInput(hold) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            var dx = 0f
            val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                if (hold || over > 0) { change.consume(); dx = over }
            } ?: return@awaitEachGesture
            val finished = horizontalDrag(drag.id) { dx += it.positionChange().x; it.consume() }
            if (finished && dx > 32.dp.toPx()) back()
        }
    }
}

/** One question: a title, its answer, one big button, and how far along we are. All of it stays inside the round edge. */
@Composable
private fun StepScreen(
    title: String?, dot: Int?, modifier: Modifier = Modifier,
    action: String? = null, onAction: () -> Unit = {}, gap: Dp = 8.dp, content: @Composable BoxScope.() -> Unit
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        AlarmPlate(Modifier.fillMaxSize())
        val side = maxWidth * .09f
        Column(Modifier.fillMaxSize().padding(top = maxHeight * .08f, bottom = maxHeight * .04f), horizontalAlignment = Alignment.CenterHorizontally) {
            if (title != null) AlarmText(title, 20, alarmInk, Modifier.height(with(LocalDensity.current) { 25.sp.toDp() }).semantics { heading() })
            Box(Modifier.fillMaxWidth().weight(1f).padding(horizontal = side), contentAlignment = Alignment.Center, content = content)
            if (action != null) {
                Spacer(Modifier.height(gap))
                BigButton(action, onAction, Modifier.width(118.dp))
            }
            StepDots(dot)
        }
    }
}

@Composable
private fun StepDots(dot: Int?) {
    Canvas(Modifier.size(40.dp, 8.dp).semantics { if (dot != null) contentDescription = "Step ${dot + 1} of ${AlarmWizard.DOTS}" }) {
        if (dot != null) for (i in 0 until AlarmWizard.DOTS) {
            val x = center.x + (i - (AlarmWizard.DOTS - 1) / 2f) * 9.dp.toPx()
            drawCircle(if (i == dot) alarmPink else muted.copy(alpha = .3f), (if (i == dot) 2.8f else 2.2f).dp.toPx(), Offset(x, center.y))
        }
    }
}

/** One answer in a list, and every big button. */
private val rowHeight = 46.dp

@Composable
private fun BigButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, primary: Boolean = true, size: Int = 20) {
    MouldedPress(label, onClick, modifier.height(rowHeight)) {
        MouldedSurface(primary, Modifier.fillMaxSize())
        AlarmText(label, size, if (primary) Color(com.bunnyos.Accent.onBase) else alarmInk, Modifier.padding(horizontal = 12.dp))
    }
}

/** A full-width answer; the chosen one is filled with the accent. */
@Composable
private fun Chip(label: String, chosen: Boolean, onClick: () -> Unit) {
    BigButton(label, onClick, Modifier.fillMaxWidth().semantics { selected = chosen }, primary = chosen, size = 18)
}

/** A list melts away at the ends it can still scroll past, instead of being cut straight across. */
private fun Modifier.fadeEnds(scroll: ScrollState) = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
    drawContent()
    val fade = 16.dp.toPx()
    if (scroll.value > 0) drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black), 0f, fade), blendMode = BlendMode.DstIn)
    if (scroll.value < scroll.maxValue) drawRect(Brush.verticalGradient(listOf(Color.Black, Color.Transparent), size.height - fade, size.height), blendMode = BlendMode.DstIn)
}

/** A list that opens with [start] scrolled off the top, so the current answer is in sight. */
@Composable
private fun ScrollBody(start: Dp = 0.dp, content: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState(with(LocalDensity.current) { start.roundToPx() })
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
        Column(Modifier.fillMaxSize().fadeEnds(scroll).verticalScroll(scroll).onRotaryScrollEvent {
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

private val wizardSaver = listSaver<AlarmWizard, Any>({ it.pack() }, AlarmWizard::unpack)

@Composable
internal fun AlarmScreen(
    canNotify: Boolean, accessRevision: Int, arrival: AlarmWizard?, onRequestNotifications: () -> Unit,
    onRequestExact: () -> Unit, onClose: () -> Unit
) {
    val context = LocalContext.current
    val active = LocalAlarmActive.current
    val store = remember { AlarmStore(context) }
    var revision by remember { mutableIntStateOf(0) }
    val outside = AlarmNav.external
    val alarms = remember(revision, outside, active) { store.all().sortedWith(compareBy({ it.hour }, { it.minute })) }
    var wizard by rememberSaveable(stateSaver = wizardSaver) { mutableStateOf(AlarmWizard.fresh()) }
    var error by remember { mutableStateOf<List<String>?>(null) }
    var pendingSave by remember { mutableStateOf<Alarm?>(null) }
    val draft = wizard.draft

    fun go(to: AlarmWizard) { AlarmPreview.stop(); wizard = to }
    fun clearError() { pendingSave = null; error = null }
    fun back() {
        if (error != null) { clearError(); return }
        wizard.back()?.let(::go) ?: onClose()
    }
    fun commit(alarm: Alarm) {
        runCatching { store.save(alarm) }.onSuccess {
            clearError(); revision++
            // a switch in the list saves too, and stays where it is
            go(if (wizard.step == AlarmStep.LIST) wizard else wizard.saved())
        }.onFailure { error = listOf("That did", "not save") }
    }
    fun persist(alarm: Alarm) {
        error = null
        pendingSave = alarm
        if (alarm.enabled && !canNotify) { error = listOf("Please allow", "notifications"); onRequestNotifications(); return }
        if (alarm.enabled && !store.canSchedule()) { error = listOf("Please allow", "alarms"); onRequestExact(); return }
        commit(alarm)
    }
    // leaving puts everything back to New alarm; an alarm the Friend just set or switched off is shown instead
    LaunchedEffect(active, arrival) {
        if (arrival != null) { clearError(); go(arrival) } else if (!active) { clearError(); go(AlarmWizard.fresh()) }
    }
    LaunchedEffect(canNotify, accessRevision) {
        pendingSave?.let { if (canNotify && store.canSchedule()) commit(it) }
    }
    BackHandler(enabled = active) { back() }
    SideEffect { AlarmNav.onList = !wizard.busy && error == null }
    DisposableEffect(Unit) { onDispose { AlarmPreview.stop(); AlarmNav.onList = true } }

    val swipe = Modifier.swipeBack(hold = wizard.busy || error != null, onBack = ::back)
    // New alarm is where the alarms begin: a sideways swipe there still moves between the apps
    val screen = if (wizard.step == AlarmStep.NEW && !wizard.editing && error == null) Modifier else swipe

    error?.let { lines ->
        StepScreen(null, null, screen, action = "Try again", onAction = { pendingSave?.let(::persist) ?: clearError() }) {
            Column(Modifier.padding(top = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) { lines.forEach { AlarmText(it, 20, modifier = Modifier.height(30.dp)) } }
        }
        return
    }
    when (wizard.step) {
        AlarmStep.NEW -> if (wizard.editing) StepScreen(null, null, screen) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                AlarmDigits(draft.timeText, Modifier.width(140.dp).height(60.dp))
                Spacer(Modifier.height(4.dp))
                BigButton("Change", { go(wizard.next()) }, Modifier.width(140.dp))
                Spacer(Modifier.height(2.dp))
                BigButton("Delete", { go(wizard.askDelete()) }, Modifier.width(124.dp), primary = false)
            }
        } else StepScreen("New alarm", wizard.dot, screen) {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                BoxWithConstraints(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    PlusButton(Modifier.size(minOf(maxHeight, 104.dp))) { go(wizard.next()) }
                }
                if (alarms.isNotEmpty()) BigButton("My alarms", { go(wizard.list()) }, Modifier.width(134.dp), primary = false, size = 18)
            }
        }
        AlarmStep.TIME -> StepScreen("Time", wizard.dot, screen, "Next", { go(wizard.next()) }) {
            var onHour by rememberSaveable { mutableStateOf(true) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TimeWheel("Hour", draft.hour, onHour, { onHour = true }, Modifier.weight(1f)) { wizard = wizard.turnHour(it) }
                Canvas(Modifier.size(8.dp, 40.dp)) {
                    for (dy in listOf(-7f, 7f)) drawCircle(alarmColon, 3.dp.toPx(), Offset(center.x, center.y + dy.dp.toPx()))
                }
                TimeWheel("Minute", draft.minute, !onHour, { onHour = false }, Modifier.weight(1f)) { wizard = wizard.turnMinute(it) }
            }
        }
        AlarmStep.SOUND -> StepScreen("Sound", wizard.dot, screen, "Next", { go(wizard.next()) }, gap = 3.dp) {
            ScrollBody(rowHeight * draft.sound.ordinal) {
                AlarmSound.entries.forEach { sound ->
                    SoundRow(sound, sound == draft.sound) { wizard = wizard.choose(sound); AlarmPreview.play(context, sound) }
                }
            }
        }
        AlarmStep.REPEAT -> StepScreen("Repeat", wizard.dot, screen, "Done", { persist(draft) }, gap = 3.dp) {
            val chosen = AlarmRepeat.of(draft.days)
            ScrollBody(rowHeight * (chosen?.ordinal ?: AlarmRepeat.entries.size)) {
                AlarmRepeat.entries.forEach { repeat -> Chip(repeat.label, repeat == chosen) { wizard = wizard.choose(repeat) } }
                Chip("Pick days", chosen == null) { go(wizard.pickDays()) }
            }
        }
        AlarmStep.DAYS -> StepScreen("Days", wizard.dot, screen, "Done", { persist(draft) }, gap = 3.dp) {
            ScrollBody {
                DayOfWeek.entries.chunked(3).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                        row.forEach { day -> DayChip(day, day in draft.days) { wizard = wizard.toggle(day) } }
                    }
                }
            }
        }
        AlarmStep.SAVED -> {
            LaunchedEffect(active) { if (active) { delay(2200); go(wizard.next()) } }
            val time = "%d:%02d".format(draft.hour, draft.minute)
            StepScreen(null, null, screen.clickable(remember { MutableInteractionSource() }, null) { go(wizard.next()) }) {
                Column(Modifier.clearAndSetSemantics { contentDescription = "Alarm set for $time"; liveRegion = LiveRegionMode.Polite },
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    AlarmClockHero(Modifier.size(84.dp), ringing = true, hour = draft.hour, minute = draft.minute)
                    Spacer(Modifier.height(4.dp))
                    AlarmText("Alarm set", 24)
                    AlarmText("for $time", 24, modifier = Modifier.offset(y = (-8).dp))
                }
            }
        }
        AlarmStep.LIST -> StepScreen("My alarms", null, screen) {
            ScrollBody {
                Spacer(Modifier.height(4.dp))
                if (!canNotify && alarms.any { it.enabled || it.snoozedUntil > 0 }) Chip("Allow alarms", true, onRequestNotifications)
                alarms.forEach { alarm ->
                    AlarmRow(alarm, { go(AlarmWizard.edit(alarm)) }) { persist(alarm.copy(enabled = it, snoozedUntil = 0)) }
                }
                Spacer(Modifier.height(10.dp))
                BigButton("New alarm", { go(AlarmWizard.fresh().next()) }, Modifier.fillMaxWidth(), size = 18)
                Spacer(Modifier.height(28.dp))
            }
        }
        AlarmStep.DELETE -> StepScreen("Delete?", null, screen, "Delete", {
            store.delete(draft.id); revision++
            go(if (alarms.size > 1) wizard.list() else AlarmWizard.fresh())
        }) {
            AlarmDigits(draft.timeText, Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun PlusButton(modifier: Modifier, onClick: () -> Unit) {
    MouldedPress("New alarm", onClick, modifier) {
        MouldedSurface(true, Modifier.fillMaxSize(), round = true)
        Canvas(Modifier.fillMaxSize()) {
            val arm = size.minDimension * .17f
            val stroke = size.minDimension * .085f
            val color = Color(com.bunnyos.Accent.onBase)
            drawLine(color, center - Offset(arm, 0f), center + Offset(arm, 0f), stroke, StrokeCap.Round)
            drawLine(color, center - Offset(0f, arm), center + Offset(0f, arm), stroke, StrokeCap.Round)
        }
    }
}

@Composable
private fun SoundRow(sound: AlarmSound, chosen: Boolean, onClick: () -> Unit) {
    val name = sound.name.lowercase().replaceFirstChar(Char::uppercase)
    Row(Modifier.fillMaxWidth().height(rowHeight).clip(CircleShape)
        .selectable(chosen, role = Role.RadioButton, onClick = onClick).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        AlarmCharacter(sound, AlarmPreview.sound == sound, Modifier.size(38.dp))
        Spacer(Modifier.width(6.dp))
        AlarmText(name, 18, alarmInk, Modifier.weight(1f), align = TextAlign.Start)
        Canvas(Modifier.size(24.dp)) {
            if (chosen) {
                drawCircle(alarmPink)
                val s = size.width
                drawPath(Path().apply { moveTo(s * .29f, s * .52f); lineTo(s * .44f, s * .67f); lineTo(s * .72f, s * .36f) },
                    Color(com.bunnyos.Accent.onBase), style = Stroke(s * .11f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}

@Composable
private fun DayChip(day: DayOfWeek, chosen: Boolean, onClick: () -> Unit) {
    val name = day.name.lowercase().replaceFirstChar(Char::uppercase)
    Box(Modifier.size(51.dp, 48.dp).toggleable(chosen, role = Role.Checkbox) { onClick() }
        .semantics { contentDescription = name }, contentAlignment = Alignment.Center) {
        MouldedSurface(chosen, Modifier.fillMaxSize())
        AlarmText(name.take(3), 16, if (chosen) Color(com.bunnyos.Accent.onBase) else alarmInk)
    }
}

@Composable
private fun AlarmRow(alarm: Alarm, onEdit: () -> Unit, onSwitch: (Boolean) -> Unit) {
    val now = System.currentTimeMillis()
    val on = alarm.enabled || alarm.snoozedUntil > now
    val schedule = when {
        alarm.snoozedUntil > now -> "Snoozed"
        alarm.days.isEmpty() && alarm.enabled -> alarm.ringsText(java.time.Instant.now(), java.time.ZoneId.systemDefault())
            .removePrefix("Rings ").replaceFirstChar(Char::uppercase)
        else -> alarm.repeatText
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onEdit)
        .semantics { contentDescription = "Edit alarm ${alarm.timeText}" }.padding(start = 8.dp, bottom = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AlarmDigits(alarm.timeText, Modifier.weight(1f).height(44.dp).alpha(if (on) 1f else .38f), alignStart = true, colonColor = alarmInk)
            AlarmSwitch(on, Modifier.size(48.dp).toggleable(on, role = Role.Switch, onValueChange = onSwitch)
                .semantics { contentDescription = "Alarm ${alarm.timeText}" })
        }
        AlarmText(schedule, 16, alarmInk, Modifier.fillMaxWidth().alpha(if (on) 1f else .38f), align = TextAlign.Start)
    }
}

/** Two big digits between an up and a down arrow: tap an arrow, drag, or turn the crown on the lit one. */
@Composable
private fun TimeWheel(label: String, value: Int, active: Boolean, onActivate: () -> Unit, modifier: Modifier, onStep: (Int) -> Unit) {
    val focus = remember { FocusRequester() }
    val step by rememberUpdatedState(onStep)
    val activate by rememberUpdatedState(onActivate)
    var rotaryRemainder by remember { mutableFloatStateOf(0f) }
    val pageActive = LocalAlarmActive.current
    LaunchedEffect(active, pageActive) { if (active && pageActive) focus.requestFocus() }
    Box(modifier.fillMaxHeight().focusRequester(focus).onRotaryScrollEvent {
        rotaryRemainder += it.verticalScrollPixels
        if (kotlin.math.abs(rotaryRemainder) >= 24) {
            step(if (rotaryRemainder > 0) 1 else -1); rotaryRemainder = 0f
        }
        true
    }.focusable().pointerInput(Unit) {
        var drag = 0f
        detectVerticalDragGestures(onDragStart = { activate(); drag = 0f }) { change, dy ->
            change.consume(); drag += dy
            if (kotlin.math.abs(drag) > 18.dp.toPx()) { step(if (drag < 0) 1 else -1); drag = 0f }
        }
    }.pointerInput(Unit) { detectTapGestures { activate(); step(if (it.y < size.height / 2) 1 else -1) } }
        .semantics {
            contentDescription = label
            stateDescription = value.toString()
            customActions = listOf(CustomAccessibilityAction("Increase $label") { step(1); true },
                CustomAccessibilityAction("Decrease $label") { step(-1); true })
        }) {
        AlarmDigits("%02d".format(value), Modifier.fillMaxSize().clearAndSetSemantics {}, selected = active)
        Canvas(Modifier.fillMaxSize()) {
            val w = 7.dp.toPx(); val h = 5.dp.toPx(); val edge = 3.dp.toPx()
            for (up in listOf(true, false)) {
                val tip = if (up) edge else size.height - edge
                val base = if (up) tip + h else tip - h
                drawPath(Path().apply { moveTo(center.x - w, base); lineTo(center.x, tip); lineTo(center.x + w, base) },
                    muted, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}

@Composable
internal fun AlarmRingingScreen(alarm: Alarm, onSnooze: () -> Unit, onDismiss: () -> Unit) {
    RoundScreen("Wake up!", footer = {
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
