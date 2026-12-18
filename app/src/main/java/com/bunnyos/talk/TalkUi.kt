package com.bunnyos.talk

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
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
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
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
    /** Seconds since the last note was sent, or -1 when none was sent just now. */
    val sentAgo: Float = -1f,
    val pending: Int = 0,
    val failed: Int = 0,
    val unread: TalkNote? = null,
    val hasNotes: Boolean = false,
    /** The child has sent something that can be listened to again. */
    val hasOwn: Boolean = false,
    /** What the parent calls the child, when set. */
    val ownName: String? = null,
    val playing: Boolean = false,
    /** 0..1 through the note that is playing, or -1 when none is. */
    val progress: Float = -1f,
    /** Loudness envelopes of the notes by id, and of the note that is playing. */
    val envelopes: Map<String, List<Float>> = emptyMap(),
    val wave: List<Float> = emptyList(),
    val playingId: String? = null,
    val code: String = "",
    val codeLeft: Float = 1f,
    val status: String = "",
    val notes: List<TalkNote> = emptyList(),
    val deleteNote: String? = null,
    val busy: Boolean = false,
    val error: Boolean = false,
    val unreadCount: Int = 0,
    /** Always-on display: dim, no orange, the grille still. */
    val ambient: Boolean = false,
)

internal class TalkActions(
    val playUnread: () -> Unit = {}, val openInbox: () -> Unit = {}, val openOwn: () -> Unit = {}, val closeInbox: () -> Unit = {},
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
    BasicText(value, style = TextStyle(color = color, fontSize = size.sp, fontFamily = fredoka(), fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false)))

/** The soft moulded ball every button and face is built from. */
private fun DrawScope.ball(c: Offset, r: Float, light: Color, mid: Color, rim: Color) {
    drawCircle(Brush.radialGradient(listOf(Color(0x55603844), Color(0x1A603844), Color(0x00603844)), c + Offset(r * .06f, r * .18f), r * 1.3f), r * 1.3f, c + Offset(r * .06f, r * .18f))
    drawCircle(rim, r, c + Offset(0f, r * .07f))
    drawCircle(Brush.radialGradient(listOf(light, mid), c - Offset(r * .3f, r * .45f), r * 1.5f), r, c)
}

private fun DrawScope.person(mum: Boolean, c: Offset, r: Float) {
    val skinLight = if (mum) Color(0xFFFFE8D6) else Color(0xFFF8CFA8)
    val skin = if (mum) Color(0xFFFFCFB0) else Color(0xFFE6A97F)
    val skinRim = if (mum) Color(0xFFE3A083) else Color(0xFFBC7D56)
    val hair = if (mum) Color(0xFF9A5A3F) else Color(0xFF3D2B2A)
    val hairLight = if (mum) Color(0xFFC07C5B) else Color(0xFF63484A)
    val hairRim = if (mum) Color(0xFF74402D) else Color(0xFF261A1A)
    val face = Color(0xFF3A2630)
    if (mum) {
        drawOval(hairRim, c + Offset(-r * 1.12f, -r * .9f), Size(r * 2.24f, r * 2.2f))
        drawOval(Brush.verticalGradient(listOf(hairLight, hair), c.y - r, c.y + r), c + Offset(-r * 1.12f, -r * .96f), Size(r * 2.24f, r * 2.2f))
        ball(c + Offset(0f, -r * 1.12f), r * .4f, hairLight, hair, hairRim)
    } else {
        for (s in listOf(-1f, 1f)) drawCircle(skin, r * .2f, c + Offset(s * r * .98f, r * .12f))
    }
    ball(c, r, skinLight, skin, skinRim)
    clipPath(Path().apply { addOval(androidx.compose.ui.geometry.Rect(c.x - r, c.y - r, c.x + r, c.y + r)) }) {
        val cap = c + Offset(if (mum) r * .1f else 0f, -r * 1.4f)
        drawCircle(Brush.radialGradient(listOf(hairLight, hair), cap + Offset(-r * .35f, -r * .2f), r * 1.4f), r * 1.02f, cap)
        for (x in listOf(-.64f, -.24f, .18f, .58f)) drawCircle(hair, r * (if (mum) .27f else .22f), c + Offset(x * r, -r * (if (mum) .5f else .55f)))
        if (!mum) {
            drawCircle(Brush.radialGradient(listOf(hairLight, hair), c + Offset(-r * .3f, r * .9f), r * 1.3f), r * .98f, c + Offset(0f, r * 1.3f))
            drawOval(skin, c + Offset(-r * .26f, r * .3f), Size(r * .52f, r * .3f))
        }
    }
    drawCircle(Color.White.copy(alpha = .55f), r * .06f, c + Offset(-r * .52f, -r * .66f))
    for (s in listOf(-1f, 1f)) {
        val e = c + Offset(s * r * .38f, r * .02f)
        drawOval(face, e - Offset(r * .08f, r * .12f), Size(r * .16f, r * .26f))
        drawCircle(Color.White, r * .04f, e + Offset(-r * .02f, -r * .06f))
        drawLine(if (mum) hair else hairRim, e + Offset(-r * .12f, -r * .27f), e + Offset(r * .12f, -r * .3f - s * r * .02f), r * (if (mum) .05f else .075f), StrokeCap.Round)
        drawCircle(Color(0x55F2708D), r * .14f, c + Offset(s * r * .6f, r * .3f))
        if (!mum) {
            drawCircle(Color(0xFF3B3140), r * .25f, e + Offset(0f, r * .02f), style = Stroke(r * .055f))
            drawArc(Color.White.copy(alpha = .6f), 200f, 50f, false, e + Offset(-r * .17f, -r * .17f), Size(r * .34f, r * .34f), style = Stroke(r * .03f, cap = StrokeCap.Round))
        }
    }
    if (!mum) drawLine(Color(0xFF3B3140), c + Offset(-r * .13f, r * .0f), c + Offset(r * .13f, r * .0f), r * .05f, StrokeCap.Round)
    drawCircle(skinRim.copy(alpha = .55f), r * .045f, c + Offset(0f, r * .17f))
    val my = if (mum) r * .24f else r * .36f
    drawArc(Color(0xFF8A3E4A), 25f, 130f, false, c + Offset(-r * .19f, my - r * .13f), Size(r * .38f, r * .28f), style = Stroke(r * .065f, cap = StrokeCap.Round))
}

/** The child who wears the watch, from the same clay as [person]: a rounder face, big eyes and a mop of hair with one curl swept to the side. */
private fun DrawScope.child(c: Offset, r: Float) {
    val skin = Color(0xFFF4BC93)
    val skinRim = Color(0xFFCF9068)
    val hair = Color(0xFF7A4A32)
    val hairLight = Color(0xFFA56C4B)
    val hairRim = Color(0xFF573222)
    val face = Color(0xFF3A2630)
    for (s in listOf(-1f, 1f)) drawCircle(skin, r * .19f, c + Offset(s * r * .98f, r * .2f))
    // one curl, never two upright tufts: at button size those read as animal ears
    val curl = Path().apply { moveTo(c.x - r * .2f, c.y - r * .92f); quadraticTo(c.x - r * .02f, c.y - r * 1.3f, c.x + r * .36f, c.y - r * 1.12f) }
    drawPath(curl, hairRim, style = Stroke(r * .2f, cap = StrokeCap.Round))
    ball(c, r, Color(0xFFFFDDBF), skin, skinRim)
    clipPath(Path().apply { addOval(Rect(c.x - r, c.y - r, c.x + r, c.y + r)) }) {
        val cap = c + Offset(0f, -r * 1.3f)
        drawCircle(Brush.radialGradient(listOf(hairLight, hair), cap + Offset(-r * .35f, r * .3f), r * 1.2f), r * 1.02f, cap)
        for (x in listOf(-.78f, -.4f, 0f, .4f, .78f)) drawCircle(hair, r * .24f, c + Offset(x * r, -r * (.46f - .16f * abs(x))))
    }
    for (s in listOf(-1f, 1f)) {
        val e = c + Offset(s * r * .38f, r * .14f)
        drawOval(face, e - Offset(r * .11f, r * .15f), Size(r * .22f, r * .32f))
        drawCircle(Color.White, r * .055f, e + Offset(-r * .03f, -r * .07f))
        drawCircle(Color(0x66F2708D), r * .16f, c + Offset(s * r * .64f, r * .42f))
    }
    drawCircle(skinRim.copy(alpha = .55f), r * .045f, c + Offset(0f, r * .3f))
    drawArc(Color(0xFF8A3E4A), 20f, 140f, false, c + Offset(-r * .22f, r * .28f), Size(r * .44f, r * .34f), style = Stroke(r * .07f, cap = StrokeCap.Round))
}

/** Whoever sent a note. */
private fun DrawScope.sender(id: String, c: Offset, r: Float) = if (id == "child") child(c, r) else person(id == "parent-b", c, r)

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

private fun DrawScope.playGlyph() {
    val p = androidx.compose.ui.graphics.Path().apply { moveTo(-.2f, -.34f); lineTo(.38f, 0f); lineTo(-.2f, .34f); close() }
    drawPath(p, plum)
}
/** An orange disc with a white "!", drawn around the origin: [ToyButton] art has no usable default centre. */
internal fun DrawScope.failedGlyph() {
    drawCircle(toyOrange, .5f, Offset.Zero)
    drawLine(Color.White, Offset(0f, -.24f), Offset(0f, .06f), .14f, StrokeCap.Round)
    drawCircle(Color.White, .08f, Offset(0f, .27f))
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
    val reduced = remember { android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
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
                GrilleFace(ui, t, centred, extras = if (peek) { c, d -> messageIcon(c, d, MessageGlow.lit(ui), MessageGlow.pulse(ui, t, reduced)) } else { _, _ -> })
                if (peek) {
                    val hit = maxOf(48.dp, s * .2f)
                    Box(place(.5f, .5f + InboxPeek.CENTRE_DROP, hit).size(hit).semantics { contentDescription = if (MessageGlow.lit(ui)) "New message. Open messages" else "Open messages" }.clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = a.openInbox))
                }
                val ownButton = InboxPeek.ownVisible(ui)
                val area = s * .72f
                Box(place(.5f, .5f, area).size(area).semantics { contentDescription = if (ui.unread != null) "Tap to play, hold to talk" else "Hold to talk, release to send, slide away to cancel" }.then(gesture))
                if (ownButton) {
                    val slot = maxOf(48.dp, s * .2f)
                    Canvas(place(.25f, .8f, slot).size(slot).semantics { contentDescription = ui.ownName?.let { "$it's messages" } ?: "My messages" }.clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = a.openOwn)) {
                        child(center + Offset(0f, size.height * .06f), 14.dp.toPx())
                    }
                }
                if (ui.failed > 0 && ui.sentAgo < 0f && !ui.recording) {
                    val slot = maxOf(48.dp, s * .14f)
                    // beside the message icon, never in its place
                    val spot = if (ui.hasNotes) place(.75f, .8f, slot) else place(.5f, .87f, slot)
                    ToyButton(spot.size(slot), "Discard unsent notes", a.discardFailed) { failedGlyph() }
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
        "inbox-playing" -> TalkUi(mode = TalkMode.INBOX, notes = inboxDemo, playing = true, playingId = "b", levels = wave, progress = .45f)
        "inbox-empty" -> TalkUi(mode = TalkMode.INBOX)
        "recording" -> TalkUi(recording = true, levels = wave, elapsed = 7f)
        "away" -> TalkUi(recording = true, away = true, levels = wave, elapsed = 3f, status = "Release to cancel")
        "sent" -> TalkUi(sentAgo = 1.1f + (t % .6f), hasNotes = true)
        "sent-pulse" -> TalkUi(sentAgo = .5f, hasNotes = true)
        "inbox-own" -> TalkUi(mode = TalkMode.INBOX, notes = ownDemo)
        "inbox-own-playing" -> TalkUi(mode = TalkMode.INBOX, notes = ownDemo, playing = true, playingId = "g", levels = wave, progress = .45f)
        "own-notes" -> TalkUi(hasNotes = true, hasOwn = true)
        "own-unread" -> TalkUi(unread = inboxDemo[0], unreadCount = 2, hasNotes = true, hasOwn = true)
        "own-failed" -> TalkUi(failed = 1, error = true, hasNotes = true, hasOwn = true)
        "read-notes" -> TalkUi(hasNotes = true)
        "incoming" -> TalkUi(unread = inboxDemo[0], unreadCount = 2, hasNotes = true)
        "playing" -> TalkUi(unread = inboxDemo[0], unreadCount = 2, playing = true, levels = wave, hasNotes = true, progress = .42f, wave = TalkEnvelope.fallback("demo"))
        "pair" -> TalkUi(mode = TalkMode.PAIR)
        "code" -> TalkUi(mode = TalkMode.CODE, code = "042917", codeLeft = .62f)
        "setup" -> TalkUi(mode = TalkMode.SETUP_NEEDED)
        "error" -> TalkUi(status = "Offline", error = true, pending = 1)
        "failed" -> TalkUi(failed = 1, status = "Some notes not sent", error = true)
        "failed-read" -> TalkUi(failed = 1, error = true, hasNotes = true)
        "failed-unread" -> TalkUi(failed = 1, error = true, unread = inboxDemo[0], unreadCount = 2, hasNotes = true)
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

private val ownDemo: List<TalkNote> get() {
    val now = System.currentTimeMillis(); val m = 60_000L
    return listOf(
        TalkNote("f", "child", "Dad + Mum", 4000, "", true, true, now - 6 * m),
        TalkNote("g", "child", "Dad + Mum", 3000, "", true, true, now - 3 * 60 * m),
        TalkNote("h", "child", "Dad + Mum", 8000, "", true, true, now - 2 * 24 * 60 * m),
    )
}

private val timeInk = Color(0xFF4A3340)
private val waveInk = Color(0xFF3A2A2F)

/** Old messages, inside the disc: soft cards that snap to the centre and fade towards the round edge. Swipe down at the top to leave. */
@Composable
private fun Inbox(ui: TalkUi, a: TalkActions, s: Dp) {
    val list = remember(ui.notes) { ui.notes.sortedByDescending { it.created }.take(30) }
    val state = rememberLazyListState()
    val view = LocalView.current
    val thr = with(LocalDensity.current) { 40.dp.toPx() }
    val cardH = s * .36f
    val cardW = s * .92f
    val pad = (s - cardH) / 2
    val now = remember(list) { System.currentTimeMillis() }
    val breathe by rememberInfiniteTransition(label = "Breathe").animateFloat(0f, 1f, infiniteRepeatable(tween(2300, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "BreatheValue")
    LaunchedEffect(ui.playingId) {
        val i = list.indexOfFirst { it.id == ui.playingId }
        if (i >= 0) state.animateScrollToItem(i)
    }
    LaunchedEffect(state) {
        snapshotFlow { centredIndex(state) }.distinctUntilChanged().drop(1).collect { view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK) }
    }
    Box(Modifier.fillMaxSize().swipeDownToLeave({ state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0 }, thr, a.closeInbox), contentAlignment = Alignment.Center) {
        if (list.isEmpty()) {
            Box(Modifier.size(cardW, cardH)) {
                Canvas(Modifier.matchParentSize()) { cardBody(false, false, 0f) }
                Canvas(Modifier.align(Alignment.Center).fillMaxWidth(.7f).height(cardH * .5f)) { solidWave(List(24) { .08f }, 0f, size.width, center.y, size.height, 3.dp.toPx(), 2.dp.toPx(), -1f, Color(0xFFCFC4B8)) }
            }
        } else LazyColumn(
            Modifier.fillMaxSize(), state = state,
            flingBehavior = rememberSnapFlingBehavior(state, SnapPosition.Center),
            contentPadding = PaddingValues(vertical = pad),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            itemsIndexed(list, key = { _, n -> n.id }) { i, n ->
                val own = n.sender == "child"
                val playing = ui.playingId == n.id
                val asking = ui.deleteNote == n.id
                val grow by animateFloatAsState(if (playing) 1.06f else 1f, androidx.compose.animation.core.spring(.6f, androidx.compose.animation.core.Spring.StiffnessMedium), label = "CardGrow")
                val unheard = !own && !n.listened
                NoteCard(
                    n, ui.envelopes[n.id] ?: TalkEnvelope.fallback(n.id), unheard, playing, if (playing) ui.progress else -1f,
                    ui.levels.lastOrNull() ?: 0f, asking, now, cardW, cardH, breathe,
                    Modifier
                        .graphicsLayer {
                            val info = state.layoutInfo
                            val item = info.visibleItemsInfo.firstOrNull { it.index == i }
                            val frac = if (item == null) 1f else {
                                val mid = (info.viewportStartOffset + info.viewportEndOffset) / 2f
                                (kotlin.math.abs(item.offset + item.size / 2f - mid) / (info.viewportSize.height / 2f)).coerceIn(0f, 1f)
                            }
                            val k = (1f - .16f * frac) * grow * (if (unheard && !playing) 1f + .014f * breathe else 1f)
                            alpha = 1f - .8f * frac * frac
                            scaleX = k; scaleY = k
                        }
                        .semantics { contentDescription = if (asking) "Confirm delete" else "Play message" }
                        .pointerInput(n.id, asking) { detectTapGestures(onLongPress = { if (own) a.askDelete(n) }, onTap = { if (asking) a.confirmDelete(n) else a.playNote(n) }) },
                )
            }
        }
    }
}

private fun centredIndex(state: androidx.compose.foundation.lazy.LazyListState): Int {
    val info = state.layoutInfo
    val mid = (info.viewportStartOffset + info.viewportEndOffset) / 2f
    return info.visibleItemsInfo.minByOrNull { kotlin.math.abs(it.offset + it.size / 2f - mid) }?.index ?: 0
}

/** One old message: the sender's face, a bold waveform, how long ago in words and how long it is in seconds. */
@Composable
private fun NoteCard(
    n: TalkNote, env: List<Float>, unheard: Boolean, playing: Boolean, progress: Float, level: Float,
    asking: Boolean, now: Long, w: Dp, h: Dp, breathe: Float, modifier: Modifier,
) {
    val own = n.sender == "child"
    Box(modifier.size(w, h)) {
        Canvas(Modifier.matchParentSize()) { cardBody(unheard, playing, breathe) }
        Row(Modifier.fillMaxSize().padding(start = 8.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(60.dp)) { sender(n.sender, Offset(size.width / 2, size.height * .58f), 22.dp.toPx()) }
            Spacer(Modifier.width(6.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                Canvas(Modifier.fillMaxWidth().height(34.dp)) { cardWave(env, progress, level, unheard, own, playing) }
                Spacer(Modifier.height(5.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                    Soft(agoWords(now, n.created), 13, timeInk)
                    Spacer(Modifier.weight(1f))
                    Soft("${noteSeconds(n.duration)}s", 15, ink)
                }
            }
        }
        if (unheard) Canvas(Modifier.align(Alignment.TopStart).padding(top = 9.dp, start = 56.dp).size(16.dp)) {
            drawCircle(toyOrange.copy(alpha = .25f + .2f * breathe), size.minDimension / 2f)
            drawCircle(toyOrange, size.minDimension * .3f)
        }
        if (asking) Canvas(Modifier.matchParentSize()) {
            drawRoundRect(Color(0xEEFFF9EF), Offset.Zero, size, androidx.compose.ui.geometry.CornerRadius(size.height * .4f))
            withTransform({ translate(size.width / 2, size.height / 2); scale(size.height * .3f, size.height * .3f, Offset.Zero) }) { trashGlyph() }
        }
    }
}

/** The card itself: a soft body with a lit top edge, an inner shadow at the bottom and a gentle drop shadow; warm and glowing when unheard or playing. */
private fun DrawScope.cardBody(unheard: Boolean, playing: Boolean, breathe: Float) {
    val body = Size(size.width * .97f, size.height * .9f)
    val o = Offset((size.width - body.width) / 2, (size.height - body.height) / 2)
    val corner = androidx.compose.ui.geometry.CornerRadius(body.height * .4f)
    drawRoundRect(Color(0x26603844), o + Offset(0f, size.height * .06f), body, corner)
    drawRoundRect(Color(0xFFDCCFBE), o + Offset(0f, size.height * .035f), body, corner)
    val top = if (unheard) Color(0xFFFFFBF4) else Color.White
    val bottom = if (unheard) Color(0xFFFCEBD6) else Color(0xFFF4EBDD)
    drawRoundRect(Brush.verticalGradient(listOf(top, bottom), o.y, o.y + body.height), o, body, corner)
    drawRoundRect(Brush.verticalGradient(listOf(Color.Transparent, Color(0x14603844)), o.y + body.height * .55f, o.y + body.height), o, body, corner)
    drawRoundRect(Brush.verticalGradient(listOf(Color.White, Color.Transparent), o.y, o.y + body.height * .35f), o + Offset(size.height * .01f, size.height * .01f), Size(body.width - size.height * .02f, body.height * .98f), corner, style = Stroke(size.height * .012f))
    if (unheard && !playing) drawRoundRect(toyOrange.copy(alpha = .1f + .18f * breathe), o, body, corner, style = Stroke(size.height * .03f))
    if (playing) {
        drawRoundRect(toyOrange.copy(alpha = .22f), o - Offset(size.height * .015f, size.height * .015f), Size(body.width + size.height * .03f, body.height + size.height * .03f), androidx.compose.ui.geometry.CornerRadius(body.height * .42f), style = Stroke(size.height * .05f))
        drawRoundRect(toyOrange, o, body, corner, style = Stroke(size.height * .022f))
    }
}

/** The waveform of a card: bold rounded bars, orange where it has played, with a glowing playhead; while playing it moves with the voice. */
private fun DrawScope.cardWave(env: List<Float>, progress: Float, level: Float, unheard: Boolean, own: Boolean, playing: Boolean) {
    val shown = if (playing) env.map { (it * (.88f + .24f * level)).coerceAtMost(1f) } else env
    val ink = when { own -> Color(0xFFA79D95); unheard && !playing -> Color(com.bunnyos.Accent.lit); else -> waveInk }
    solidWave(shown, 0f, size.width, center.y, size.height, 3.dp.toPx(), 2.dp.toPx(), progress, ink)
    if (progress >= 0f) {
        val x = (progress * size.width).coerceIn(0f, size.width)
        drawCircle(Brush.radialGradient(listOf(toyOrange.copy(alpha = .55f), Color.Transparent), Offset(x, center.y), size.height * .55f), size.height * .55f, Offset(x, center.y))
        drawRoundRect(toyOrange, Offset(x - 1.5.dp.toPx(), 0f), Size(3.dp.toPx(), size.height), androidx.compose.ui.geometry.CornerRadius(1.5.dp.toPx()))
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

/**
 * The message button under the grille: the smiling speech bubble. A calm outline when there is nothing new; filled with the
 * system colour, glowing and with a small dot while a note is unplayed. [pulse] 0..1 is the gentle swell of the glow.
 */
internal fun DrawScope.messageIcon(c: Offset, d: Float, lit: Boolean, pulse: Float) {
    val k = d * .0053f
    withTransform({ translate(c.x - 16f * k, c.y + d * InboxPeek.CENTRE_DROP - 15f * k); scale(k, k, Offset.Zero) }) {
        if (!lit) {
            drawPath(msgBubble, soft, style = Stroke(1.7f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            msgSmile(soft)
            return@withTransform
        }
        val mid = Offset(16f, 15.5f)
        val reach = 16f + 3f * pulse
        val glow = toyOrange.copy(alpha = .3f + .25f * pulse)
        drawCircle(Brush.radialGradient(0f to glow, .5f to glow, 1f to toyOrange.copy(alpha = 0f), center = mid, radius = reach), reach, mid)
        withTransform({ scale(1f + .06f * pulse, 1f + .06f * pulse, mid) }) {
            drawPath(msgBubble, toyOrange)
            // keeps its edge on the cream disc in the pale system colours
            drawPath(msgBubble, Color(com.bunnyos.Accent.shade), style = Stroke(1.1f, join = StrokeJoin.Round))
            msgSmile(Color(com.bunnyos.Accent.onBase))
            drawCircle(cream, 4f, Offset(25.5f, 8.5f))
            drawCircle(Color(com.bunnyos.Accent.shade), 2.7f, Offset(25.5f, 8.5f))
        }
    }
}

/** On a 32 x 30 grid: body 6..26 x 8..22, tail at the bottom left. */
internal val msgBubble: Path = Path().apply {
    val body = Path().apply { addRoundRect(RoundRect(Rect(6f, 8f, 26f, 22f), CornerRadius(6.5f))) }
    val tail = Path().apply { moveTo(10f, 20f); lineTo(8f, 27f); lineTo(16f, 21.5f); close() }
    op(body, tail, PathOperation.Union)
}

/** The smile inside [msgBubble], on the same grid. */
internal fun DrawScope.msgSmile(color: Color) =
    drawArc(color, 25f, 130f, false, Offset(10.6f, 7.6f), Size(10.8f, 10.8f), style = Stroke(2.1f, cap = StrokeCap.Round))

/**
 * A voice-memo waveform: thin solid rounded bars mirrored about [mid], [barW] wide with [gap] between,
 * their heights following [env] up to [maxH]. Bars up to [progress] (0..1, negative when none) are orange.
 */
private fun DrawScope.solidWave(env: List<Float>, left: Float, right: Float, mid: Float, maxH: Float, barW: Float, gap: Float, progress: Float, color: Color) {
    val n = ((right - left + gap) / (barW + gap)).toInt().coerceAtLeast(1)
    val bars = TalkEnvelope.resample(env, n)
    val played = if (progress >= 0f) (progress * n).toInt() else -1
    for (i in 0 until n) {
        val h = (barW + bars[i] * (maxH - barW)).coerceAtLeast(barW)
        val x = left + i * (barW + gap)
        drawRoundRect(if (i <= played) toyOrange else color, Offset(x, mid - h / 2), Size(barW, h), androidx.compose.ui.geometry.CornerRadius(barW / 2))
    }
}

/** A thin wave along the bottom of the disc for the note that is playing; bars up to the playhead are orange. */
internal fun DrawScope.playWave(c: Offset, d: Float, env: List<Float>, progress: Float) {
    val half = d * .17f
    solidWave(env, c.x - half, c.x + half, c.y + d * .335f, d * .06f, 2.dp.toPx(), 1.5.dp.toPx(), progress, waveInk)
}
