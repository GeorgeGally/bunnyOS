package com.bunnyos.talk

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.bunnyos.MainActivity
import com.bunnyos.alarms.AlarmText
import kotlinx.coroutines.delay

/**
 * The up-front notice for a new walkie note from Mum or Dad: over whatever is showing, and over a sleeping screen, which it
 * wakes. It shows who it is from with their face and a big Play button; a tap anywhere plays the note on the Walkie page.
 * It goes by itself after a minute, or as soon as the note has been listened to, and the walkie notification and the
 * home sign stay for later.
 */
class TalkNoticeActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val wake = intent.getBooleanExtra(EXTRA_WAKE, true)
        setShowWhenLocked(true)
        setTurnScreenOn(wake)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        render()
        if (savedInstanceState == null) announce(intent)
    }

    /**
     * The buzz (and the walkie chime by day) come from the notice itself: on the watch the system stays quiet for the
     * walkie notification while it dozes, so it cannot be left to that.
     */
    private fun announce(intent: Intent) {
        val level = AlertLevel.entries.getOrNull(intent.getIntExtra(EXTRA_LEVEL, AlertLevel.CHIME.ordinal)) ?: AlertLevel.CHIME
        if (level == AlertLevel.SILENT) return
        runCatching {
            val pattern = if (level == AlertLevel.CHIME) TalkAlert.chimeVibration else TalkAlert.quietVibration
            val v = getSystemService(android.os.Vibrator::class.java)
            val effect = android.os.VibrationEffect.createWaveform(pattern, -1)
            // a message for the child, like a call coming in: not muted as a notification would be while the watch dozes
            if (android.os.Build.VERSION.SDK_INT >= 33) v.vibrate(effect, android.os.VibrationAttributes.createForUsage(android.os.VibrationAttributes.USAGE_COMMUNICATION_REQUEST))
            else v.vibrate(effect, android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_REQUEST).build())
        }
        if (level == AlertLevel.CHIME) runCatching {
            android.media.MediaPlayer().apply {
                setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                resources.openRawResourceFd(com.bunnyos.R.raw.walkie_chime).use { setDataSource(it.fileDescriptor, it.startOffset, it.length) }
                setOnCompletionListener { it.release() }
                prepare(); start()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        render()
        announce(intent)
    }

    private fun render() {
        val ids = intent.getStringArrayExtra(EXTRA_IDS)?.toList().orEmpty()
        val due = TalkDue(ids, intent.getStringArrayExtra(EXTRA_FROM)?.toSet().orEmpty())
        setContent {
            val unread by TalkUnread.ids.collectAsState()
            // Listened to on the Walkie page (or anywhere): nothing left to tell.
            LaunchedEffect(unread) { if (ids.isNotEmpty() && ids.none { it in unread }) finish() }
            LaunchedEffect(intent) { delay(SHOW_MS); finish() }
            TalkNoticeScreen(due) { play() }
        }
    }

    private fun play() {
        TalkUnread.playFirst.value = true
        startActivity(Intent(this, MainActivity::class.java).setAction(MainActivity.OPEN_BUNNYTALK)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    companion object {
        const val SHOW_MS = 60_000L
        private const val EXTRA_IDS = "ids"
        private const val EXTRA_FROM = "from"
        private const val EXTRA_WAKE = "wake"
        private const val EXTRA_LEVEL = "level"

        internal fun intent(context: Context, due: TalkDue, level: AlertLevel): Intent =
            Intent(context, TalkNoticeActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(EXTRA_IDS, due.ids.toTypedArray())
                .putExtra(EXTRA_FROM, due.from.toTypedArray())
                .putExtra(EXTRA_WAKE, level != AlertLevel.SILENT)
                .putExtra(EXTRA_LEVEL, level.ordinal)
    }
}

/** What the notice says, in two lines: who, big, then what they sent. */
internal fun TalkDue.lines(): Pair<String, String> {
    val n = if (ids.size == 1) "a message!" else "${ids.size} messages!"
    return who?.let { it.replace(" and ", " & ") to "sent you $n" } ?: ("Walkie" to if (ids.size == 1) "A message for you!" else "${ids.size} messages for you!")
}

@Composable
internal fun TalkNoticeScreen(due: TalkDue, onPlay: () -> Unit) {
    val (title, sub) = due.lines()
    val press = remember { MutableInteractionSource() }
    val beat = rememberInfiniteTransition(label = "notice")
    // A gentle bob and a slow glow on the button: lively, never a flash.
    val k by beat.animateFloat(0f, 1f, infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "bob")
    BoxWithConstraints(
        Modifier.fillMaxSize().background(talkPlate)
            .clickable(press, null, role = Role.Button, onClickLabel = "Play", onClick = onPlay)
            .semantics { contentDescription = due.line },
        contentAlignment = Alignment.Center,
    ) {
        val unit = minOf(maxWidth, maxHeight) / 192f
        val ink = talkInk
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Canvas(Modifier.size(unit * 70f)) { faces(due.from, k, ink) }
            // "Mommy & Daddy" is long for the round top: a little smaller and wider, still on one line
            AlarmText(title, if (title.length > 8) 19 else 24, ink, Modifier.width(unit * if (title.length > 8) 150f else 120f))
            AlarmText(sub, 14, ink.copy(alpha = .9f), Modifier.width(unit * 150f))
            Spacer(Modifier.height(unit * 5f))
            Box(Modifier.size(unit * 42f), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) { playButton(k) }
            }
        }
    }
}

/** Mum's or Dad's face (both, side by side, when both sent one) peeking up with walkie waves beside it. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.faces(from: Set<String>, k: Float, ink: Color) {
    val s = size.minDimension
    val c = Offset(size.width / 2f, size.height * .56f - k * s * .03f)
    val mum = "parent-b" in from
    val dad = "parent-a" in from
    // a soft candy halo behind the face, so it reads on any system colour
    drawCircle(talkCandy, s * .44f, Offset(size.width / 2f, size.height * .56f))
    drawCircle(Brush.radialGradient(listOf(talkCandyLit, talkCandy), Offset(size.width * .42f, size.height * .42f), s * .5f), s * .42f, Offset(size.width / 2f, size.height * .54f))
    when {
        mum && dad -> { person(false, c + Offset(-s * .17f, s * .04f), s * .2f); person(true, c + Offset(s * .17f, 0f), s * .2f) }
        mum || dad -> person(mum, c, s * .26f)
        else -> walkieGlyph(c, s * .26f)
    }
    for (i in 0 until 2) {
        val r = s * (.5f + i * .1f)
        val a = (.55f + .45f * k) * (1f - i * .35f)
        for (side in listOf(-1f, 1f)) {
            val start = if (side < 0) 160f else -20f
            drawArc(ink.copy(alpha = a), start, 40f, false, Offset(size.width / 2f - r, size.height * .54f - r), Size(r * 2, r * 2),
                style = Stroke(s * .035f, cap = StrokeCap.Round))
        }
    }
}

/** A little walkie-talkie for a note whose sender is not known yet. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.walkieGlyph(c: Offset, r: Float) {
    val w = r * 1.1f; val h = r * 1.5f
    drawLine(talkOnCandy, Offset(c.x + w * .32f, c.y - h * .45f), Offset(c.x + w * .32f, c.y - h * .8f), r * .14f, StrokeCap.Round)
    drawRoundRect(talkOnCandy, Offset(c.x - w / 2f, c.y - h / 2f), Size(w, h), androidx.compose.ui.geometry.CornerRadius(r * .3f))
    for (row in 0 until 2) for (col in 0 until 3) drawCircle(talkCandy, r * .07f, Offset(c.x + (col - 1) * w * .26f, c.y - h * .2f + row * h * .18f))
    drawCircle(talkCandy, r * .2f, Offset(c.x, c.y + h * .24f))
}

/** The big round Play button in the walkie's candy colour, glowing softly. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.playButton(k: Float) {
    val s = size.minDimension
    val c = Offset(size.width / 2f, size.height / 2f)
    val r = s * .46f * (1f + .03f * k)
    drawCircle(talkCandyShade, r, c + Offset(0f, s * .04f))
    drawCircle(Brush.verticalGradient(listOf(talkCandyLit, talkCandy), c.y - r, c.y + r), r, c)
    drawArc(Color.White.copy(alpha = .55f), 205f, 60f, false, Offset(c.x - r * .74f, c.y - r * .74f), Size(r * 1.48f, r * 1.48f),
        style = Stroke(s * .05f, cap = StrokeCap.Round))
    val t = r * .42f
    val tri = Path().apply {
        moveTo(c.x - t * .7f, c.y - t); lineTo(c.x + t * 1.05f, c.y); lineTo(c.x - t * .7f, c.y + t); close()
    }
    drawPath(tri, talkOnCandy)
}
