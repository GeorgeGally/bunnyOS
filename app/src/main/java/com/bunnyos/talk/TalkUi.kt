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
    /** Notes recorded here that are still to send: kept on the watch until there is a connection. */
    val waiting: Int = 0,
    val unread: TalkNote? = null,
    val hasNotes: Boolean = false,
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
    /** Paired and on the network: the top light is blue. */
    val online: Boolean = true,
)

internal class TalkActions(
    val playUnread: () -> Unit = {}, val openInbox: () -> Unit = {}, val closeInbox: () -> Unit = {},
    val discardFailed: () -> Unit = {}, val pair: () -> Unit = {}, val cancelPair: () -> Unit = {},
    val playNote: (TalkNote) -> Unit = {}, val askDelete: (TalkNote) -> Unit = {}, val confirmDelete: (TalkNote) -> Unit = {},
    /** Opens the voice message that waits to be heard, and plays it. */
    val openUnread: () -> Unit = {},
)

private val ink = Color(0xFF674557)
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

internal fun DrawScope.person(mum: Boolean, c: Offset, r: Float) {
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
    drawCircle(talkMark, .5f, Offset.Zero)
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
    BoxWithConstraints(Modifier.fillMaxSize().background(talkPlate)) {
        val s = minOf(maxWidth, maxHeight)
        fun place(cx: Float, cy: Float, size: Dp) = Modifier.offset(maxWidth * cx - size / 2, maxHeight * cy - size / 2)
        val centred = Modifier.size(s).align(Alignment.Center)
        when (ui.mode) {
            TalkMode.SETUP_NEEDED -> {
                GrilleFace(ui.copy(error = true), t, centred)
                Box(Modifier.fillMaxWidth().offset(y = maxHeight * .8f), contentAlignment = Alignment.Center) { Soft("Ask a parent", 14, talkInk) }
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
                val waiting = MessageGlow.lit(ui)
                // flashing by itself; with motion turned off it stays lit
                val flash = if (reduced) 1f else MessageGlow.pulse(ui, t, false)
                GrilleFace(ui, t, centred, extras = { c, d -> messageLed(c, d, TalkLed.state(ui), flash) })
                if (InboxPeek.visible(ui) || waiting && ui.mode == TalkMode.HOME && !ui.recording) {
                    val hit = maxOf(48.dp, s * .2f)
                    Box(place(.5f, .5f + InboxPeek.CENTRE_DROP, hit).size(hit).semantics { contentDescription = if (waiting) "New message. Play it" else "Open messages" }
                        .clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = if (waiting) a.openUnread else a.openInbox))
                }
                val area = s * .72f
                Box(place(.5f, .5f, area).size(area).semantics { contentDescription = (if (ui.waiting > 0) "${ui.waiting} waiting to send. " else "") + if (ui.unread != null) "Tap to play, hold to talk" else "Hold to talk, release to send, slide away to cancel" }.then(gesture))
                if (ui.failed > 0 && ui.sentAgo < 0f && !ui.recording) {
                    val slot = maxOf(48.dp, s * .14f)
                    // beside the light, never in its place
                    val spot = place(.75f, .8f, slot)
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
        "read-notes" -> TalkUi(hasNotes = true)
        "incoming" -> TalkUi(unread = inboxDemo[0], unreadCount = 2, hasNotes = true)
        "playing" -> TalkUi(unread = inboxDemo[0], unreadCount = 2, playing = true, levels = wave, hasNotes = true, progress = .42f, wave = TalkEnvelope.fallback("demo"))
        "pair" -> TalkUi(mode = TalkMode.PAIR)
        "code" -> TalkUi(mode = TalkMode.CODE, code = "042917", codeLeft = .62f)
        "setup" -> TalkUi(mode = TalkMode.SETUP_NEEDED)
        "error" -> TalkUi(status = "Offline", error = true, pending = 1, waiting = 1, online = false)
        "offline-incoming" -> TalkUi(unread = inboxDemo[0], unreadCount = 2, hasNotes = true, online = false)
        "waiting" -> TalkUi(pending = 2, waiting = 2, hasNotes = true)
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
        TalkNote("c", "child", "Daddy + Mommy", 3000, "", true, true, now - 3 * 60 * m),
        TalkNote("d", "parent-a", "You", 5000, "", true, false, now - 26 * 60 * m),
        TalkNote("e", "parent-b", "You", 5000, "", true, true, now - 3 * 24 * 60 * m),
    )
}

private val ownDemo: List<TalkNote> get() {
    val now = System.currentTimeMillis(); val m = 60_000L
    return listOf(
        TalkNote("f", "child", "Daddy + Mommy", 4000, "", true, true, now - 6 * m),
        TalkNote("g", "child", "Daddy + Mommy", 3000, "", true, true, now - 3 * 60 * m),
        TalkNote("h", "child", "Daddy + Mommy", 8000, "", true, true, now - 2 * 24 * 60 * m),
    )
}

private val timeInk = Color(0xFF4A3340)
private val waveInk = Color(0xFF3A2A2F)

/**
 * The voice messages, one to a screen on the walkie's own system colour: who it is from (their face, or a microphone for
 * the child's own), when, and a big Play button with the note's progress round it. Swipe up and down between them, newest
 * first; swipe down at the newest to leave. A note not heard yet has the green light by its face.
 */
@Composable
private fun Inbox(ui: TalkUi, a: TalkActions, s: Dp) {
    val list = remember(ui.notes) { ui.notes.sortedByDescending { it.created }.take(30) }
    val state = rememberLazyListState()
    val view = LocalView.current
    val thr = with(LocalDensity.current) { 40.dp.toPx() }
    val now = remember(list) { System.currentTimeMillis() }
    val beat by rememberInfiniteTransition(label = "Beat").animateFloat(0f, 1f, infiniteRepeatable(tween((MessageGlow.PERIOD * 500).toInt(), easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "BeatValue")
    LaunchedEffect(ui.playingId) {
        val i = list.indexOfFirst { it.id == ui.playingId }
        if (i >= 0) state.animateScrollToItem(i)
    }
    LaunchedEffect(state) {
        snapshotFlow { centredIndex(state) }.distinctUntilChanged().drop(1).collect { view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK) }
    }
    BoxWithConstraints(Modifier.fillMaxSize().swipeDownToLeave({ state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0 }, thr, a.closeInbox), contentAlignment = Alignment.Center) {
        val pageW = maxWidth; val pageH = maxHeight
        if (list.isEmpty()) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Canvas(Modifier.size(s * .3f)) { drawCircle(talkCandy, size.minDimension / 2f); mic(center, size.minDimension * .42f, talkOnCandy) }
                Spacer(Modifier.height(s * .04f))
                com.bunnyos.alarms.AlarmText("No messages yet", 16, talkInk)
            }
        } else LazyColumn(
            Modifier.fillMaxSize(), state = state,
            flingBehavior = rememberSnapFlingBehavior(state, SnapPosition.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            itemsIndexed(list, key = { _, n -> n.id }) { _, n ->
                val own = n.sender == "child"
                val here = ui.playingId == n.id
                NotePage(
                    n, unheard = !own && !n.listened, playing = here && ui.playing, progress = if (here) ui.progress else -1f,
                    asking = ui.deleteNote == n.id, now = now, s = s, beat = beat,
                    modifier = Modifier.size(pageW, pageH)
                        .semantics { contentDescription = if (ui.deleteNote == n.id) "Confirm delete" else "${whoSent(n)}, ${agoWords(now, n.created)}. Play message" }
                        .pointerInput(n.id, ui.deleteNote) { detectTapGestures(onLongPress = { if (own) a.askDelete(n) }, onTap = { if (ui.deleteNote == n.id) a.confirmDelete(n) else a.playNote(n) }) },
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

internal fun whoSent(n: TalkNote) = TalkNoticeLogic.name(n.sender) ?: "You"

/** One voice message on the whole screen. */
@Composable
private fun NotePage(n: TalkNote, unheard: Boolean, playing: Boolean, progress: Float, asking: Boolean, now: Long, s: Dp, beat: Float, modifier: Modifier) {
    val own = n.sender == "child"
    Box(modifier, contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Canvas(Modifier.size(s * .3f)) {
                val d = size.minDimension
                drawCircle(Brush.radialGradient(listOf(talkCandyLit, talkCandy), Offset(d * .4f, d * .36f), d * .6f), d / 2f)
                if (own) mic(center, d * .42f, talkOnCandy) else person(n.sender == "parent-b", Offset(center.x, center.y + d * .04f), d * .3f)
                if (unheard) {
                    val at = Offset(d * .86f, d * .16f)
                    drawCircle(Color(0xFF45E57F).copy(alpha = .35f * beat), d * .12f, at)
                    drawCircle(Color(0xFF16A14B), d * .07f, at)
                    drawCircle(Color(0xFF45E57F), d * .06f, at)
                }
            }
            Spacer(Modifier.height(s * .025f))
            com.bunnyos.alarms.AlarmText(whoSent(n), 20, talkInk)
            com.bunnyos.alarms.AlarmText(agoWords(now, n.created), 13, talkInk.copy(alpha = .85f))
            Spacer(Modifier.height(s * .03f))
            Canvas(Modifier.size(s * .25f)) { playKnob(playing, progress, asking) }
        }
    }
}

/** The big round Play (or Pause) in the walkie's candy colour, with how far the note has played as a ring round it. */
private fun DrawScope.playKnob(playing: Boolean, progress: Float, asking: Boolean) {
    val d = size.minDimension; val c = center
    val r = d * .4f
    val ring = d * .47f
    drawCircle(talkInk.copy(alpha = .22f), ring, c, style = Stroke(d * .035f))
    if (progress >= 0f) drawArc(talkInk, -90f, 360f * progress, false, c - Offset(ring, ring), Size(ring * 2, ring * 2), style = Stroke(d * .035f, cap = StrokeCap.Round))
    drawCircle(talkCandyShade, r, c + Offset(0f, d * .03f))
    drawCircle(Brush.verticalGradient(listOf(talkCandyLit, talkCandy), c.y - r, c.y + r), r, c)
    drawArc(Color.White.copy(alpha = .5f), 205f, 60f, false, c - Offset(r * .74f, r * .74f), Size(r * 1.48f, r * 1.48f), style = Stroke(d * .04f, cap = StrokeCap.Round))
    val ink = talkOnCandy
    when {
        asking -> withTransform({ translate(c.x, c.y); scale(r * 1.1f, r * 1.1f, Offset.Zero) }) { trashGlyph() }
        playing -> for (x in listOf(-1f, 1f)) drawRoundRect(ink, Offset(c.x + x * r * .24f - r * .11f, c.y - r * .36f), Size(r * .22f, r * .72f), androidx.compose.ui.geometry.CornerRadius(r * .08f))
        else -> drawPath(Path().apply { moveTo(c.x - r * .26f, c.y - r * .4f); lineTo(c.x + r * .44f, c.y); lineTo(c.x - r * .26f, c.y + r * .4f); close() }, ink)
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

private val ledGreen = Color(0xFF5CFF8F)
private val ledGreenDeep = Color(0xFF0C7A35)
private val ledRed = Color(0xFFFF4D4D)
private val ledRedDeep = Color(0xFFB3141B)

/**
 * One walkie light: a glass bead in a dark housing, dark when off, lit in [color] as bright as [on] (0..1). A lit bead
 * throws a glow around its housing and has a hot, nearly white middle, so it reads on every system colour, its own included.
 */
private fun DrawScope.ledBead(at: Offset, r: Float, on: Float, color: Color, deep: Color) {
    if (on > 0f) drawCircle(
        androidx.compose.ui.graphics.Brush.radialGradient(listOf(color.copy(alpha = .95f * on), color.copy(alpha = .45f * on), Color.Transparent), at, r * 3.1f),
        r * 3.1f, at,
    )
    // a dark housing, as on a real walkie; its rim lights up with the bead, pale enough to show on a green screen too
    drawCircle(Color(0xA6000000), r * 1.42f, at)
    drawCircle(if (on > 0f) androidx.compose.ui.graphics.lerp(talkInk.copy(alpha = .45f), androidx.compose.ui.graphics.lerp(color, Color.White, .7f), on) else talkInk.copy(alpha = .45f), r * 1.42f, at, style = Stroke(r * .14f))
    if (on <= 0f) drawCircle(Color(0x33FFFFFF), r, at) else {
        drawCircle(deep, r, at)
        drawCircle(androidx.compose.ui.graphics.lerp(deep, color, on), r * .88f, at)
        drawCircle(androidx.compose.ui.graphics.lerp(color, Color.White, .6f).copy(alpha = on), r * .45f, at)
    }
    drawCircle(Color.White.copy(alpha = .7f), r * .24f, at + Offset(-r * .36f, -r * .38f))
}

/** The message light's bead radius, in face widths; its housing, rim and glow scale with it. A quarter smaller than the first .05. */
internal const val MESSAGE_LED = .0375f

/** The light under the grille: dark, or flashing bright green while a note from Mum or Dad waits to be heard ([flash] 0..1). */
internal fun DrawScope.messageLed(c: Offset, d: Float, state: TalkLed.State, flash: Float) {
    val on = if (state == TalkLed.State.NEW) .08f + .92f * flash else 0f
    ledBead(Offset(c.x, c.y + d * InboxPeek.CENTRE_DROP), d * MESSAGE_LED, on, ledGreen, ledGreenDeep)
}

/** The light above the grille, drawn only while the walkie is offline: steady red. */
internal fun DrawScope.offlineLed(at: Offset, d: Float) = ledBead(at, d * .026f, 1f, ledRed, ledRedDeep)

/** On a 32 x 30 grid: body 6..26 x 8..22, tail at the bottom left. */
internal val msgBubble: Path = Path().apply {
    val body = Path().apply { addRoundRect(RoundRect(Rect(6f, 8f, 26f, 22f), CornerRadius(6.5f))) }
    val tail = Path().apply { moveTo(10f, 20f); lineTo(8f, 27f); lineTo(16f, 21.5f); close() }
    op(body, tail, PathOperation.Union)
}

/** The smile inside [msgBubble], on the same grid. */
internal fun DrawScope.msgSmile(color: Color) =
    drawArc(color, 25f, 130f, false, Offset(10.6f, 7.6f), Size(10.8f, 10.8f), style = Stroke(2.1f, cap = StrokeCap.Round))
