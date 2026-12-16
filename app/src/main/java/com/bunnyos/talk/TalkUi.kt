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
import androidx.compose.ui.input.pointer.pointerInput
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
    val mum: Boolean = false,
    val dad: Boolean = true,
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
    val pick: (Recipient) -> Unit = {}, val undo: () -> Unit = {},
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
private fun DrawScope.undoGlyph(c: Offset, r: Float, color: Color) {
    drawArc(color, 40f, 270f, false, c - Offset(r * .38f, r * .38f), Size(r * .76f, r * .76f), style = Stroke(r * .15f, cap = StrokeCap.Round))
    drawLine(color, c + Offset(-r * .1f, -r * .5f), c + Offset(-r * .42f, -r * .36f), r * .15f, StrokeCap.Round)
    drawLine(color, c + Offset(-r * .42f, -r * .36f), c + Offset(-r * .26f, -r * .02f), r * .15f, StrokeCap.Round)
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
                val cs = maxOf(48.dp, s * .15f)
                ToyButton(Modifier.size(cs).then(place(.5f, .865f, cs)), "Cancel", a.cancelPair) { backArrow() }
            }
            TalkMode.INBOX -> {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = s * .16f, bottom = s * .2f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ToyButton(Modifier.size(maxOf(48.dp, s * .2f)), "Back", a.closeInbox) { backArrow() }
                    if (ui.notes.isEmpty()) { Spacer(Modifier.height(s * .1f)); Soft("No messages yet", 14, soft) }
                    ui.notes.take(30).forEach { n ->
                        val mum = n.sender == "parent-b"; val own = n.sender == "child"
                        Row(Modifier.fillMaxWidth(.86f).background(Color(0xFFFFFBF4), androidx.compose.foundation.shape.RoundedCornerShape(28.dp)).padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Canvas(Modifier.size(32.dp)) { person(if (own) n.recipients.startsWith("Mum") else mum, center, size.width * .4f) }
                            Column(Modifier.weight(1f)) {
                                Soft((n.duration / 1000).coerceAtLeast(1).toString() + "s", 14)
                                if (own) Soft(if (n.listened) "Heard" else if (n.received) "Arrived" else "Sent", 10, soft)
                            }
                            ToyButton(Modifier.size(48.dp), "Play", { a.playNote(n) }) { playGlyph() }
                            if (own) { if (ui.deleteNote == n.id) ToyButton(Modifier.size(48.dp), "Confirm delete", { a.confirmDelete(n) }) { checkArt() } else ToyButton(Modifier.size(48.dp), "Delete", { a.askDelete(n) }) { trashGlyph() } }
                        }
                    }
                }
            }
            TalkMode.HOME -> {
                GrilleFace(ui, t, centred)
                val arcR = s * .45f
                val strip = s * .2f
                Box(Modifier.offset(maxWidth / 2 + s * .3f, maxHeight / 2 - s * .3f).size(strip, s * .6f)
                    .semantics { contentDescription = "Who to send to" }
                    .pointerInput(Unit) { detectTapGestures { o -> a.pick(Recipient.atHeight((o.y - size.height / 2f) / arcR.toPx())) } })
                val area = s * .72f
                Box(place(.5f, .5f, area).size(area).semantics { contentDescription = if (ui.unread != null) "Tap to play, hold to talk" else "Hold to talk, release to send, slide away to cancel" }.then(gesture))
                val slot = maxOf(48.dp, s * .14f)
                val bottom = place(.5f, .87f, slot)
                if (ui.sentAgo >= 0f && !ui.recording) {
                    val left = (1f - ui.sentAgo / 5f).coerceIn(0f, 1f)
                    Canvas(bottom.size(slot).semantics { contentDescription = "Undo send" }.clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = a.undo)) {
                        drawArc(toyOrange, -90f, 360f * left, false, Offset(2f, 2f), Size(size.width - 4f, size.height - 4f), style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
                        withTransform({ translate(center.x, center.y); scale(size.width * .25f, size.width * .25f, Offset.Zero) }) { undoGlyph(Offset.Zero, 1f, toyOrange) }
                    }
                } else if (!ui.recording) {
                    if (ui.failed > 0) ToyButton(bottom.size(slot), "Discard unsent notes", a.discardFailed) { drawCircle(toyOrange, .36f); drawLine(Color.White, Offset(0f, -.18f), Offset(0f, .05f), .12f, StrokeCap.Round); drawCircle(Color.White, .065f, Offset(0f, .2f)) }
                    else if (ui.hasNotes && ui.unread == null) ToyButton(bottom.size(slot * .8f).offset(slot * .1f, slot * .1f), "Voice notes", a.openInbox) { for (k in -1..1) drawCircle(Color(0xFFB9ADA3), .09f, Offset(k * .3f, 0f)) }
                }
            }
        }
    }
}

/** Debug builds only: `run-as` writes a state name to files/talk-demo so every look can be checked without a server. */
internal fun demoUi(name: String, t: Float): TalkUi {
    val notes = listOf(TalkNote("a", "parent-b", "You", 4000, "", true, false), TalkNote("b", "child", "Dad", 6000, "", true, true), TalkNote("c", "child", "Mum", 3000, "", false, false))
    val wave = List(30) { (.35f + .35f * sin(it * .7f + t * 5f)).coerceIn(0f, 1f) }
    return when (name) {
        "mum" -> TalkUi(mum = true, dad = false)
        "ambient" -> TalkUi(ambient = true)
        "both" -> TalkUi(mum = true, dad = true)
        "recording" -> TalkUi(recording = true, levels = wave, elapsed = 7f)
        "away" -> TalkUi(recording = true, away = true, levels = wave, elapsed = 3f, status = "Release to cancel")
        "sent" -> TalkUi(sentAgo = 1.4f + (t % 3f), hasNotes = true)
        "sent-pulse" -> TalkUi(sentAgo = .5f, hasNotes = true)
        "incoming" -> TalkUi(unread = notes[0], unreadCount = 2, hasNotes = true)
        "playing" -> TalkUi(unread = notes[0], unreadCount = 2, playing = true, levels = wave, hasNotes = true)
        "pair" -> TalkUi(mode = TalkMode.PAIR)
        "code" -> TalkUi(mode = TalkMode.CODE, code = "042917", codeLeft = .62f)
        "setup" -> TalkUi(mode = TalkMode.SETUP_NEEDED)
        "error" -> TalkUi(status = "Offline", error = true, pending = 1)
        "failed" -> TalkUi(failed = 1, status = "Some notes not sent", error = true)
        "inbox" -> TalkUi(mode = TalkMode.INBOX, notes = notes)
        else -> TalkUi()
    }
}
