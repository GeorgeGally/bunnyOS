package com.bunnyos.voice

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The few short things the Friend says on screen when she cannot talk, each with its own tiny icon. */
internal enum class VoiceNotice(val words: String, val icon: NoticeIcon) {
    NO_WIFI(VoiceSettings.NO_CONNECTION_LINE, NoticeIcon.WIFI),
    VOICE_OFF(VoiceSettings.OFF_LINE, NoticeIcon.POWER),
    UNPAIRED(VoiceSettings.UNPAIRED_LINE, NoticeIcon.LINK),
    NO_MIC("I can't hear you", NoticeIcon.MIC),
    NO_SOUND("I can't talk now", NoticeIcon.SPEAKER);

    companion object {
        /** The notice a line stands for, or null for ordinary hints such as "Hold to talk". */
        fun of(line: String?): VoiceNotice? = when (line) {
            VoiceSettings.NO_CONNECTION_LINE -> NO_WIFI
            VoiceSettings.OFF_LINE -> VOICE_OFF
            VoiceSettings.UNPAIRED_LINE, VoiceSettings.REPAIR_LINE -> UNPAIRED
            VoiceSession.CANNOT_HEAR, VoiceSession.NO_MIC, VoiceSession.NO_WORDS -> NO_MIC
            else -> null
        }

        /** How long one stays up before it fades by itself. */
        const val SHOWN_MS = 3600L
        const val FADE_MS = 450
    }
}

internal enum class NoticeIcon { WIFI, POWER, LINK, MIC, SPEAKER }

private val INK = Color(0xff5a3340)
private val CREAM = Color(0xfffff6e8)
private val CORAL = Color(0xffe0485f)

/**
 * One short line, big and centred on the round screen, with a tiny icon above it. It bounces in, fades out after
 * [VoiceNotice.SHOWN_MS] or on a tap, and sits on a soft cream pill below the Friend, who shrinks up out of its way so her face stays visible.
 * [seq] restarts the animation when the same notice is shown again.
 */
@Composable
internal fun VoiceNoticeView(notice: VoiceNotice, seq: Int, onDone: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val font = remember { FontFamily(Font("fonts/Fredoka.ttf", context.assets, FontWeight.SemiBold)) }
    val pop = remember(seq) { Animatable(.55f) }
    val wobble = remember(seq) { Animatable(-9f) }
    val alpha = remember(seq) { Animatable(0f) }
    LaunchedEffect(seq) {
        alpha.animateTo(1f, tween(140))
    }
    LaunchedEffect(seq) { pop.animateTo(1f, spring(dampingRatio = .38f, stiffness = Spring.StiffnessMediumLow)) }
    LaunchedEffect(seq) { wobble.animateTo(0f, spring(dampingRatio = .28f, stiffness = Spring.StiffnessLow)) }
    LaunchedEffect(seq) {
        kotlinx.coroutines.delay(VoiceNotice.SHOWN_MS - VoiceNotice.FADE_MS)
        alpha.animateTo(0f, tween(VoiceNotice.FADE_MS))
        onDone()
    }
    BoxWithConstraints(modifier.fillMaxSize().padding(bottom = 40.dp), contentAlignment = Alignment.BottomCenter) {
        // the biggest size at which no word breaks and the line fits in at most two lines
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val room = with(density) { (maxWidth * .72f - 28.dp).roundToPx() }
        val base = TextStyle(fontFamily = font, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        val size = remember(notice, room, density.fontScale) {
            var sp = 27
            while (sp > 14) {
                val st = base.copy(fontSize = sp.sp, lineHeight = (sp * 1.1f).sp)
                val whole = measurer.measure(notice.words, st, constraints = Constraints(maxWidth = room))
                val widest = notice.words.split(' ').maxOf { measurer.measure(it, st).size.width }
                if (widest <= room && whole.lineCount <= 2) break
                sp--
            }
            sp
        }
        val shape = base.copy(fontSize = size.sp, lineHeight = (size * 1.1f).sp)
        Column(
            Modifier
                .width(maxWidth * .72f)
                .graphicsLayer { scaleX = pop.value; scaleY = pop.value; rotationZ = wobble.value; this.alpha = alpha.value }
                .background(Color(0xf5fff6e8), RoundedCornerShape(30.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .semantics { contentDescription = notice.words }
                .clickable(remember { MutableInteractionSource() }, null) { onDone() },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Canvas(Modifier.size(38.dp)) { drawNoticeIcon(notice.icon) }
            BasicText(notice.words, style = shape.copy(color = INK))
        }
    }
}

private fun DrawScope.mark(block: DrawScope.(Color, Float) -> Unit) {
    val w = size.minDimension * .085f
    block(CREAM, w * 2.1f)
    block(INK, w)
}

private fun DrawScope.drawNoticeIcon(icon: NoticeIcon) {
    val s = size.minDimension
    mark { color, w ->
        val stroke = Stroke(w, cap = StrokeCap.Round)
        when (icon) {
            NoticeIcon.WIFI -> {
                val base = Offset(s * .5f, s * .74f)
                for (i in 1..3) {
                    val r = s * .17f * i
                    drawArc(color, 225f, 90f, false, Offset(base.x - r, base.y - r), Size(r * 2, r * 2), style = stroke)
                }
                drawCircle(color, w * .55f, base)
            }
            NoticeIcon.POWER -> {
                val r = s * .3f
                drawArc(color, -60f, 300f, false, Offset(s * .5f - r, s * .56f - r), Size(r * 2, r * 2), style = stroke)
                drawLine(color, Offset(s * .5f, s * .14f), Offset(s * .5f, s * .5f), w, StrokeCap.Round)
            }
            NoticeIcon.LINK -> {
                val r = s * .2f
                drawCircle(color, r, Offset(s * .32f, s * .5f), style = stroke)
                drawCircle(color, r, Offset(s * .68f, s * .5f), style = stroke)
            }
            NoticeIcon.SPEAKER -> {
                val horn = androidx.compose.ui.graphics.Path().apply {
                    moveTo(s * .14f, s * .38f); lineTo(s * .28f, s * .38f); lineTo(s * .48f, s * .2f)
                    lineTo(s * .48f, s * .8f); lineTo(s * .28f, s * .62f); lineTo(s * .14f, s * .62f); close()
                }
                drawPath(horn, color, style = Stroke(w, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
                drawArc(color, -45f, 90f, false, Offset(s * .42f, s * .32f), Size(s * .36f, s * .36f), style = stroke)
            }
            NoticeIcon.MIC -> {
                drawRoundRect(color, Offset(s * .38f, s * .08f), Size(s * .24f, s * .44f), androidx.compose.ui.geometry.CornerRadius(s * .12f), style = stroke)
                drawArc(color, 20f, 140f, false, Offset(s * .24f, s * .22f), Size(s * .52f, s * .5f), style = stroke)
                drawLine(color, Offset(s * .5f, s * .72f), Offset(s * .5f, s * .88f), w, StrokeCap.Round)
            }
        }
    }
    // the little cross that says "not working", in coral over a cream halo, at the lower right of every icon
    val c = Offset(s * .84f, s * .82f)
    val d = s * .1f
    for ((color, w) in listOf(CREAM to s * .2f, CORAL to s * .1f)) {
        drawLine(color, Offset(c.x - d, c.y - d), Offset(c.x + d, c.y + d), w, StrokeCap.Round)
        drawLine(color, Offset(c.x - d, c.y + d), Offset(c.x + d, c.y - d), w, StrokeCap.Round)
    }
}
