package com.bunnyos.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bunnyos.alarms.*
import com.bunnyos.music.MusicType
import kotlinx.coroutines.flow.first
import kotlin.math.cos
import kotlin.math.sin

internal val settingsInk get() = alarmInk

internal enum class Icon { VOLUME, BLUETOOTH, WIFI, BRIGHTNESS, KEY, HEADPHONES, SPEAKER, TICK, LOCK }

/** One line-drawn picture, in a box of its own size. */
internal fun DrawScope.icon(icon: Icon, color: Color, bars: Int = 3) {
    val s = size.minDimension
    val o = Offset(center.x - s / 2f, center.y - s / 2f)
    fun at(x: Float, y: Float) = o + Offset(x * s, y * s)
    val w = s * .105f
    val line = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round)
    fun path(vararg p: Float, close: Boolean = false) = Path().apply {
        moveTo(at(p[0], p[1]).x, at(p[0], p[1]).y)
        for (i in 2 until p.size step 2) lineTo(at(p[i], p[i + 1]).x, at(p[i], p[i + 1]).y)
        if (close) close()
    }
    fun arc(cx: Float, cy: Float, r: Float, from: Float, sweep: Float, c: Color = color) =
        drawArc(c, from, sweep, false, at(cx - r, cy - r), Size(r * 2 * s, r * 2 * s), style = line)
    fun solid(p: Path) { drawPath(p, color); drawPath(p, color, style = line) }
    when (icon) {
        Icon.VOLUME -> { solid(path(.14f, .4f, .28f, .4f, .46f, .24f, .46f, .76f, .28f, .6f, .14f, .6f, close = true)); arc(.5f, .5f, .18f, -45f, 90f); arc(.5f, .5f, .36f, -45f, 90f) }
        Icon.BLUETOOTH -> drawPath(path(.28f, .32f, .7f, .68f, .5f, .86f, .5f, .14f, .7f, .32f, .28f, .68f), color, style = line)
        Icon.WIFI -> {
            // no bars: not there at all. Nothing is filled, and a stroke through it says so
            val faint = color.copy(alpha = .28f)
            drawCircle(if (bars > 0) color else faint, w * .8f, at(.5f, .78f))
            for (i in 1..3) arc(.5f, .78f, .05f + i * .175f, 225f, 90f, if (i <= bars) color else faint)
            if (bars <= 0) drawLine(color, at(.2f, .2f), at(.8f, .82f), w, StrokeCap.Round)
        }
        Icon.BRIGHTNESS -> { drawCircle(color, s * .17f, at(.5f, .5f)); for (i in 0 until 8) { val a = i * Math.PI.toFloat() / 4f; drawLine(color, at(.5f + cos(a) * .32f, .5f + sin(a) * .32f), at(.5f + cos(a) * .42f, .5f + sin(a) * .42f), w, StrokeCap.Round) } }
        Icon.KEY -> { drawCircle(color, s * .17f, at(.32f, .5f), style = line); drawPath(path(.49f, .5f, .88f, .5f, .88f, .66f), color, style = line); drawLine(color, at(.7f, .5f), at(.7f, .62f), w, StrokeCap.Round) }
        Icon.HEADPHONES -> { arc(.5f, .54f, .34f, 180f, 180f); for (x in listOf(.1f, .7f)) drawRoundRect(color, at(x, .52f), Size(s * .2f, s * .32f), CornerRadius(s * .08f)) }
        Icon.SPEAKER -> { drawRoundRect(color, at(.26f, .1f), Size(s * .48f, s * .8f), CornerRadius(s * .12f), style = line); drawCircle(color, s * .12f, at(.5f, .62f)); drawCircle(color, w * .6f, at(.5f, .3f)) }
        Icon.TICK -> drawPath(path(.22f, .54f, .42f, .72f, .78f, .3f), color, style = line)
        Icon.LOCK -> { drawRoundRect(color, at(.22f, .44f), Size(s * .56f, s * .42f), CornerRadius(s * .1f)); arc(.5f, .4f, .17f, 180f, 180f) }
    }
}

@Composable
internal fun IconBadge(icon: Icon, side: Dp = 32.dp, on: Boolean = true, bars: Int = 3) = Canvas(Modifier.size(side)) {
    // the badge sits on a card, so its resting look is in the card's ink
    drawCircle(if (on) com.bunnyos.Ground.candyColor else com.bunnyos.alarms.cardInk.copy(alpha = .22f))
    val k = .62f
    inset(size.width * (1 - k) / 2f, size.height * (1 - k) / 2f) { icon(icon, if (on) Color(com.bunnyos.Candy.ink(com.bunnyos.Ground.candy)) else com.bunnyos.alarms.cardInk, bars) }
}

private inline fun DrawScope.inset(dx: Float, dy: Float, crossinline block: DrawScope.() -> Unit) {
    drawContext.transform.inset(dx, dy, dx, dy); block(); drawContext.transform.inset(-dx, -dy, -dx, -dy)
}

internal val rowWidth = 156.dp

private val rowHeight = 54.dp

/** [name] at [size] in one or two lines no wider than [room]. The text never shrinks. */
@Composable
private fun nameLines(name: String, size: Int, room: Dp): List<String> {
    MusicType.load(LocalContext.current)
    val density = LocalDensity.current
    return remember(name, size, room, density) {
        with(density) { NameLogic.lines(name, (room - 2.dp).toPx() - 1f) { MusicType.width(it, size.sp.toPx()) } }
    }
}

/** From one line of a name to the next. */
@Composable
private fun linePitch(size: Int): Dp = with(LocalDensity.current) { (size * 1.2f).sp.toDp() }

/** One thing in a list: picture, words, and a switch or a small picture when there is something to show. A long name makes it taller. */
@Composable
internal fun SettingsRow(
    label: String, icon: Icon, onClick: () -> Unit, switch: Boolean? = null, mark: Icon? = null, lit: Boolean = true, bars: Int = 3, busy: Boolean = false,
) {
    val side = 12.dp; val badge = 32.dp; val gap = 8.dp; val switchWidth = 40.dp; val markSide = 20.dp; val endGap = 4.dp
    // the small picture is drawn well inside its box, so the box needs no gap of its own and the words get the room
    val edge = if (mark != null) 8.dp else side
    val end = (if (switch != null) endGap + switchWidth else 0.dp) + (if (mark != null) markSide else 0.dp)
    val lines = nameLines(label, 17, rowWidth - side - edge - badge - gap - end)
    val pitch = linePitch(17)
    MouldedPress(label, onClick, Modifier.size(rowWidth, rowHeight + pitch * (lines.size - 1)).semantics { if (switch != null) stateDescription = if (switch) "On" else "Off" }) {
        MouldedSurface(false, Modifier.fillMaxSize(), corner = 24.dp)
        Row(Modifier.fillMaxSize().padding(start = side, end = edge), verticalAlignment = Alignment.CenterVertically) {
            IconBadge(icon, badge, on = lit, bars = bars)
            Spacer(Modifier.width(gap))
            Column(Modifier.weight(1f).clearAndSetSemantics {}) {
                lines.forEach { AlarmText(it, 17, com.bunnyos.alarms.cardInk, Modifier.fillMaxWidth().height(pitch), TextAlign.Start) }
            }
            if (switch != null) { Spacer(Modifier.width(endGap)); AlarmSwitch(switch, Modifier.size(switchWidth, 30.dp).graphicsLayerAlpha(if (busy) .5f else 1f)) }
            if (mark != null) Canvas(Modifier.size(markSide)) { icon(mark, com.bunnyos.alarms.cardInk) }
        }
    }
}

private fun Modifier.graphicsLayerAlpha(a: Float) = this.then(Modifier.drawWithContent {
    if (a >= 1f) drawContent() else { drawContext.canvas.saveLayer(androidx.compose.ui.geometry.Rect(Offset.Zero, size), Paint().apply { alpha = a }); drawContent(); drawContext.canvas.restore() }
})

@Composable
internal fun SettingsButton(label: String, primary: Boolean = true, width: Dp = 132.dp, onClick: () -> Unit) =
    MouldedPress(label, onClick, Modifier.size(width, 48.dp)) {
        MouldedSurface(primary, Modifier.fillMaxSize())
        AlarmText(label, 18, if (primary) Color(com.bunnyos.Candy.ink(com.bunnyos.Ground.candy)) else com.bunnyos.alarms.cardInk, Modifier.padding(horizontal = 12.dp))
    }

/** Short lines of words, one under the other. A long name among them takes two. */
@Composable
internal fun Words(vararg lines: String, size: Int = 18) = Column(horizontalAlignment = Alignment.CenterHorizontally) {
    lines.forEach { words ->
        val parts = nameLines(words, size, 160.dp)
        Column(Modifier.clearAndSetSemantics { contentDescription = words }, horizontalAlignment = Alignment.CenterHorizontally) {
            parts.forEach { AlarmText(it, size, settingsInk, Modifier.widthIn(max = 160.dp).height(if (parts.size > 1) linePitch(size) else (size * 1.45f).dp)) }
        }
    }
}

/** A row of bubbles that fill up to [level]. */
@Composable
internal fun Bubbles(level: Int, steps: Int, modifier: Modifier) = Canvas(modifier) {
    val gap = size.width / steps
    for (i in 0 until steps) {
        val c = Offset(gap * (i + .5f), center.y); val r = gap * (.27f + .035f * i)
        // an empty bubble is the ground's own resting shade, never ink let down into it (that turned light colours tan)
        val rest = Color(com.bunnyos.alarms.restColour(com.bunnyos.Ground.colour))
        drawCircle(if (i < level) com.bunnyos.Ground.candyColor else rest.copy(alpha = .45f), r, c)
        drawCircle(rest.copy(alpha = .8f), r, c, style = Stroke(1.dp.toPx()))
    }
}

@Composable
internal fun Sign(label: String, plus: Boolean, enabled: Boolean, onClick: () -> Unit) =
    MouldedPress(label, { if (enabled) onClick() }, Modifier.size(64.dp)) {
        MouldedSurface(enabled, Modifier.fillMaxSize(), round = true)
        Canvas(Modifier.size(20.dp)) {
            val c = if (enabled) Color(com.bunnyos.Candy.ink(com.bunnyos.Ground.candy)) else com.bunnyos.alarms.cardInk.copy(alpha = .4f)
            val w = 4.dp.toPx(); val a = size.width * .36f
            drawLine(c, center - Offset(a, 0f), center + Offset(a, 0f), w, StrokeCap.Round)
            if (plus) drawLine(c, center - Offset(0f, a), center + Offset(0f, a), w, StrokeCap.Round)
        }
    }

private fun Modifier.fadeEnds(scroll: ScrollState) = drawWithContent {
    drawContext.canvas.saveLayer(androidx.compose.ui.geometry.Rect(Offset.Zero, size), Paint())
    drawContent()
    val fade = 20.dp.toPx()
    if (scroll.value > 0) drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black), 0f, fade), blendMode = BlendMode.DstIn)
    if (scroll.value < scroll.maxValue) drawRect(Brush.verticalGradient(listOf(Color.Black, Color.Transparent), size.height - fade, size.height), blendMode = BlendMode.DstIn)
    drawContext.canvas.restore()
}

/** Turns the page when a drag finds the list already at its end. */
@Composable
private fun Modifier.turnsAtEnds(): Modifier {
    val enough = with(LocalDensity.current) { 18.dp.toPx() }
    val turn = remember(enough) { EndTurn(enough) }
    val watch = remember(turn) {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput) turn.drag(consumed.y, available.y)
                return Offset.Zero
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                turn.end().let { if (it != 0) SettingsNav.turn(it) }
                return Velocity.Zero
            }
        }
    }
    return nestedScroll(watch).pointerInput(turn) {
        awaitEachGesture { awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial); turn.start() }
    }
}

/** Scrolls its list, once, to where this and the [below] under it can be seen. */
@Composable
internal fun Reveal(below: Dp = 52.dp, content: @Composable () -> Unit) {
    val view = remember { BringIntoViewRequester() }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val clear = with(LocalDensity.current) { below.toPx() }
    LaunchedEffect(Unit) {
        val placed = snapshotFlow { size }.first { it != IntSize.Zero }
        view.bringIntoView(androidx.compose.ui.geometry.Rect(0f, 0f, placed.width.toFloat(), placed.height + clear))
    }
    Box(Modifier.onSizeChanged { size = it }.bringIntoViewRequester(view)) { content() }
}

/** A page that scrolls under the finger and the crown: its title, then [content], clear of the round edge at both ends. */
@Composable
internal fun SettingsList(title: String, active: Boolean, end: Dp = 52.dp, content: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    val notch = with(LocalDensity.current) { 46.dp.toPx() }
    LaunchedEffect(active) {
        if (active) SettingsNav.crown.collect { dir -> scroll.scrollTo((scroll.value + dir * notch).toInt()) }
    }
    Column(Modifier.fillMaxSize().turnsAtEnds().fadeEnds(scroll).verticalScroll(scroll), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(20.dp))
        AlarmText(title, 21, settingsInk, Modifier.widthIn(max = 124.dp).semantics { heading() })
        Spacer(Modifier.height(8.dp))
        content()
        Spacer(Modifier.height(end))
    }
}

/** One message and what to do about it, in the middle of the dial. */
@Composable
internal fun SettingsMessage(icon: Icon, vararg lines: String, action: String? = null, second: String? = null, onSecond: () -> Unit = {}, onAction: () -> Unit = {}) {
    // two buttons, or a button under a long name, need the room, so the picture gives some up
    val tight = second != null || (action != null && lines.any { nameLines(it, 18, 160.dp).size > 1 })
    Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
        IconBadge(icon, if (tight) 30.dp else 40.dp)
        Spacer(Modifier.height(if (tight) 4.dp else 8.dp))
        Words(*lines)
        if (action != null) { Spacer(Modifier.height(if (tight) 10.dp else 14.dp)); SettingsButton(action, onClick = onAction) }
        if (second != null) SettingsButton(second, primary = false, width = 104.dp, onClick = onSecond)
    }
}
