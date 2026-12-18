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
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Path
import androidx.compose.runtime.*
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.unit.Density
import androidx.compose.ui.draw.scale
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
internal val LocalAlarmLeave = staticCompositionLocalOf<(Int) -> Unit> { {} }

internal object AlarmPreview {
    var sound by mutableStateOf<AlarmSound?>(null)
        private set
    private var player: MediaPlayer? = null
    private val handler = Handler(Looper.getMainLooper())
    private val timeout = Runnable { stop() }

    /** Plays a sample of [selected]. With [toggle], a second tap on the one that is playing stops it. */
    fun play(context: android.content.Context, selected: AlarmSound, toggle: Boolean = true) {
        val wasPlaying = sound == selected
        stop()
        if (wasPlaying && toggle) return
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

/** The side of the round screen every alarm page is drawn for, so a bigger watch shows the same page, larger. */
private const val DIAL = 192f

/** Draws [content] as on a [DIAL] dp dial whatever the watch, so nothing is cramped or cut by the round edge on a small one. */
@Composable
internal fun AlarmScale(content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val side = minOf(constraints.maxWidth, constraints.maxHeight)
        CompositionLocalProvider(LocalDensity provides Density(side / DIAL, density.fontScale), content = content)
    }
}

/** Every big button, and the height they share. */
private val buttonHeight = 46.dp

@Composable
private fun BigButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, primary: Boolean = true, size: Int = 20) {
    MouldedPress(label, onClick, modifier.height(buttonHeight)) {
        MouldedSurface(primary, Modifier.fillMaxSize())
        AlarmText(label, size, if (primary) Color(com.bunnyos.Accent.onBase) else alarmInk, Modifier.padding(horizontal = 12.dp))
    }
}

/**
 * Sideways swipes inside the alarms: rightwards is [onRight] (back, or the answer before), leftwards [onLeft].
 * With [hold], a leftwards swipe is kept even when it does nothing, so a half-made alarm is not swiped away.
 */
private fun Modifier.swipes(hold: Boolean, onLeft: (() -> Unit)?, onRight: () -> Unit): Modifier = composed {
    val left by rememberUpdatedState(onLeft)
    val right by rememberUpdatedState(onRight)
    pointerInput(hold) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            var dx = 0f
            val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                if (hold || over > 0) { change.consume(); dx = over }
            } ?: return@awaitEachGesture
            val finished = horizontalDrag(drag.id) { dx += it.positionChange().x; it.consume() }
            if (finished && dx > 32.dp.toPx()) right()
            if (finished && dx < -32.dp.toPx()) left?.invoke()
        }
    }
}

/** The crown, one step per notch: +1 clockwise. */
private fun Modifier.crown(notch: Float, onStep: (Int) -> Unit): Modifier = composed {
    val focus = remember { FocusRequester() }
    val step by rememberUpdatedState(onStep)
    var turned by remember { mutableFloatStateOf(0f) }
    val active = LocalAlarmActive.current
    LaunchedEffect(active) { if (active) focus.requestFocus() }
    focusRequester(focus).onRotaryScrollEvent {
        turned += it.verticalScrollPixels
        if (kotlin.math.abs(turned) >= notch) { step(if (turned > 0) 1 else -1); turned = 0f }
        true
    }.focusable()
}

/** One page of the alarms: a title, its answer and one big button, all inside the round edge. The step dots sit below, outside. */
@Composable
private fun Page(
    title: String? = null, action: String? = null, onAction: () -> Unit = {},
    heading: (@Composable () -> Unit)? = null, content: @Composable BoxScope.() -> Unit
) {
    Column(Modifier.fillMaxSize().padding(top = if (title != null || heading != null) 12.dp else 2.dp, bottom = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        if (heading != null) Box(Modifier.height(26.dp), contentAlignment = Alignment.Center) { heading() }
        else if (title != null) AlarmText(title, 20, alarmInk, Modifier.height(26.dp).semantics { heading() })
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center, content = content)
        if (action != null) BigButton(action, onAction, Modifier.width(120.dp))
    }
}

@Composable
private fun StepDots(dot: Int?, modifier: Modifier = Modifier) {
    val at by animateFloatAsState((dot ?: 0).toFloat(), spring(stiffness = 500f), label = "alarm-dot")
    val shown by animateFloatAsState(if (dot != null) 1f else 0f, tween(160), label = "alarm-dots")
    Canvas(modifier.size(40.dp, 8.dp).alpha(shown).semantics { if (dot != null) contentDescription = "Step ${dot + 1} of ${AlarmWizard.DOTS}" }) {
        fun x(i: Float) = center.x + (i - (AlarmWizard.DOTS - 1) / 2f) * 10.dp.toPx()
        for (i in 0 until AlarmWizard.DOTS) drawCircle(muted.copy(alpha = .3f), 2.4.dp.toPx(), Offset(x(i.toFloat()), center.y))
        drawCircle(alarmColon, 3.dp.toPx(), Offset(x(at), center.y))
    }
}

/** A list melts away at the ends it can still scroll past, instead of being cut straight across. */
private fun Modifier.fadeEnds(scroll: ScrollState) = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
    drawContent()
    val fade = 18.dp.toPx()
    if (scroll.value > 0) drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black), 0f, fade), blendMode = BlendMode.DstIn)
    if (scroll.value < scroll.maxValue) drawRect(Brush.verticalGradient(listOf(Color.Black, Color.Transparent), size.height - fade, size.height), blendMode = BlendMode.DstIn)
}

/** The list of alarms: it scrolls under the finger and the crown, and tells the clock stack when it has nowhere left to go. */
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
    // a drag that starts with the list already at that end moves on to the next face, as the crown does
    val leave by rememberUpdatedState(LocalAlarmLeave.current)
    val far = with(LocalDensity.current) { 28.dp.toPx() }
    val edge = remember(far) {
        object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
            var past = 0f
            var moved = false
            override fun onPostScroll(consumed: Offset, available: Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): Offset {
                if (source == androidx.compose.ui.input.nestedscroll.NestedScrollSource.UserInput) {
                    if (consumed.y != 0f) moved = true else past += available.y
                }
                return Offset.Zero
            }
            override suspend fun onPreFling(available: androidx.compose.ui.unit.Velocity): androidx.compose.ui.unit.Velocity {
                if (!moved && past < -far) leave(1) else if (!moved && past > far) leave(-1)
                past = 0f; moved = false
                return androidx.compose.ui.unit.Velocity.Zero
            }
        }
    }
    Column(Modifier.fillMaxSize().fadeEnds(scroll).nestedScroll(edge).verticalScroll(scroll).onRotaryScrollEvent {
        val target = (scroll.value + it.verticalScrollPixels).toInt()
        scope.launch { scroll.scrollTo(target) }
        true
    }.focusRequester(focus).focusable(), horizontalAlignment = Alignment.CenterHorizontally, content = content)
}

private val wizardSaver = listSaver<AlarmWizard, Any>({ it.pack() }, AlarmWizard::unpack)

/** How far into the alarms a step is: going deeper slides in from the right, coming back from the left. */
private val AlarmStep.depth: Int get() = when (this) {
    AlarmStep.LIST -> 0; AlarmStep.EDIT -> 1; AlarmStep.TIME -> 2; AlarmStep.SOUND -> 3
    AlarmStep.REPEAT -> 4; AlarmStep.DAYS -> 5; AlarmStep.DELETE -> 6; AlarmStep.SAVED -> 7
}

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
    var wizard by rememberSaveable(stateSaver = wizardSaver) { mutableStateOf(AlarmWizard.fresh().list()) }
    var error by remember { mutableStateOf<List<String>?>(null) }
    var pendingSave by remember { mutableStateOf<Alarm?>(null) }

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
            go(if (wizard.step == AlarmStep.LIST) wizard else wizard.copy(draft = alarm).saved())
        }.onFailure { error = listOf("That did", "not save") }
    }
    fun persist(alarm: Alarm) {
        error = null
        pendingSave = alarm
        if (alarm.enabled && !canNotify) { error = listOf("Please allow", "notifications"); onRequestNotifications(); return }
        if (alarm.enabled && !store.canSchedule()) { error = listOf("Please allow", "alarms"); onRequestExact(); return }
        commit(alarm)
    }
    /** The big button of a question: on to the next one, or save when it was the last. */
    fun answer() { if (wizard.saves) persist(wizard.draft) else go(wizard.next()) }
    fun turnSound(by: Int): Boolean = wizard.turnSound(by)?.also { wizard = it; AlarmPreview.play(context, it.draft.sound, toggle = false) } != null
    fun turnRepeat(by: Int): Boolean = wizard.turnRepeat(by)?.also { wizard = it } != null

    // leaving puts everything back to the list; an alarm the Friend just set or switched off is shown instead
    LaunchedEffect(active, arrival) {
        if (arrival != null) { clearError(); go(arrival) } else if (!active) { clearError(); go(wizard.list()) }
    }
    LaunchedEffect(canNotify, accessRevision) {
        pendingSave?.let { if (canNotify && store.canSchedule()) commit(it) }
    }
    BackHandler(enabled = active) { back() }
    SideEffect { AlarmNav.onList = !wizard.busy && error == null }
    DisposableEffect(Unit) { onDispose { AlarmPreview.stop(); AlarmNav.onList = true } }

    // the list is where the alarms begin: a sideways swipe there still moves between the apps
    val swipe = if (!wizard.busy && error == null) Modifier else when (wizard.step.takeIf { error == null }) {
        AlarmStep.SOUND -> Modifier.swipes(true, { turnSound(1) }) { if (!turnSound(-1)) back() }
        AlarmStep.REPEAT -> Modifier.swipes(true, { turnRepeat(1) }) { if (!turnRepeat(-1)) back() }
        else -> Modifier.swipes(true, null, ::back)
    }

    AlarmScale {
        Box(Modifier.fillMaxSize().then(swipe)) {
            AlarmPlate(Modifier.fillMaxSize())
            val failed = error
            if (failed != null) Page(action = "Try again", onAction = { pendingSave?.let(::persist) ?: clearError() }) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) { failed.forEach { AlarmText(it, 22, modifier = Modifier.height(30.dp)) } }
            } else AnimatedContent(wizard, Modifier.fillMaxSize(), contentKey = { it.step }, label = "alarm-step", transitionSpec = {
                val from = initialState.step; val to = targetState.step
                if (from == AlarmStep.SAVED || to == AlarmStep.SAVED) {
                    (fadeIn(tween(240, delayMillis = 60)) + scaleIn(tween(300, delayMillis = 60), initialScale = .9f)) togetherWith fadeOut(tween(120))
                } else {
                    val dir = if (to.depth > from.depth) 1 else -1
                    (slideInHorizontally(tween(280, easing = FastOutSlowInEasing)) { dir * it / 4 } + fadeIn(tween(220, delayMillis = 50))) togetherWith
                        (slideOutHorizontally(tween(200, easing = FastOutSlowInEasing)) { -dir * it / 5 } + fadeOut(tween(110)))
                }
            }) { shown ->
                val draft = shown.draft
                when (shown.step) {
                    AlarmStep.LIST -> AlarmList(alarms, canNotify, onRequestNotifications,
                        onNew = { go(AlarmWizard.fresh()) }, onEdit = { go(AlarmWizard.edit(it)) },
                        onSwitch = { alarm, on -> persist(alarm.copy(enabled = on, snoozedUntil = 0)) })
                    AlarmStep.TIME -> Page(action = "OK", onAction = ::answer, heading = { DayPartHeading(draft.hour) }) {
                        var onHour by rememberSaveable { mutableStateOf(true) }
                        Row(Modifier.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                            TimeWheel("Hour", draft.hour, onHour, { onHour = true }, Modifier.weight(1f), { wizard = wizard.turnHour(it) }) { wizard = wizard.turnHour(it) }
                            Canvas(Modifier.size(8.dp, 40.dp)) {
                                for (dy in listOf(-7f, 7f)) drawCircle(alarmColon, 3.dp.toPx(), Offset(center.x, center.y + dy.dp.toPx()))
                            }
                            TimeWheel("Minute", draft.minute, !onHour, { onHour = false }, Modifier.weight(1f), { wizard = wizard.hopMinute(it) }) { wizard = wizard.turnMinute(it) }
                        }
                    }
                    AlarmStep.SOUND -> Page(action = "OK", onAction = ::answer) {
                        val playing = AlarmPreview.sound == draft.sound
                        Carousel(draft.sound.ordinal, AlarmSound.entries.size, draft.sound.label, ::turnSound,
                            tapLabel = if (playing) "Stop ${draft.sound.label}" else "Play ${draft.sound.label}",
                            onTap = { AlarmPreview.play(context, draft.sound) }) { page ->
                            val sound = AlarmSound.entries[page]
                            SoundArt(sound, AlarmPreview.sound == sound)
                        }
                    }
                    AlarmStep.REPEAT -> Page(action = "OK", onAction = ::answer) {
                        val label = AlarmRepeat.entries.getOrNull(shown.repeatPage)?.label ?: "Pick days"
                        Carousel(shown.repeatPage, AlarmRepeat.entries.size + 1, label, ::turnRepeat,
                            tapLabel = if (shown.custom) "Pick days" else null, onTap = { if (wizard.custom) go(wizard.next()) }) { page ->
                            WeekArt(AlarmRepeat.entries.getOrNull(page)?.days ?: draft.days, pick = page == AlarmRepeat.entries.size)
                        }
                    }
                    AlarmStep.DAYS -> Page(action = "OK", onAction = ::answer) {
                        DayPicker(draft.days) { wizard = wizard.toggle(it) }
                    }
                    AlarmStep.SAVED -> {
                        LaunchedEffect(active) { if (active) { delay(2400); if (wizard.step == AlarmStep.SAVED) go(wizard.next()) } }
                        SavedPage(draft) { go(wizard.next()) }
                    }
                    AlarmStep.EDIT -> EditPage(draft, { go(wizard.ask(it)) }) { go(wizard.askDelete()) }
                    AlarmStep.DELETE -> Page("Delete?") {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            AlarmDigits(draft.timeText, Modifier.size(150.dp, 52.dp))
                            Spacer(Modifier.height(14.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                BigButton("Keep", ::back, Modifier.width(78.dp), primary = false, size = 18)
                                BigButton("Delete", { store.delete(draft.id); revision++; go(wizard.list()) }, Modifier.width(86.dp), size = 18)
                            }
                            Spacer(Modifier.height(20.dp))
                        }
                    }
                }
            }
            StepDots(wizard.dot.takeIf { error == null }, Modifier.align(Alignment.BottomCenter).padding(bottom = 3.dp))
        }
    }
}

/** The alarms at a glance: when the next one rings, each alarm with its big switch, and a plus for another. With none, a sleeping bunny and the plus. */
@Composable
private fun AlarmList(
    alarms: List<Alarm>, canNotify: Boolean, onAllow: () -> Unit,
    onNew: () -> Unit, onEdit: (Alarm) -> Unit, onSwitch: (Alarm, Boolean) -> Unit
) {
    if (alarms.isEmpty()) {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            val breath by rememberInfiniteTransition(label = "alarm-sleep").animateFloat(0f, 1f,
                infiniteRepeatable(tween(1900, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "breath")
            Box(Modifier.size(104.dp, 84.dp).clearAndSetSemantics { contentDescription = "No alarms" }, contentAlignment = Alignment.BottomCenter) {
                // asleep on a soft cushion of the system colour, with a z drifting up
                Canvas(Modifier.fillMaxSize()) {
                    drawOval(Brush.verticalGradient(listOf(Color(com.bunnyos.Accent.soft), alarmPink.copy(alpha = .38f))),
                        Offset(size.width * .04f, size.height * .58f), Size(size.width * .92f, size.height * .42f))
                }
                AlarmBunny(Modifier.padding(bottom = 10.dp).size(72.dp).graphicsLayer {
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(.5f, 1f); scaleY = 1f + breath * .035f; scaleX = 1f - breath * .012f
                }, asleep = true)
                AlarmText("z", 18, alarmColon.copy(alpha = .35f + breath * .5f), Modifier.align(Alignment.TopEnd).offset(x = (-8).dp, y = (10 - breath * 6).dp))
            }
            Spacer(Modifier.height(8.dp))
            PlusButton(Modifier.size(72.dp), onNew)
        }
        return
    }
    val zone = java.time.ZoneId.systemDefault()
    val now by produceState(java.time.Instant.now(), alarms) { while (true) { delay(10_000); value = java.time.Instant.now() } }
    val next = alarms.nextToRing(now, zone)
    ScrollBody {
        Spacer(Modifier.height(16.dp))
        Row(Modifier.height(32.dp).clearAndSetSemantics {
            contentDescription = next?.let { "Next alarm ${it.timeText}, ${it.ringsText(now, zone).replaceFirstChar(Char::lowercase)}" } ?: "All alarms are off"
            heading()
        }, verticalAlignment = Alignment.CenterVertically) {
            if (next != null) AlarmClockHero(Modifier.size(28.dp), hour = next.hour, minute = next.minute)
            AlarmText(next?.ringsText(now, zone) ?: "All off", 18, alarmInk)
        }
        Spacer(Modifier.height(4.dp))
        if (!canNotify && alarms.any { it.enabled || it.snoozedUntil > 0 }) BigButton("Allow alarms", onAllow, Modifier.width(150.dp), size = 18)
        alarms.forEach { alarm -> key(alarm.id) { AlarmRow(alarm, now.toEpochMilli(), { onEdit(alarm) }) { onSwitch(alarm, it) } } }
        Spacer(Modifier.height(8.dp))
        PlusButton(Modifier.size(60.dp), onNew)
        Spacer(Modifier.height(28.dp))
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

/** One alarm in the list: its time and days on a card that opens it, and a big switch. An alarm that is off is pale. */
@Composable
private fun AlarmRow(alarm: Alarm, now: Long, onEdit: () -> Unit, onSwitch: (Boolean) -> Unit) {
    val on = alarm.enabled || alarm.snoozedUntil > now
    val fade by animateFloatAsState(if (on) 1f else .42f, tween(200), label = "alarm-row")
    Box(Modifier.size(164.dp, 66.dp)) {
        MouldedSurface(false, Modifier.fillMaxSize(), corner = 22.dp)
        Row(Modifier.fillMaxSize().padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(18.dp)).clickable(role = Role.Button, onClick = onEdit)
                .semantics { contentDescription = "Change alarm ${alarm.timeText}" }.alpha(fade), verticalArrangement = Arrangement.Center) {
                AlarmDigits(alarm.timeText, Modifier.fillMaxWidth().height(34.dp).clearAndSetSemantics {}, alignStart = true, colonColor = alarmInk)
                AlarmText(if (alarm.snoozedUntil > now) "Snoozed" else alarm.repeatText, 16, alarmInk,
                    Modifier.fillMaxWidth().height(20.dp).clearAndSetSemantics {}, align = TextAlign.Start)
            }
            AlarmSwitch(on, Modifier.size(58.dp, 56.dp).toggleable(on, role = Role.Switch, onValueChange = onSwitch)
                .semantics { contentDescription = "Alarm ${alarm.timeText}" }.padding(horizontal = 4.dp))
        }
    }
}

/** Morning, afternoon, evening or night, with a sun or a moon, so 07 and 19 are not mixed up. */
@Composable
private fun DayPartHeading(hour: Int) {
    val part = DayPart.of(hour)
    AnimatedContent(part, label = "alarm-daypart", transitionSpec = {
        (fadeIn(tween(200)) + scaleIn(tween(240), initialScale = .85f)) togetherWith fadeOut(tween(100))
    }) { shown ->
        Row(Modifier.semantics(mergeDescendants = true) { heading() }, verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(22.dp)) {
                val r = size.minDimension
                if (shown.sunny) {
                    for (i in 0 until 8) {
                        val a = i * Math.PI.toFloat() / 4f
                        val dir = Offset(kotlin.math.cos(a), kotlin.math.sin(a))
                        drawLine(brassDeep, center + dir * (r * .34f), center + dir * (r * .46f), r * .09f, StrokeCap.Round)
                    }
                    drawCircle(Brush.radialGradient(listOf(brassLit, brass), center - Offset(r * .06f, r * .08f), r * .3f), r * .24f)
                } else {
                    val moon = Path().apply { addOval(androidx.compose.ui.geometry.Rect(center, r * .36f)) }
                    val bite = Path().apply { addOval(androidx.compose.ui.geometry.Rect(center + Offset(r * .2f, -r * .14f), r * .31f)) }
                    drawPath(Path.combine(PathOperation.Difference, moon, bite), Brush.linearGradient(listOf(Color(0xFFB6A8F0), Color(0xFF7D6FD0))))
                }
            }
            Spacer(Modifier.width(2.dp))
            AlarmText(shown.label, 18, alarmInk)
        }
    }
}

/** Two big digits between an up and a down arrow: tap an arrow ([onTap]), or drag or turn the crown on the lit one ([onStep]). */
@Composable
private fun TimeWheel(label: String, value: Int, active: Boolean, onActivate: () -> Unit, modifier: Modifier, onTap: (Int) -> Unit, onStep: (Int) -> Unit) {
    val focus = remember { FocusRequester() }
    val step by rememberUpdatedState(onStep)
    val tap by rememberUpdatedState(onTap)
    val activate by rememberUpdatedState(onActivate)
    var rotaryRemainder by remember { mutableFloatStateOf(0f) }
    val pageActive = LocalAlarmActive.current
    // the digits give a little under an arrow, towards the way they turn
    val nudge = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    fun kick(dir: Int) { scope.launch { nudge.snapTo(dir * 1f); nudge.animateTo(0f, spring(dampingRatio = .5f, stiffness = 600f)) } }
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
            if (kotlin.math.abs(drag) > 16.dp.toPx()) { step(if (drag < 0) 1 else -1); drag = 0f }
        }
    }.pointerInput(Unit) { detectTapGestures { activate(); (if (it.y < size.height / 2) 1 else -1).let { dir -> tap(dir); kick(dir) } } }
        .semantics {
            contentDescription = label
            stateDescription = value.toString()
            customActions = listOf(CustomAccessibilityAction("Increase $label") { step(1); true },
                CustomAccessibilityAction("Decrease $label") { step(-1); true })
        }) {
        AlarmDigits("%02d".format(value), Modifier.fillMaxSize().padding(vertical = 14.dp).clearAndSetSemantics {}
            .graphicsLayer { translationY = -nudge.value * 4.dp.toPx() }, selected = active)
        val arrow = if (active) alarmMark else muted.copy(alpha = .55f)
        Canvas(Modifier.fillMaxSize()) {
            val w = 9.dp.toPx(); val h = 6.5.dp.toPx(); val edge = 5.dp.toPx()
            for (up in listOf(true, false)) {
                val tip = if (up) edge else size.height - edge
                val base = if (up) tip + h else tip - h
                drawPath(Path().apply { moveTo(center.x - w, base); lineTo(center.x, tip); lineTo(center.x + w, base) },
                    arrow, style = Stroke(3.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}

/**
 * One answer at a time, large: its picture over its name, with an arrow each side while there is another that way.
 * A swipe or the crown turns it too. [onTurn] is asked to move one along (+1 or -1). A tap on the picture is [onTap].
 */
@Composable
private fun Carousel(
    page: Int, pages: Int, label: String, onTurn: (Int) -> Boolean, tapLabel: String?, onTap: () -> Unit,
    art: @Composable (Int) -> Unit
) {
    val turn by rememberUpdatedState(onTurn)
    Column(Modifier.fillMaxSize().crown(56f) { turn(it) }, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            val tap = if (tapLabel == null) Modifier else Modifier.clip(CircleShape)
                .clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClickLabel = tapLabel, onClick = onTap)
            AnimatedContent(page, Modifier.size(100.dp).then(tap), label = "alarm-carousel", contentAlignment = Alignment.Center, transitionSpec = {
                val dir = if (targetState > initialState) 1 else -1
                (slideInHorizontally(spring(dampingRatio = .72f, stiffness = 420f)) { dir * it / 2 } + fadeIn(tween(160)) + scaleIn(tween(220), initialScale = .8f)) togetherWith
                    (slideOutHorizontally(tween(160)) { -dir * it / 2 } + fadeOut(tween(100)))
            }) { shown -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { art(shown) } }
            if (page > 0) TurnArrow(-1, Modifier.align(Alignment.CenterStart)) { turn(-1) }
            if (page < pages - 1) TurnArrow(1, Modifier.align(Alignment.CenterEnd)) { turn(1) }
        }
        AnimatedContent(label, Modifier.height(28.dp), label = "alarm-carousel-name", contentAlignment = Alignment.Center,
            transitionSpec = { fadeIn(tween(160, delayMillis = 60)) togetherWith fadeOut(tween(80)) }) { AlarmText(it, 22, alarmInk, Modifier.height(28.dp).widthIn(max = 150.dp)) }
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun TurnArrow(dir: Int, modifier: Modifier, onClick: () -> Unit) {
    MouldedPress(if (dir > 0) "Next" else "Before", onClick, modifier.padding(horizontal = 4.dp).size(42.dp, 64.dp)) {
        Canvas(Modifier.fillMaxSize()) {
            val w = 6.dp.toPx() * dir; val h = 10.dp.toPx(); val x = center.x - w / 2f - dir * 4.dp.toPx()
            drawPath(Path().apply { moveTo(x, center.y - h); lineTo(x + w, center.y); lineTo(x, center.y + h) },
                muted.copy(alpha = .7f), style = Stroke(4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/** A sound's figure, large, on a disc that glows in the system colour; while its sample plays the glow breathes and a little badge shows the way to stop it. */
@Composable
private fun SoundArt(sound: AlarmSound, playing: Boolean) {
    val pulse by rememberInfiniteTransition(label = "alarm-glow").animateFloat(0f, 1f,
        infiniteRepeatable(tween(520, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "pulse")
    val loud by animateFloatAsState(if (playing) 1f else 0f, tween(200), label = "alarm-loud")
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2f
            val swell = 1f + loud * pulse * .08f
            drawCircle(Brush.radialGradient(listOf(alarmPink.copy(alpha = .5f + loud * .2f), alarmPink.copy(alpha = .22f), alarmPink.copy(alpha = 0f)), center, r * swell), r * swell)
            drawCircle(Brush.linearGradient(listOf(Color.White, Color(com.bunnyos.Accent.soft)), Offset(center.x - r, center.y - r), Offset(center.x + r * .4f, center.y + r)), r * .78f)
            drawCircle(Brush.linearGradient(listOf(Color(com.bunnyos.Accent.lit), Color(com.bunnyos.Accent.shade)), Offset(center.x - r, center.y - r), Offset(center.x + r, center.y + r)),
                r * .78f, style = Stroke(3.dp.toPx()))
        }
        AlarmCharacter(sound, playing, Modifier.size(94.dp).offset(y = (-3).dp))
        // tap to hear: a play mark that turns into a stop mark while the sample sounds
        Box(Modifier.align(Alignment.BottomEnd).padding(end = 6.dp, bottom = 4.dp).size(30.dp)) {
            MouldedSurface(true, Modifier.fillMaxSize(), round = true)
            Canvas(Modifier.fillMaxSize()) {
                val s = size.minDimension; val mark = Color(com.bunnyos.Accent.onBase)
                if (playing) drawRoundRect(mark, center - Offset(s * .12f, s * .12f), Size(s * .24f, s * .24f), androidx.compose.ui.geometry.CornerRadius(s * .05f))
                else drawPath(Path().apply {
                    moveTo(center.x - s * .09f, center.y - s * .15f); lineTo(center.x + s * .16f, center.y); lineTo(center.x - s * .09f, center.y + s * .15f); close()
                }, mark)
            }
        }
    }
}

private val dayOrder = DayOfWeek.entries
private fun DayOfWeek.short() = name.take(3).lowercase().replaceFirstChar(Char::uppercase)

/** The week as a ring of seven little bubbles, Monday at the top, the ringing days filled with the system colour; [pick] puts the pencil of "Pick days" in the middle. */
@Composable
private fun WeekArt(days: Set<DayOfWeek>, pick: Boolean) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        dayOrder.forEachIndexed { i, day ->
            val a = (i * 360.0 / dayOrder.size - 90.0) * Math.PI / 180.0
            Box(Modifier.offset((kotlin.math.cos(a) * 34).dp, (kotlin.math.sin(a) * 34).dp).size(32.dp), contentAlignment = Alignment.Center) {
                MouldedSurface(day in days, Modifier.fillMaxSize(), round = true)
                AlarmText(day.name.take(1), 16, if (day in days) Color(com.bunnyos.Accent.onBase) else alarmInk)
            }
        }
        if (pick) Canvas(Modifier.size(26.dp)) {
            val s = size.minDimension
            drawLine(alarmColon, Offset(s * .3f, s * .7f), Offset(s * .74f, s * .26f), s * .2f, StrokeCap.Round)
            drawLine(alarmInk, Offset(s * .2f, s * .8f), Offset(s * .25f, s * .75f), s * .12f, StrokeCap.Round)
        }
    }
}

/** The seven days as big round buttons, two, three and two, so all of them sit inside the round edge without scrolling. */
@Composable
private fun DayPicker(days: Set<DayOfWeek>, onToggle: (DayOfWeek) -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy((-6).dp)) {
        for (row in listOf(dayOrder.take(2), dayOrder.subList(2, 5), dayOrder.drop(5))) Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            row.forEach { day ->
                val chosen = day in days
                val pop by animateFloatAsState(if (chosen) 1f else .94f, spring(dampingRatio = .45f, stiffness = 500f), label = "alarm-day")
                Box(Modifier.size(48.dp).clip(CircleShape).toggleable(chosen, role = Role.Checkbox) { onToggle(day) }
                    .semantics { contentDescription = day.name.lowercase().replaceFirstChar(Char::uppercase) }, contentAlignment = Alignment.Center) {
                    MouldedSurface(chosen, Modifier.fillMaxSize().scale(pop), round = true)
                    AlarmText(day.short(), 16, if (chosen) Color(com.bunnyos.Accent.onBase) else alarmInk, Modifier.clearAndSetSemantics {})
                }
            }
        }
    }
}

/** The alarm is set: its clock gives a ring, a tick pops on, and it says how long until it rings. A tap moves on. */
@Composable
private fun SavedPage(alarm: Alarm, onDone: () -> Unit) {
    val rings = remember(alarm) { alarm.ringsText(java.time.Instant.now(), java.time.ZoneId.systemDefault()) }
    val tick = remember { Animatable(0f) }
    LaunchedEffect(Unit) { delay(260); tick.animateTo(1f, spring(dampingRatio = .45f, stiffness = 380f)) }
    Column(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClick = onDone)
        .clearAndSetSemantics { contentDescription = "Alarm set for ${alarm.timeText}. ${rings}"; liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(78.dp)) {
            AlarmClockHero(Modifier.fillMaxSize(), ringing = true, hour = alarm.hour, minute = alarm.minute)
            Box(Modifier.align(Alignment.BottomEnd).size(30.dp).scale(tick.value)) {
                MouldedSurface(true, Modifier.fillMaxSize(), round = true)
                Canvas(Modifier.fillMaxSize()) {
                    val s = size.width
                    drawPath(Path().apply { moveTo(s * .32f, s * .52f); lineTo(s * .45f, s * .64f); lineTo(s * .69f, s * .38f) },
                        Color(com.bunnyos.Accent.onBase), style = Stroke(s * .1f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
        }
        AlarmDigits(alarm.timeText, Modifier.size(150.dp, 46.dp))
        AlarmText(rings, 18, alarmInk, Modifier.height(26.dp))
        Spacer(Modifier.height(8.dp))
    }
}

/** A saved alarm's own page: its time, sound and days, each a button that changes just that, and a bin. */
@Composable
private fun EditPage(alarm: Alarm, onAsk: (AlarmStep) -> Unit, onDelete: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(top = 21.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        MouldedPress("Time ${alarm.timeText}", { onAsk(AlarmStep.TIME) }, Modifier.size(140.dp, 54.dp)) {
            MouldedSurface(false, Modifier.fillMaxSize(), corner = 24.dp)
            AlarmDigits(alarm.timeText, Modifier.size(120.dp, 46.dp).clearAndSetSemantics {})
        }
        Row(Modifier.height(54.dp), verticalAlignment = Alignment.CenterVertically) {
            MouldedPress("Sound ${alarm.sound.label}", { onAsk(AlarmStep.SOUND) }, Modifier.size(62.dp, 54.dp)) {
                MouldedSurface(false, Modifier.fillMaxSize(), corner = 20.dp)
                AlarmCharacter(alarm.sound, false, Modifier.size(40.dp))
            }
            MouldedPress("Repeat ${alarm.repeatText}", { onAsk(AlarmStep.REPEAT) }, Modifier.size(104.dp, 54.dp)) {
                MouldedSurface(false, Modifier.fillMaxSize(), corner = 20.dp)
                AlarmText(alarm.repeatText, 17, alarmInk, Modifier.width(88.dp).clearAndSetSemantics {})
            }
        }
        Spacer(Modifier.height(2.dp))
        MouldedPress("Delete", onDelete, Modifier.size(52.dp)) {
            MouldedSurface(false, Modifier.fillMaxSize(), round = true)
            Canvas(Modifier.size(22.dp)) {
                val s = size.minDimension; val ink = Stroke(s * .1f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                drawLine(alarmInk, Offset(s * .14f, s * .26f), Offset(s * .86f, s * .26f), s * .1f, StrokeCap.Round)
                drawLine(alarmInk, Offset(s * .4f, s * .12f), Offset(s * .6f, s * .12f), s * .1f, StrokeCap.Round)
                drawPath(Path().apply { moveTo(s * .25f, s * .3f); lineTo(s * .31f, s * .9f); lineTo(s * .69f, s * .9f); lineTo(s * .75f, s * .3f) }, alarmInk, style = ink)
                drawLine(alarmInk, Offset(s * .5f, s * .46f), Offset(s * .5f, s * .74f), s * .08f, StrokeCap.Round)
            }
        }
    }
}

/** The alarm rings: its clock shaking over "Wake up!", one big answer to stop it and a smaller one for five more minutes. */
@Composable
internal fun AlarmRingingScreen(alarm: Alarm, onSnooze: () -> Unit, onDismiss: () -> Unit) {
    AlarmScale {
        Box(Modifier.fillMaxSize()) {
            AlarmPlate(Modifier.fillMaxSize())
            Column(Modifier.fillMaxSize().padding(top = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                AlarmClockHero(Modifier.size(62.dp), ringing = true, hour = alarm.hour, minute = alarm.minute)
                AlarmText("Wake up!", 22, alarmInk, Modifier.height(26.dp).semantics { heading() })
                Spacer(Modifier.height(2.dp))
                MouldedPress("I'm up!", onDismiss, Modifier.size(140.dp, 50.dp)) {
                    MouldedSurface(true, Modifier.fillMaxSize())
                    AlarmText("I'm up!", 22, Color(com.bunnyos.Accent.onBase))
                }
                MouldedPress("Snooze for 5 minutes", onSnooze, Modifier.size(108.dp, 42.dp)) {
                    MouldedSurface(false, Modifier.fillMaxSize())
                    AlarmText("Snooze", 17, alarmInk, Modifier.clearAndSetSemantics {})
                }
            }
        }
    }
}
