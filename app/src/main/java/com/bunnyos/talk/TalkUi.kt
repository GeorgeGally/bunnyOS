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
)

internal class TalkActions(
    val pickMum: () -> Unit = {}, val pickDad: () -> Unit = {}, val undo: () -> Unit = {},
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
private fun Face(mum: Boolean, selected: Boolean, size: Dp, label: String, onClick: () -> Unit) {
    val scale by animateFloatAsState(if (selected) 1f else .8f, label = "FaceScale")
    val glow by animateFloatAsState(if (selected) 1f else 0f, label = "FaceGlow")
    Canvas(Modifier.size(size).semantics { contentDescription = label + if (selected) ", selected" else "" }
        .clickable(remember { MutableInteractionSource() }, null, role = Role.Checkbox, onClick = onClick)) {
        val c = center; val r = this.size.width * .34f * scale
        if (glow > 0f) drawCircle(Brush.radialGradient(listOf((if (mum) mumPink else dadBlue).copy(alpha = .85f * glow), Color.Transparent), c, this.size.width * .5f), this.size.width * .5f, c)
        person(mum, c, r)
    }
}

@Composable
private fun Ring(size: Dp, modifier: Modifier = Modifier, label: String, onClick: () -> Unit, art: DrawScope.() -> Unit) {
    ToyButton(modifier.size(size), label, onClick, art)
}

@Composable
private fun RecordButton(ui: TalkUi, t: Float, size: Dp, gesture: Modifier) {
    val sent = ui.sentAgo >= 0f && !ui.recording
    val press by animateFloatAsState(if (ui.recording) 1.08f else 1f, label = "RecordScale")
    Canvas(Modifier.size(size).semantics { contentDescription = "Hold to record, release to send, slide away to cancel" }.then(gesture)) {
        val w = this.size.width; val c = center; val r = w * .31f * press
        if (ui.recording) {
            val n = 30; val levels = ui.levels
            for (i in 0 until n) {
                val a = (i / n.toFloat()) * 2 * PI.toFloat() - PI.toFloat() / 2
                val lv = (levels.getOrElse(levels.size - 1 - (i % maxOf(1, levels.size)).coerceAtMost(maxOf(0, levels.size - 1))) { 0f }).coerceIn(0f, 1f)
                val len = r * (.08f + .34f * lv) + r * .03f * sin(t * 6f + i)
                val from = c + Offset(cos(a), sin(a)) * (r * 1.16f)
                val to = c + Offset(cos(a), sin(a)) * (r * 1.16f + len)
                drawLine((if (ui.away) soft else recordDeep).copy(alpha = .9f), from, to, r * .09f, StrokeCap.Round)
            }
            drawArc(Color(0x33E56F91), -90f, 360f, false, c - Offset(r * 1.08f, r * 1.08f), Size(r * 2.16f, r * 2.16f), style = Stroke(r * .05f))
            drawArc(recordDeep, -90f, 360f * (ui.elapsed / 30f).coerceIn(0f, 1f), false, c - Offset(r * 1.08f, r * 1.08f), Size(r * 2.16f, r * 2.16f), style = Stroke(r * .05f, cap = StrokeCap.Round))
        }
        if (sent) {
            val p = (ui.sentAgo / .9f).coerceIn(0f, 1f)
            if (p < 1f) drawCircle(mint.copy(alpha = .7f * (1f - p)), r * (1.1f + .7f * p), c, style = Stroke(r * .1f * (1f - p)))
        }
        val tone = when { ui.away -> Triple(Color(0xFFF2EEEC), Color(0xFFD9D0CD), Color(0xFFB9ADA9)); sent -> Triple(Color.White, mint, Color(0xFF93BE9C)); ui.recording -> Triple(Color(0xFFFFD3DF), recordDeep, Color(0xFFBC4A6B)); else -> Triple(Color(0xFFFFE3EB), record, Color(0xFFD9779A)) }
        val pop = if (sent) 1f + .08f * sin((ui.sentAgo * 5f).coerceAtMost(PI.toFloat())) else 1f
        ball(c, r * pop, tone.first, tone.second, tone.third)
        if (sent) check(c, r * .8f, Color.White) else if (!ui.recording) mic(c, r * .9f, Color.White)
        else drawRoundRect(Color.White, c - Offset(r * .24f, r * .24f), Size(r * .48f, r * .48f), androidx.compose.ui.geometry.CornerRadius(r * .14f))
        if (ui.pending > 0 && !sent && !ui.recording) drawCircle(Color(0xFFF6C24F), r * .13f, c + Offset(r * .72f, -r * .72f))
    }
}

@Composable
private fun BubbleButton(modifier: Modifier, unread: TalkNote?, playing: Boolean, t: Float, size: Dp, onClick: () -> Unit) {
    val pulse = if (unread != null) 1f + .06f * sin(t * 4f) else 1f
    val label = if (unread != null) "Play new message" else "Voice notes"
    Canvas(modifier.size(size).semantics { contentDescription = label }.clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = onClick)) {
        val c = center + Offset(0f, -this.size.height * .04f); val r = this.size.width * .36f * pulse
        val body = if (unread == null) Color(0xFFE6DACB) else if (unread.sender == "parent-b") mumPink else dadBlue
        val rim = if (unread == null) Color(0xFFC9B9A5) else if (unread.sender == "parent-b") Color(0xFFD998B3) else Color(0xFF8CB3CE)
        val tail = androidx.compose.ui.graphics.Path().apply { moveTo(c.x - r * .5f, c.y + r * .62f); lineTo(c.x - r * .72f, c.y + r * 1.12f); lineTo(c.x - r * .05f, c.y + r * .9f); close() }
        drawPath(tail, rim)
        ball(c, r, Color.White, body, rim)
        if (unread != null) { person(unread.sender == "parent-b", c + Offset(0f, r * .02f), r * .62f) }
        else for (k in -1..1) drawCircle(Color.White, r * .1f, c + Offset(k * r * .34f, 0f))
        if (playing) drawArc(Color(0xFF7BBF8B), -90f, 360f, false, c - Offset(r * 1.2f, r * 1.2f), Size(r * 2.4f, r * 2.4f), style = Stroke(r * .08f, cap = StrokeCap.Round))
    }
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
        val hit = maxOf(48.dp, s * .26f)
        when (ui.mode) {
            TalkMode.SETUP_NEEDED -> {
                Canvas(Modifier.size(s * .5f).then(place(.5f, .45f, s * .5f))) { person(true, center, size.width * .36f) }
                Box(Modifier.fillMaxWidth().offset(y = maxHeight * .7f), contentAlignment = Alignment.Center) { Soft("Ask a parent", 14, soft) }
            }
            TalkMode.PAIR -> {
                val bs = s * .42f
                ToyButton(Modifier.size(bs).then(place(.5f, .5f, bs)), "Pair with family", a.pair) { drawLinkGlyph() }
            }
            TalkMode.CODE -> {
                Canvas(Modifier.fillMaxSize()) {
                    val c = center; val rr = size.minDimension / 2 - 7.dp.toPx()
                    drawArc(Color(0x22674557), -90f, 360f, false, c - Offset(rr, rr), Size(rr * 2, rr * 2), style = Stroke(5.dp.toPx(), cap = StrokeCap.Round))
                    drawArc(mumPink, -90f, 360f * ui.codeLeft, false, c - Offset(rr, rr), Size(rr * 2, rr * 2), style = Stroke(5.dp.toPx(), cap = StrokeCap.Round))
                    if (ui.code.length == 6) drawIntoCanvas { cv ->
                        val big = size.minDimension * .2f
                        MusicType.draw(cv.nativeCanvas, ui.code.substring(0, 3), c.x, c.y - big * .95f, big, MusicType.Tone.INK, 1f)
                        MusicType.draw(cv.nativeCanvas, ui.code.substring(3), c.x, c.y + big * .5f, big, MusicType.Tone.INK, 1f)
                    }
                }
                val cs = maxOf(48.dp, s * .2f)
                ToyButton(Modifier.size(cs).then(place(.5f, .81f, cs)), "Cancel", a.cancelPair) { backArrow() }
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
                val faceBox = s * .33f
                Box(place(.3f, .265f, faceBox).size(faceBox)) { Face(true, ui.mum, faceBox, "Mum", a.pickMum) }
                Box(place(.7f, .265f, faceBox).size(faceBox)) { Face(false, ui.dad, faceBox, "Dad", a.pickDad) }
                val rs = s * .5f
                Box(place(.5f, .555f, rs).size(rs)) { RecordButton(ui, t, rs, gesture) }
                val slot = maxOf(48.dp, s * .21f)
                val bottom = place(.5f, .845f, slot)
                if (ui.sentAgo >= 0f && !ui.recording) {
                    val left = (1f - ui.sentAgo / 5f).coerceIn(0f, 1f)
                    Box(bottom.size(slot)) {
                        Canvas(Modifier.fillMaxSize()) { drawArc(mint, -90f, 360f * left, false, Offset(2f, 2f), Size(size.width - 4f, size.height - 4f), style = Stroke(3.dp.toPx(), cap = StrokeCap.Round)) }
                        ToyButton(Modifier.fillMaxSize(), "Undo send", a.undo) { undoGlyph(Offset.Zero, 1f, plum) }
                    }
                } else if (!ui.recording) {
                    if (ui.failed > 0) ToyButton(bottom.size(slot), "Discard unsent notes", a.discardFailed) { drawCircle(Color(0xFFE56F91), .3f); drawLine(Color.White, Offset(0f, -.16f), Offset(0f, .04f), .1f, StrokeCap.Round); drawCircle(Color.White, .05f, Offset(0f, .17f)) }
                    else if (ui.unread != null) BubbleButton(bottom, ui.unread, ui.playing, t, slot, a.playUnread)
                    else if (ui.hasNotes) BubbleButton(bottom, null, ui.playing, t, slot, a.openInbox)
                }
            }
        }
        StatusNote(ui.status, ui.error, Modifier.align(Alignment.TopCenter).padding(top = s * .02f))
    }
}

/** Debug builds only: `run-as` writes a state name to files/talk-demo so every look can be checked without a server. */
internal fun demoUi(name: String, t: Float): TalkUi {
    val notes = listOf(TalkNote("a", "parent-b", "You", 4000, "", true, false), TalkNote("b", "child", "Dad", 6000, "", true, true), TalkNote("c", "child", "Mum", 3000, "", false, false))
    val wave = List(30) { (.35f + .35f * sin(it * .7f + t * 5f)).coerceIn(0f, 1f) }
    return when (name) {
        "mum" -> TalkUi(mum = true, dad = false)
        "both" -> TalkUi(mum = true, dad = true)
        "recording" -> TalkUi(recording = true, levels = wave, elapsed = 7f)
        "away" -> TalkUi(recording = true, away = true, levels = wave, elapsed = 3f, status = "Release to cancel")
        "sent" -> TalkUi(sentAgo = 1.4f + (t % 3f), hasNotes = true)
        "incoming" -> TalkUi(unread = notes[0], hasNotes = true)
        "incoming-mum" -> TalkUi(mum = true, dad = false, unread = notes[0].copy(sender = "parent-b"), hasNotes = true)
        "pair" -> TalkUi(mode = TalkMode.PAIR)
        "code" -> TalkUi(mode = TalkMode.CODE, code = "042917", codeLeft = .62f)
        "setup" -> TalkUi(mode = TalkMode.SETUP_NEEDED)
        "error" -> TalkUi(status = "Offline", error = true, pending = 1)
        "failed" -> TalkUi(failed = 1, status = "Some notes not sent", error = true)
        "inbox" -> TalkUi(mode = TalkMode.INBOX, notes = notes)
        else -> TalkUi()
    }
}
