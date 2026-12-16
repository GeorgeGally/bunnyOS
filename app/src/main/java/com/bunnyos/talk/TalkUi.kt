package com.bunnyos.talk

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bunnyos.friends.ToyButton
import com.bunnyos.friends.backArrow
import com.bunnyos.friends.plum
import com.bunnyos.music.MusicType
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

internal enum class TalkMode { SETUP_NEEDED, PAIR, CODE, HOME, INBOX }

internal data class TalkUi(
    val mode: TalkMode = TalkMode.HOME,
    val recording: Boolean = false,
    val away: Boolean = false,
    val levels: List<Float> = emptyList(),
    val elapsed: Float = 0f,
    /** Seconds since the last note was sent, or -1 when none is in its undo window. */
    val sentAgo: Float = -1f,
    val pending: Int = 0,
    val failed: Int = 0,
    val unread: TalkNote? = null,
    val hasNotes: Boolean = false,
    val playing: Boolean = false,
    /** 0..1 through the note that is playing, or -1 when none is. */
    val progress: Float = -1f,
    val playingId: String? = null,
    val code: String = "",
    val codeLeft: Float = 1f,
    val status: String = "",
    val notes: List<TalkNote> = emptyList(),
    val deleteNote: String? = null,
    val busy: Boolean = false,
    val error: Boolean = false,
    val unreadCount: Int = 0,
    /** 0..1 hop of the peeking bubble at the bottom edge. */
    val peekLift: Float = 0f,
    /** Always-on display: dim, no orange, the grille still. */
    val ambient: Boolean = false,
)

internal class TalkActions(
    val undo: () -> Unit = {},
    val playUnread: () -> Unit = {}, val openInbox: () -> Unit = {}, val closeInbox: () -> Unit = {},
    val discardFailed: () -> Unit = {}, val pair: () -> Unit = {}, val cancelPair: () -> Unit = {},
    val playNote: (TalkNote) -> Unit = {}, val askDelete: (TalkNote) -> Unit = {}, val confirmDelete: (TalkNote) -> Unit = {},
)

private val cream = Color(0xFFFAF3E8)
private val creamDeep = Color(0xFFF1E4D3)
private val ink = Color(0xFF674557)
private val soft = Color(0xFF9A8691)
private val mumPink = Color(0xFFF2B6CE)
private val dadBlue = Color(0xFFB4D4EA)
private val record = Color(0xFFF59CB6)
private val recordDeep = Color(0xFFE56F91)
private val mint = Color(0xFFBFE0C6)

@Composable private fun fredoka(): FontFamily {
    val context = LocalContext.current
    return remember { FontFamily(Font("fonts/Fredoka.ttf", context.assets, FontWeight.SemiBold)) }
}
@Composable private fun Soft(value: String, size: Int, color: Color = ink) =
    BasicText(value, style = TextStyle(color = color, fontSize = size.sp, fontFamily = fredoka(), fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center))

/** The soft moulded ball every button and face is built from. */
private fun DrawScope.ball(c: Offset, r: Float, light: Color, mid: Color, rim: Color) {
    drawCircle(Brush.radialGradient(listOf(Color(0x55603844), Color(0x1A603844), Color(0x00603844)), c + Offset(r * .06f, r * .18f), r * 1.3f), r * 1.3f, c + Offset(r * .06f, r * .18f))
    drawCircle(rim, r, c + Offset(0f, r * .07f))
    drawCircle(Brush.radialGradient(listOf(light, mid), c - Offset(r * .3f, r * .45f), r * 1.5f), r, c)
}

private fun DrawScope.person(mum: Boolean, c: Offset, r: Float) {
    val body = if (mum) mumPink else dadBlue
    ball(c, r, Color.White, body, if (mum) Color(0xFFD998B3) else Color(0xFF8CB3CE))
    if (mum) {
        val b = c + Offset(0f, -r * .98f)
        drawOval(Color(0xFFE5628A), b - Offset(r * .5f, r * .2f), Size(r * .46f, r * .4f))
        drawOval(Color(0xFFE5628A), b + Offset(r * .04f, -r * .2f), Size(r * .46f, r * .4f))
        drawCircle(Color(0xFFC94B73), r * .12f, b)
    } else {
        for (k in -1..1) drawCircle(Color(0xFF7A5568), r * .13f, c + Offset(k * r * .2f, -r * (.98f - abs(k) * .05f)))
    }
    for (s in listOf(-1f, 1f)) {
        drawOval(ink, c + Offset(s * r * .36f - r * .085f, -r * .08f), Size(r * .17f, r * .24f))
        drawCircle(Color.White, r * .035f, c + Offset(s * r * .36f - r * .02f, -r * .04f))
        drawCircle(Color(0x55F26D8D), r * .15f, c + Offset(s * r * .58f, r * .3f))
    }
    drawArc(ink, 20f, 140f, false, c + Offset(-r * .2f, r * .08f), Size(r * .4f, r * .34f), style = Stroke(r * .08f, cap = StrokeCap.Round))
}

private fun DrawScope.mic(c: Offset, r: Float, color: Color) {
    drawRoundRect(color, c + Offset(-r * .22f, -r * .5f), Size(r * .44f, r * .72f), androidx.compose.ui.geometry.CornerRadius(r * .22f))
    drawArc(color, 10f, 160f, false, c + Offset(-r * .42f, -r * .3f), Size(r * .84f, r * .8f), style = Stroke(r * .11f, cap = StrokeCap.Round))
    drawLine(color, c + Offset(0f, r * .5f), c + Offset(0f, r * .66f), r * .11f, StrokeCap.Round)
}
private fun DrawScope.check(c: Offset, r: Float, color: Color) {
    drawLine(color, c + Offset(-r * .42f, r * .02f), c + Offset(-r * .1f, r * .34f), r * .16f, StrokeCap.Round)
    drawLine(color, c + Offset(-r * .1f, r * .34f), c + Offset(r * .45f, -r * .3f), r * .16f, StrokeCap.Round)
}

@Composable
private fun StatusNote(text: String, error: Boolean, modifier: Modifier) {
    if (text.isBlank()) return
    Box(modifier.background(if (error) Color(0xFFFFE3E3) else Color(0xFFFFF9EF), androidx.compose.foundation.shape.RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 4.dp)) { Soft(text, 11, if (error) Color(0xFFB4455F) else ink) }
}

private fun DrawScope.drawLinkGlyph() {
    for (s in listOf(-1f, 1f)) drawCircle(Color(0xFFE56F91), .27f, Offset(s * .2f, 0f), style = Stroke(.13f))
}
private fun DrawScope.playGlyph() {
    val p = androidx.compose.ui.graphics.Path().apply { moveTo(-.2f, -.34f); lineTo(.38f, 0f); lineTo(-.2f, .34f); close() }
    drawPath(p, plum)
}
private fun DrawScope.trashGlyph() {
    drawRoundRect(plum, Offset(-.26f, -.14f), Size(.52f, .5f), androidx.compose.ui.geometry.CornerRadius(.08f))
    drawLine(plum, Offset(-.34f, -.22f), Offset(.34f, -.22f), .11f, StrokeCap.Round)
    drawLine(plum, Offset(-.08f, -.3f), Offset(.08f, -.3f), .11f, StrokeCap.Round)
}
private fun DrawScope.checkArt() {
    drawLine(Color(0xFF3F8F55), Offset(-.33f, 0f), Offset(-.08f, .26f), .15f, StrokeCap.Round)
    drawLine(Color(0xFF3F8F55), Offset(-.08f, .26f), Offset(.36f, -.24f), .15f, StrokeCap.Round)
}

@Composable
internal fun TalkStage(ui: TalkUi, a: TalkActions, t: Float, gesture: Modifier) {
    val context = LocalContext.current
    remember { MusicType.load(context) }
    BoxWithConstraints(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color(0xFFFFF8EE), cream, creamDeep)))) {
        val s = minOf(maxWidth, maxHeight)
        fun place(cx: Float, cy: Float, size: Dp) = Modifier.offset(maxWidth * cx - size / 2, maxHeight * cy - size / 2)
        val centred = Modifier.size(s).align(Alignment.Center)
        when (ui.mode) {
            TalkMode.SETUP_NEEDED -> {
                GrilleFace(ui.copy(error = true), t, centred)
                Box(Modifier.fillMaxWidth().offset(y = maxHeight * .8f), contentAlignment = Alignment.Center) { Soft("Ask a parent", 14, soft) }
            }
            TalkMode.PAIR -> {
                GrilleFace(ui, t, centred, extras = { _, _ -> pairButton(ui.busy, t) })
                val hit = s * .46f
                Box(place(.5f, .5f, hit).size(hit).semantics { contentDescription = "Pair with family" }.clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = a.pair))
            }
            TalkMode.CODE -> {
                GrilleFace(ui, t, centred, extras = { _, _ -> codeNumerals(ui.code, ui.codeLeft) })
                val cs = 48.dp
                ToyButton(Modifier.size(cs).then(place(.5f, .84f, cs)), "Cancel", a.cancelPair) { backArrow() }
            }
            TalkMode.INBOX -> Inbox(ui, a, s)
            TalkMode.HOME -> {
                val peek = InboxPeek.visible(ui)
                GrilleFace(ui, t, centred, extras = if (peek) { c, d -> peekBubble(c, d, ui.unreadCount > 0, ui.peekLift) } else { _, _ -> })
                if (peek) {
                    val hit = s * .22f
                    Box(place(.5f, .93f, hit).size(hit).semantics { contentDescription = "Open messages" }.clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = a.openInbox))
                }
                val area = s * .72f
                Box(place(.5f, .5f, area).size(area).semantics { contentDescription = if (ui.unread != null) "Tap to play, hold to talk" else "Hold to talk, release to send, slide away to cancel" }.then(gesture))
                val slot = maxOf(48.dp, s * .14f)
                val bottom = place(.5f, .87f, slot)
                if (ui.sentAgo >= 0f && !ui.recording) {
                    Box(place(.5f, .5f, area).size(area).semantics { contentDescription = "Undo send" }.clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = a.undo))
                } else if (!ui.recording) {
                    if (ui.failed > 0) ToyButton(bottom.size(slot), "Discard unsent notes", a.discardFailed) { drawCircle(toyOrange, .36f); drawLine(Color.White, Offset(0f, -.18f), Offset(0f, .05f), .12f, StrokeCap.Round); drawCircle(Color.White, .065f, Offset(0f, .2f)) }
                }
            }
        }
    }
}

/** Debug builds only: `run-as` writes a state name to files/talk-demo so every look can be checked without a server. */
internal fun demoUi(name: String, t: Float): TalkUi {
    val wave = List(30) { (.35f + .35f * sin(it * .7f + t * 5f)).coerceIn(0f, 1f) }
    return when (name) {
        "ambient" -> TalkUi(ambient = true)
        "inbox" -> TalkUi(mode = TalkMode.INBOX, notes = inboxDemo)
        "inbox-playing" -> TalkUi(mode = TalkMode.INBOX, notes = inboxDemo, playing = true, playingId = "b", levels = wave)
        "inbox-empty" -> TalkUi(mode = TalkMode.INBOX)
        "recording" -> TalkUi(recording = true, levels = wave, elapsed = 7f)
        "away" -> TalkUi(recording = true, away = true, levels = wave, elapsed = 3f, status = "Release to cancel")
        "sent" -> TalkUi(sentAgo = 1.4f + (t % 3f), hasNotes = true)
        "sent-pulse" -> TalkUi(sentAgo = .5f, hasNotes = true)
        "incoming" -> TalkUi(unread = inboxDemo[0], unreadCount = 2, hasNotes = true)
        "playing" -> TalkUi(unread = inboxDemo[0], unreadCount = 2, playing = true, levels = wave, hasNotes = true)
        "pair" -> TalkUi(mode = TalkMode.PAIR)
        "code" -> TalkUi(mode = TalkMode.CODE, code = "042917", codeLeft = .62f)
        "setup" -> TalkUi(mode = TalkMode.SETUP_NEEDED)
        "error" -> TalkUi(status = "Offline", error = true, pending = 1)
        "failed" -> TalkUi(failed = 1, status = "Some notes not sent", error = true)
        else -> TalkUi()
    }
}

private val inboxDemo: List<TalkNote> get() {
    val now = System.currentTimeMillis(); val m = 60_000L
    return listOf(
        TalkNote("a", "parent-b", "You", 4000, "", true, false, now - 2 * m),
        TalkNote("b", "parent-a", "You", 6000, "", true, true, now - 35 * m),
        TalkNote("c", "child", "Dad + Mum", 3000, "", true, true, now - 3 * 60 * m),
        TalkNote("d", "parent-a", "You", 5000, "", true, false, now - 26 * 60 * m),
        TalkNote("e", "parent-b", "You", 5000, "", true, true, now - 3 * 24 * 60 * m),
    )
}

/** Old messages, inside the disc: a calm stack of round bubbles, newest first. Swipe down at the top to leave. */
@Composable
private fun Inbox(ui: TalkUi, a: TalkActions, s: Dp) {
    val scroll = rememberScrollState()
    val b = maxOf(56.dp, s * .24f)
    val thr = with(androidx.compose.ui.platform.LocalDensity.current) { 40.dp.toPx() }
    val now = System.currentTimeMillis()
    val row = with(androidx.compose.ui.platform.LocalDensity.current) { (b + 16.dp).toPx() }
    LaunchedEffect(ui.playingId) {
        val i = ui.notes.sortedByDescending { it.created }.take(30).indexOfFirst { it.id == ui.playingId }
        if (i >= 0) scroll.animateScrollTo((i * row).toInt().coerceAtMost(scroll.maxValue))
    }
    Box(Modifier.fillMaxSize().swipeDownToLeave({ scroll.value == 0 }, thr, a.closeInbox), contentAlignment = Alignment.Center) {
        if (ui.notes.isEmpty()) {
            Canvas(Modifier.size(b * 1.15f)) { bubble(ui.notes.firstOrNull(), false, false, false, emptyList()) }
        } else Column(
            Modifier.fillMaxSize().verticalScroll(scroll).padding(top = s * .2f, bottom = s * .2f),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            ui.notes.sortedByDescending { it.created }.take(30).forEach { n ->
                val own = n.sender == "child"
                val playing = ui.playingId == n.id
                val asking = ui.deleteNote == n.id
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Canvas(Modifier.size(b)
                        .semantics { contentDescription = if (asking) "Confirm delete" else "Play message" }
                        .pointerInput(n.id, asking) { detectTapGestures(onLongPress = { if (own) a.askDelete(n) }, onTap = { if (asking) a.confirmDelete(n) else a.playNote(n) }) }
                    ) { bubble(n, playing, !own && !n.listened, asking, if (playing) ui.levels else emptyList()) }
                    Soft(agoLabel(now, n.created), 9, soft)
                }
            }
        }
    }
}

/** A drag down that starts while the list is at its top leaves the old messages; it never consumes the touch. */
private fun Modifier.swipeDownToLeave(atTop: () -> Boolean, threshold: Float, leave: () -> Unit) = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val top = atTop()
        while (true) {
            val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
            if (c.changedToUp()) break
            val d = c.position - down.position
            if (top && InboxSwipe.closes(d.x, d.y, threshold)) { leave(); break }
        }
    }
}

/** One round message: a ball with a mini grille of dots that dance while it plays, the sender's face on its edge, an orange dot when unheard. */
private fun DrawScope.bubble(
    n: TalkNote?, playing: Boolean, unheard: Boolean, asking: Boolean, levels: List<Float>,
    c: Offset = center, b: Float = size.width, grey: Boolean = n == null || n.sender == "child",
) {
    val r = b * .46f; val o = c - Offset(b / 2, b / 2)
    val own = n?.sender == "child"
    ball(c, r, Color.White, Color(0xFFF4EBDD), Color(0xFFD9CCBA))
    val dotR = b * .03f; val gap = b * .105f
    fun dot(x: Float, y: Float, ring: Float) {
        val k = if (playing) Grille.rippleScale(Grille.levelAt(levels, ring)) else 1f
        drawCircle(if (grey) Color(0xFFA79D95) else Color(0xFF2B2427), dotR * k, c + Offset(x, y))
    }
    dot(0f, 0f, 0f)
    for (k in 0 until 6) { val t = k * PI.toFloat() / 3f; dot(cos(t) * gap, sin(t) * gap, .5f) }
    for (k in 0 until 12) { val t = k * PI.toFloat() / 6f; dot(cos(t) * gap * 2f, sin(t) * gap * 2f, 1f) }
    if (playing) drawCircle(toyOrange, r * 1.04f, c, style = Stroke(b * .02f))
    if (n != null && !own) withTransform({ translate(o.x + b * .2f, o.y + b * .2f) }) { person(n.sender == "parent-b", Offset.Zero, b * .13f) }
    if (unheard) drawCircle(toyOrange, b * .05f, o + Offset(b * .8f, b * .2f))
    if (asking) { drawCircle(Color(0xEEFFF9EF), r * .8f, c); withTransform({ translate(c.x, c.y); scale(r * .8f, r * .8f, Offset.Zero) }) { trashGlyph() } }
}

/** Just the top of a round mini-grille bubble over the bottom edge of the disc: old messages are there. [lift] 0..1 is the little hop. */
internal fun DrawScope.peekBubble(c: Offset, d: Float, unheard: Boolean, lift: Float) {
    val b = d * InboxPeek.SIZE
    val cy = c.y + d * (.5f + InboxPeek.CENTRE_BELOW_EDGE) - lift * d * InboxPeek.HOP
    bubble(null, false, unheard, false, emptyList(), Offset(c.x, cy), b, grey = !unheard)
}
