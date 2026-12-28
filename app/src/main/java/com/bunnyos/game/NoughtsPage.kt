package com.bunnyos.game

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import com.bunnyos.face.rememberFrames
import com.bunnyos.friends.Figure
import com.bunnyos.friends.HOP_RUN_FRAMES
import com.bunnyos.friends.LOOK_TURNS
import com.bunnyos.friends.rememberFriendFrames
import com.bunnyos.pages.PageContext
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random
import androidx.compose.foundation.Canvas as ComposeCanvas

/** The game between visits: the board, whose turn, the score and how sharp the Friend has grown. */
internal object NoughtsWorld {
    val game = NoughtsGame()
    var atSplash by mutableStateOf(true)
        private set
    /** Bumped on every change the screen should show. */
    var revision by mutableIntStateOf(0)
        private set
    /** The round is over and its ending has played: the result and Play again are up. */
    var result by mutableStateOf(false)
        private set
    /** When the last mark went down: its drawing, the winning line and the ending all run from here. */
    var placedAt = 0L
        private set
    /** When the Friend's turn began, for its looking about. */
    var turnAt = 0L
        private set
    var cheer = ""
        private set
    private var loaded = false
    private var prefs: android.content.SharedPreferences? = null

    fun init(context: Context) {
        if (loaded) return
        loaded = true
        prefs = context.getSharedPreferences("noughts", Context.MODE_PRIVATE).also {
            game.restore(it.getInt("her", 0), it.getInt("watch", 0), it.getInt("draws", 0), it.getInt("level", 0))
        }
    }

    fun begin() {
        atSplash = false
        again()
    }

    /** A fresh board; the score carries on. */
    fun again() {
        result = false
        game.newRound()
        placedAt = 0L
        turnAt = SystemClock.uptimeMillis()
        revision++
    }

    /** Leaving puts the game back on its splash; the score is kept. */
    fun leave() {
        atSplash = true
        result = false
        revision++
    }

    fun play(square: Int): Boolean {
        if (result || !game.play(square)) return false
        placed()
        return true
    }

    fun watchMove() {
        if (game.watchMove() >= 0) placed()
    }

    fun showResult() {
        if (game.phase == NoughtsPhase.OVER && !result) { result = true; revision++ }
    }

    /** A tap while the ending plays: past its first moment it skips to the result. */
    fun skip(now: Long): Boolean {
        if (game.phase != NoughtsPhase.OVER || result || now - placedAt < NoughtsTimes.SKIP_AFTER) return false
        showResult()
        return true
    }

    private fun placed() {
        placedAt = SystemClock.uptimeMillis()
        turnAt = placedAt
        if (game.phase == NoughtsPhase.OVER) {
            val picks = when (game.winner) {
                Mark.HER -> HER_CHEERS
                Mark.WATCH -> WATCH_CHEERS
                Mark.NONE -> DRAW_CHEERS
            }
            cheer = picks[(game.herWins + game.watchWins + game.draws) % picks.size]
            prefs?.edit()?.putInt("her", game.herWins)?.putInt("watch", game.watchWins)?.putInt("draws", game.draws)
                ?.putInt("level", game.level)?.apply()
        }
        revision++
    }

    /** Debug staging for screenshots: "play", "think", "won", "party" (her win mid-celebration), "lost" or "draw". */
    fun debugStage(name: String) {
        atSplash = false
        result = false
        game.newRound()
        if (game.phase != NoughtsPhase.HER_TURN) game.newRound()
        fun her(vararg s: Int) = s.forEach { game.play(it) }
        // the Friend's squares are set by hand so the staged board is always the same
        fun watch(s: Int) { game.watchMove(at = s) }
        when (name) {
            "play" -> { her(4); watch(0); her(2); watch(6) }
            "think" -> { her(4); watch(0); her(2) }
            "won", "party" -> { her(0); watch(4); her(1); watch(6); her(2) }
            "lost" -> { her(0); watch(4); her(1); watch(2); her(8); watch(6) }
            "draw" -> { her(0); watch(4); her(8); watch(1); her(7); watch(6); her(2); watch(5); her(3) }
            else -> return
        }
        val now = SystemClock.uptimeMillis()
        placedAt = now - if (name == "party") 1900 else 2000
        turnAt = now
        if (game.phase == NoughtsPhase.OVER) {
            cheer = when (game.winner) { Mark.HER -> HER_CHEERS[0]; Mark.WATCH -> WATCH_CHEERS[0]; Mark.NONE -> DRAW_CHEERS[0] }
            result = name != "party"
        }
        revision++
    }

    private val HER_CHEERS = listOf("Clever you!", "Hooray!", "Super play!")
    private val WATCH_CHEERS = listOf("So close!", "Nearly had it!", "Have another go!")
    private val DRAW_CHEERS = listOf("Neck and neck!", "Great minds!", "Nobody wins!")
}

/** The round's ending, in milliseconds after its last mark. */
internal object NoughtsTimes {
    const val THINK = 750L
    const val LINE_START = 280L
    const val LINE = 520L
    /** Her win: the party starts as the line lands, and fills the screen for a few seconds. */
    const val PARTY_START = 760L
    const val PARTY = 3800L
    const val SKIP_AFTER = 450L

    fun end(winner: Mark): Long = when (winner) {
        Mark.HER -> PARTY_START + PARTY
        Mark.WATCH -> 2100L
        Mark.NONE -> 1700L
    }
}

/** Where things sit, in a 400-wide dial: the grid clear of the round edge and of the side swipe strips (about 38 each side). */
internal object NoughtsDial {
    const val SIZE = 400f
    const val GRID_LEFT = 84f
    const val GRID_TOP = 100f
    const val CELL = 232f / 3f
    const val SCORE_Y = 74f

    /** The square under ([x], [y]) in dial units, or -1. */
    fun square(x: Float, y: Float): Int {
        val col = ((x - GRID_LEFT) / CELL).toInt().takeIf { x >= GRID_LEFT && it in 0..2 } ?: return -1
        val row = ((y - GRID_TOP) / CELL).toInt().takeIf { y >= GRID_TOP && it in 0..2 } ?: return -1
        return row * 3 + col
    }

    fun centerX(square: Int) = GRID_LEFT + CELL * (square % 3 + .5f)
    fun centerY(square: Int) = GRID_TOP + CELL * (square / 3 + .5f)

    /** The play-again button, padded a little for a finger. */
    fun again(x: Float, y: Float): Boolean {
        val w = AgainButton.WIDTH * SIZE; val h = AgainButton.HEIGHT * SIZE
        return x in (SIZE - w) / 2f - 10f..(SIZE + w) / 2f + 10f && y in AgainButton.CENTER_Y * SIZE - h / 2f - 10f..AgainButton.CENTER_Y * SIZE + h / 2f + 10f
    }
}

@Composable
internal fun NoughtsPage(ctx: PageContext) {
    val context = LocalContext.current
    val view = LocalView.current
    val game = NoughtsWorld.game
    val revision = NoughtsWorld.revision
    val type = remember {
        runCatching { Typeface.Builder(context.assets, "fonts/Fredoka.ttf").setFontVariationSettings("'wght' 700, 'wdth' 100").build() }
            .getOrDefault(Typeface.DEFAULT_BOLD)
    }
    val calm = remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    val look = rememberFriendFrames(Figure.LOOK, 256)
    val hop = rememberFriendFrames(Figure.HOP, 256)
    NoughtsScene.look = remember(look) { look?.map { it.asAndroidBitmap() } }
    NoughtsScene.hop = remember(hop) { hop?.map { it.asAndroidBitmap() } }
    val sounds = remember { NoughtsSounds() }
    DisposableEffect(sounds) { onDispose { sounds.release() } }
    val frame = rememberFrames(ctx.active) { }
    LaunchedEffect(ctx.active, revision) {
        if (!ctx.active) return@LaunchedEffect
        when {
            game.phase == NoughtsPhase.WATCH_TURN -> {
                delay(NoughtsTimes.THINK)
                NoughtsWorld.watchMove()
                sounds.friend()
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
            game.phase == NoughtsPhase.OVER && !NoughtsWorld.result -> {
                val since = SystemClock.uptimeMillis() - NoughtsWorld.placedAt
                // the sounds and the buzz belong to a round just ended, not one staged or come back to
                if (since < NoughtsTimes.LINE_START + 100) {
                    when (game.winner) {
                        Mark.HER -> {
                            delay(NoughtsTimes.PARTY_START - since)
                            sounds.party()
                            // a happy buzz: a drum roll, then bright bursts in time with the fireworks
                            context.getSystemService(Vibrator::class.java)?.vibrate(VibrationEffect.createWaveform(
                                longArrayOf(0, 40, 50, 40, 50, 40, 50, 140, 260, 90, 360, 90, 300, 220),
                                intArrayOf(0, 120, 0, 150, 0, 180, 0, 255, 0, 220, 0, 220, 0, 255), -1))
                        }
                        Mark.WATCH -> { delay(NoughtsTimes.LINE_START); sounds.friendWins() }
                        Mark.NONE -> { delay(NoughtsTimes.LINE_START); sounds.draw() }
                    }
                }
                val left = NoughtsTimes.end(game.winner) - (SystemClock.uptimeMillis() - NoughtsWorld.placedAt)
                if (left > 0) delay(left)
                NoughtsWorld.showResult()
            }
        }
    }
    ComposeCanvas(
        Modifier.fillMaxSize()
            .semantics {
                contentDescription = NoughtsScene.describe(game, NoughtsWorld.result)
                if (NoughtsWorld.result) onClick("Play again") { NoughtsWorld.again(); true }
            }
            .pointerInput(ctx.active) {
                if (!ctx.active) return@pointerInput
                detectTapGestures { pos ->
                    val s = minOf(size.width, size.height)
                    val x = (pos.x - (size.width - s) / 2f) * NoughtsDial.SIZE / s
                    val y = (pos.y - (size.height - s) / 2f) * NoughtsDial.SIZE / s
                    when {
                        NoughtsWorld.result -> if (NoughtsDial.again(x, y)) {
                            view.performHapticFeedback(HapticFeedbackConstants.CONFIRM); NoughtsWorld.again()
                        }
                        game.phase == NoughtsPhase.OVER -> NoughtsWorld.skip(SystemClock.uptimeMillis())
                        else -> {
                            val sq = NoughtsDial.square(x, y)
                            if (sq >= 0 && NoughtsWorld.play(sq)) {
                                sounds.her()
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            }
                        }
                    }
                }
            },
    ) {
        @Suppress("UNUSED_EXPRESSION") frame
        @Suppress("UNUSED_EXPRESSION") revision
        val now = SystemClock.uptimeMillis()
        drawIntoCanvas { NoughtsScene.draw(it.nativeCanvas, size.width, size.height, type, now, calm) }
    }
}

/** The board, the Friend across it, the ending and the result, all on the system colour. */
internal object NoughtsScene {
    /** The Friend looking about ([LOOK_TURNS] turns, then the same blinking) and its Puddle Hop leap and giggle. */
    var look: List<Bitmap>? = null
    var hop: List<Bitmap>? = null

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val picture = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val box = RectF()
    private const val DARK_INK = 0xFF1E1B19.toInt()
    /** The Friend's picture size, and where it stands peeking over the board's top edge. */
    private const val PEEK = 128f
    private const val PEEK_TOP = 6f

    fun describe(game: NoughtsGame, result: Boolean): String = when {
        result -> "${headline(game)} You ${game.herWins}, Friend ${game.watchWins}. Play again."
        game.phase == NoughtsPhase.OVER -> headline(game)
        game.phase == NoughtsPhase.HER_TURN -> "Noughts and crosses with the Friend. Your turn: tap a square."
        else -> "Noughts and crosses. The Friend is thinking."
    }

    private fun headline(game: NoughtsGame) = when (game.winner) {
        Mark.HER -> "You won!"
        Mark.WATCH -> "Friend won!"
        Mark.NONE -> "A draw!"
    }

    fun draw(c: Canvas, w: Float, h: Float, type: Typeface, now: Long, calm: Boolean) {
        val game = NoughtsWorld.game
        c.drawColor(com.bunnyos.Ground.colour)
        val s = minOf(w, h)
        c.save()
        c.translate((w - s) / 2f, (h - s) / 2f)
        c.scale(s / NoughtsDial.SIZE, s / NoughtsDial.SIZE)
        text.typeface = type
        val since = now - NoughtsWorld.placedAt
        val t = (now % 1_000_000L) / 1000f
        if (NoughtsWorld.result) {
            result(c, game, now, calm)
        } else {
            friendOverBoard(c, game, now, since)
            NoughtsArt.board(c, fill, NoughtsDial.GRID_LEFT, NoughtsDial.GRID_TOP, NoughtsDial.CELL * 3)
            turnGlow(c, game, t, calm)
            pieces(c, game, since)
            winLine(c, game, since)
            score(c, game, NoughtsDial.SCORE_Y)
            if (game.phase == NoughtsPhase.OVER && game.winner == Mark.HER && since >= NoughtsTimes.PARTY_START)
                party(c, game, (since - NoughtsTimes.PARTY_START) / 1000f, calm)
        }
        c.restore()
    }

    // ------------------------------------------------------------------ the board

    /** "You 2" on her side of the Friend, the Friend's count on the other. */
    private fun score(c: Canvas, game: NoughtsGame, y: Float) {
        text.textSize = 23f
        text.color = com.bunnyos.Ground.ink
        c.drawText("You ${game.herWins}", 108f, y, text)
        c.drawText("Friend ${game.watchWins}", 292f, y, text)
    }

    /** The Friend peeks over the top of the board: watching her on her turn, looking about while it thinks, hopping at its win. */
    private fun friendOverBoard(c: Canvas, game: NoughtsGame, now: Long, since: Long) {
        val pics = look ?: return
        val t = now / 1000f
        var turn = 0f
        var lift = 0f
        when (game.phase) {
            NoughtsPhase.HER_TURN -> turn = sin(t * .7f) * .25f
            NoughtsPhase.WATCH_TURN -> {
                // looks across the board, side to side, while it chooses
                val u = (now - NoughtsWorld.turnAt) / NoughtsTimes.THINK.toFloat()
                turn = sin(u * PI.toFloat() * 2f)
                lift = abs(sin(u * PI.toFloat())) * 3f
            }
            NoughtsPhase.OVER -> {
                val hops = hop
                if (game.winner == Mark.WATCH && hops != null && since > NoughtsTimes.LINE_START) {
                    // a happy little hop at its own win, giggling
                    val b = abs(sin((since - NoughtsTimes.LINE_START) / 1000f * 7f)) * 14f
                    frame(c, hops[HOP_RUN_FRAMES + 1], 200f, PEEK_TOP - b, PEEK)
                    return
                }
            }
        }
        val i = ((turn * .5f + .5f) * (LOOK_TURNS - 1)).roundToInt().coerceIn(0, LOOK_TURNS - 1)
        val blink = (now / 100L) % 38L == 0L
        frame(c, pics[if (blink) i + LOOK_TURNS else i], 200f, PEEK_TOP - lift, PEEK)
    }

    private fun frame(c: Canvas, pic: Bitmap, cx: Float, top: Float, size: Float) {
        box.set(cx - size / 2f, top, cx + size / 2f, top + size)
        c.drawBitmap(pic, null, box, picture)
    }

    /** Whose turn it is, shown round the board: her candy colour breathing, or a soft white while the Friend thinks. */
    private fun turnGlow(c: Canvas, game: NoughtsGame, t: Float, calm: Boolean) {
        if (game.phase == NoughtsPhase.OVER) return
        val size = NoughtsDial.CELL * 3
        val pad = NoughtsArt.PAD
        box.set(NoughtsDial.GRID_LEFT - pad, NoughtsDial.GRID_TOP - pad, NoughtsDial.GRID_LEFT + size + pad, NoughtsDial.GRID_TOP + size + pad)
        val breathe = if (calm) .7f else .5f + .5f * sin(t * 3.4f)
        glow.maskFilter = BlurMaskFilter(7f, BlurMaskFilter.Blur.NORMAL)
        glow.strokeWidth = 7f
        if (game.phase == NoughtsPhase.HER_TURN) {
            glow.color = com.bunnyos.Ground.candy
            glow.alpha = (110 + 120 * breathe).toInt()
        } else {
            glow.color = 0xFFFFFFFF.toInt()
            glow.alpha = 70
        }
        c.drawRoundRect(box, NoughtsArt.RADIUS + 3f, NoughtsArt.RADIUS + 3f, glow)
        glow.maskFilter = null
        glow.alpha = 255
        // on her turn the empty squares shimmer, one after another, asking to be tapped
        if (game.phase == NoughtsPhase.HER_TURN && !calm) {
            for (sq in 0..8) {
                if (game.board[sq] != Mark.NONE) continue
                val wave = sin(t * 3f - (sq % 3 + sq / 3) * .8f)
                if (wave < .6f) continue
                fill.color = com.bunnyos.Ground.candy
                fill.alpha = ((wave - .6f) / .4f * 46f).toInt()
                val cx = NoughtsDial.centerX(sq); val cy = NoughtsDial.centerY(sq)
                val r = NoughtsDial.CELL / 2f - NoughtsArt.GAP
                c.drawRoundRect(cx - r, cy - r, cx + r, cy + r, 14f, 14f, fill)
            }
            fill.alpha = 255
        }
    }

    private fun pieces(c: Canvas, game: NoughtsGame, since: Long) {
        val won = game.line
        for (sq in 0..8) {
            val mark = game.board[sq]
            if (mark == Mark.NONE) continue
            val newest = sq == game.last
            val drawn = if (newest) (since / 340f).coerceIn(0f, 1f) else 1f
            // pieces on the winning line jump for joy once the line is through them
            var jump = 0f
            if (won != null && sq in won && since > NoughtsTimes.LINE_START + NoughtsTimes.LINE) {
                val k = won.indexOf(sq)
                jump = abs(sin(((since - NoughtsTimes.LINE_START - NoughtsTimes.LINE) / 1000f) * 8f - k * .7f)) * 7f
            }
            val pop = if (newest) 1f + .18f * sin((drawn * PI).toFloat()) else 1f
            val r = NoughtsDial.CELL * .31f * pop
            val cx = NoughtsDial.centerX(sq); val cy = NoughtsDial.centerY(sq) - jump
            if (mark == Mark.HER) NoughtsArt.cross(c, cx, cy, r, com.bunnyos.Ground.candy, drawn)
            else NoughtsArt.nought(c, cx, cy, r, NoughtsArt.CREAM, drawn)
        }
    }

    /** The winning line sweeps through its three, a bright beam with a sparkle at its head. */
    private fun winLine(c: Canvas, game: NoughtsGame, since: Long) {
        val l = game.line ?: return
        val u = ((since - NoughtsTimes.LINE_START) / NoughtsTimes.LINE.toFloat()).coerceIn(0f, 1f)
        if (u <= 0f) return
        val e = 1f - (1f - u) * (1f - u)
        val x0 = NoughtsDial.centerX(l[0]); val y0 = NoughtsDial.centerY(l[0])
        val x1 = NoughtsDial.centerX(l[2]); val y1 = NoughtsDial.centerY(l[2])
        // reach a little past the end squares
        val dx = (x1 - x0) * .16f; val dy = (y1 - y0) * .16f
        val ax = x0 - dx; val ay = y0 - dy
        val hx = ax + (x1 + dx - ax) * e; val hy = ay + (y1 + dy - ay) * e
        val colour = if (game.winner == Mark.HER) com.bunnyos.Ground.candy else NoughtsArt.CREAM
        glow.color = colour
        glow.alpha = 200
        glow.strokeWidth = 30f
        glow.maskFilter = BlurMaskFilter(12f, BlurMaskFilter.Blur.NORMAL)
        c.drawLine(ax, ay, hx, hy, glow)
        glow.maskFilter = null
        glow.alpha = 255
        glow.strokeWidth = 14f
        c.drawLine(ax, ay, hx, hy, glow)
        glow.color = 0xFFFFFFFF.toInt()
        glow.strokeWidth = 5f
        glow.alpha = 220
        c.drawLine(ax, ay, hx, hy, glow)
        glow.alpha = 255
        if (u < 1f) NoughtsArt.star(c, fill, hx, hy, 15f, 0xFFFFFFFF.toInt(), since / 90f)
    }

    // ------------------------------------------------------------------ her win

    private val CONFETTI = intArrayOf(
        0xFFFF5FA2.toInt(), 0xFFFFD84A.toInt(), 0xFF6FE8F2.toInt(), 0xFFB18CFF.toInt(), 0xFF7CF08C.toInt(), 0xFFFFFFFF.toInt(), 0xFFFF9A4D.toInt(),
    )

    /** The party, [p] seconds in: fireworks bursting all over, confetti falling, the Friend jumping and "You won!" bouncing. */
    private fun party(c: Canvas, game: NoughtsGame, p: Float, calm: Boolean) {
        val total = NoughtsTimes.PARTY / 1000f
        // the board steps back under a veil of the system colour
        fill.color = com.bunnyos.Ground.colour
        fill.alpha = (minOf(p / .35f, 1f) * 200f).toInt()
        c.drawRect(0f, 0f, 400f, 400f, fill)
        fill.alpha = 255
        val rnd = Random(game.herWins * 31 + 7)
        if (!calm) {
            // fireworks: each a ring of sparks that flies out, droops and fades
            for (b in 0 until 10) {
                val at = b * .3f + rnd.nextFloat() * .15f
                val x = 70f + rnd.nextFloat() * 260f
                val y = 60f + rnd.nextFloat() * 220f
                val colour = CONFETTI[rnd.nextInt(CONFETTI.size)]
                val size = 80f + 30f * rnd.nextFloat()
                val q = p - at
                if (q < 0f || q > 1.3f) continue
                val reach = size * (1f - (1f - minOf(q / .6f, 1f)).let { it * it * it })
                val fade = (1f - q / 1.3f).coerceIn(0f, 1f)
                for (k in 0 until 30) {
                    val a = k * 2 * PI / 30 + b
                    val sx = x + reach * cos(a).toFloat()
                    val sy = y + reach * sin(a).toFloat() + 30f * q * q
                    fill.color = if (k % 3 == 0) 0xFFFFFFFF.toInt() else colour
                    fill.alpha = (255 * fade).toInt()
                    c.drawCircle(sx, sy, 4.6f * (.6f + fade * .6f), fill)
                    // a fading trail behind each spark
                    fill.alpha = (110 * fade).toInt()
                    c.drawCircle(x + reach * .8f * cos(a).toFloat(), y + reach * .8f * sin(a).toFloat() + 30f * q * q * .8f, 2.6f, fill)
                }
                // its flash
                if (q < .18f) {
                    fill.color = 0xFFFFFFFF.toInt()
                    fill.alpha = ((1f - q / .18f) * 200f).toInt()
                    c.drawCircle(x, y, 16f * (1f + q * 4f), fill)
                }
            }
            fill.alpha = 255
            // confetti from the top, filling the screen
            for (k in 0 until 110) {
                val start = rnd.nextFloat() * 1.2f
                val speed = 120f + rnd.nextFloat() * 120f
                val x0 = rnd.nextFloat() * 400f
                val sway = 2f + rnd.nextFloat() * 2f
                val turns = 4f + rnd.nextFloat() * 6f
                val q = p - start
                if (q < 0f) continue
                val y = -16f + speed * q
                if (y > 420f) continue
                val x = x0 + sin(q * sway + k) * 18f
                val spin = q * turns + k
                fill.color = CONFETTI[k % CONFETTI.size]
                c.save()
                c.translate(x, y)
                c.rotate(spin * 57f)
                val flip = abs(cos(spin * 1.7f)).coerceAtLeast(.2f)
                if (k % 4 == 0) c.drawCircle(0f, 0f, 4f, fill) else c.drawRect(-6f, -3.5f * flip, 6f, 3.5f * flip, fill)
                c.restore()
            }
        }
        // the Friend jumping for joy in the middle, leaping and giggling in turn
        hop?.let { pics ->
            val bounce = .62f
            val u = if (calm) .5f else (p % bounce) / bounce
            val air = 4f * u * (1f - u)
            val pic = if (air > .35f) pics[HOP_RUN_FRAMES] else pics[HOP_RUN_FRAMES + 1]
            val size = 196f
            val squash = if (air < .12f) 1f - (.12f - air) else 1f
            val top = 128f - air * 46f
            box.set(200f - size / 2f / squash, top + size * (1f - squash), 200f + size / 2f / squash, top + size)
            c.drawBitmap(pic, null, box, picture)
        }
        // "You won!" springs in and keeps bouncing
        val grow = (p / .45f).coerceIn(.01f, 1f)
        val spring = (1f + .25f * sin(grow * PI.toFloat()) * (1f - grow) + .04f * sin(p * 9f)) * grow
        c.save()
        c.translate(200f, 92f)
        c.scale(spring, spring)
        shout(c, "You won!", 0f, 0f, 58f)
        c.restore()
        // and a small hint that it can be skipped, once it has had its moment
        if (p > 1.2f && p < total) {
            text.textSize = 18f
            text.color = com.bunnyos.Ground.ink
            text.alpha = 170
            c.drawText("Tap to go on", 200f, 372f, text)
            text.alpha = 255
        }
    }

    /** Big round words with a soft shadow, in the ground's ink. */
    private fun shout(c: Canvas, words: String, x: Float, y: Float, size: Float) {
        text.textSize = size
        text.color = 0x40000000
        text.maskFilter = BlurMaskFilter(4f, BlurMaskFilter.Blur.NORMAL)
        c.drawText(words, x + 1.5f, y + 4f, text)
        text.maskFilter = null
        text.color = com.bunnyos.Ground.ink
        c.drawText(words, x, y, text)
    }

    // ------------------------------------------------------------------ the result

    private fun result(c: Canvas, game: NoughtsGame, now: Long, calm: Boolean) {
        val t = (now % 1_000_000L) / 1000f
        val ink = com.bunnyos.Ground.ink
        // a gentle drizzle of confetti carries on after her win
        if (game.winner == Mark.HER && !calm) {
            val rnd = Random(3)
            for (k in 0 until 26) {
                val speed = 40f + rnd.nextFloat() * 40f
                val y = ((rnd.nextFloat() * 420f + t * speed) % 440f) - 20f
                val x = rnd.nextFloat() * 400f + sin(t * 1.5f + k) * 10f
                fill.color = CONFETTI[k % CONFETTI.size]
                fill.alpha = 200
                c.save(); c.translate(x, y); c.rotate(t * 90f + k * 40f)
                c.drawRect(-5f, -3f, 5f, 3f, fill)
                c.restore()
            }
            fill.alpha = 255
        }
        // the Friend over the words: giggling at either win, looking about at a draw
        val pic = when (game.winner) {
            Mark.NONE -> look?.let { it[((sin(t * .8f) * .5f + .5f) * (LOOK_TURNS - 1)).roundToInt()] }
            else -> hop?.get(HOP_RUN_FRAMES + 1)
        }
        val bob = if (calm) 0f else abs(sin(t * 3f)) * 6f
        pic?.let { frame(c, it, 200f, 12f - bob, 112f) }
        shout(c, headline(game), 200f, 166f, 48f)
        text.textSize = 26f
        text.color = ink
        text.alpha = 230
        c.drawText(NoughtsWorld.cheer, 200f, 200f, text)
        text.alpha = 255
        text.textSize = 22f
        c.drawText("You ${game.herWins}  ·  Friend ${game.watchWins}", 200f, 234f, text)
        // the one button, with room above it
        val bw = AgainButton.WIDTH * 400f; val bh = AgainButton.HEIGHT * 400f
        val left = 200f - bw / 2f; val top = AgainButton.CENTER_Y * 400f - bh / 2f
        val candy = com.bunnyos.Ground.candy
        fill.color = 0x40000000
        c.drawRoundRect(left, top + 5f, left + bw, top + bh + 5f, bh / 2f, bh / 2f, fill)
        fill.color = 0xFF000000.toInt()
        fill.shader = LinearGradient(0f, top, 0f, top + bh, NoughtsArt.mix(candy, 0xFFFFFFFF.toInt(), .35f), candy, Shader.TileMode.CLAMP)
        c.drawRoundRect(left, top, left + bw, top + bh, bh / 2f, bh / 2f, fill)
        fill.shader = null
        text.textSize = AgainButton.TEXT * 400f
        text.color = if (com.bunnyos.faces.FaceContrast.isDark(candy)) 0xFFFFFFFF.toInt() else DARK_INK
        c.drawText("Play again", 200f, top + bh / 2f - (text.ascent() + text.descent()) / 2f, text)
    }
}

/** The pieces and the board, shared by the game and its splash. */
internal object NoughtsArt {
    const val CREAM = 0xFFFFF4E6.toInt()
    /** How far the board's tray reaches past the squares, its corner, and the gap round each square (in a 232-wide board). */
    const val PAD = 9f
    const val RADIUS = 30f
    const val GAP = 4f
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val path = Path()

    fun mix(a: Int, b: Int, t: Float): Int {
        fun ch(shift: Int) = (((a shr shift) and 255) * (1f - t) + ((b shr shift) and 255) * t).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /** A glossy tray a deep shade of the system colour, with nine sunken squares. */
    fun board(c: Canvas, fill: Paint, left: Float, top: Float, size: Float) {
        val ground = com.bunnyos.Ground.colour
        val deep = mix(ground, 0xFF000000.toInt(), .5f)
        val k = size / 232f
        val r = RADIUS * k
        val pad = PAD * k
        // its shadow on the ground
        fill.color = 0x55000000
        fill.maskFilter = BlurMaskFilter(10f * k, BlurMaskFilter.Blur.NORMAL)
        c.drawRoundRect(left - pad, top - pad + 8f * k, left + size + pad, top + size + pad + 8f * k, r, r, fill)
        fill.maskFilter = null
        fill.color = 0xFF000000.toInt()
        fill.shader = LinearGradient(0f, top - pad, 0f, top + size + pad, mix(deep, ground, .35f), mix(deep, 0xFF000000.toInt(), .2f), Shader.TileMode.CLAMP)
        c.drawRoundRect(left - pad, top - pad, left + size + pad, top + size + pad, r, r, fill)
        fill.shader = null
        val cell = size / 3f
        val gap = GAP * k
        val well = mix(deep, 0xFF000000.toInt(), .28f)
        for (i in 0..8) {
            val x = left + cell * (i % 3) + gap; val y = top + cell * (i / 3) + gap
            val w = cell - gap * 2
            fill.shader = LinearGradient(0f, y, 0f, y + w, mix(well, 0xFF000000.toInt(), .25f), mix(well, ground, .18f), Shader.TileMode.CLAMP)
            c.drawRoundRect(x, y, x + w, y + w, w * .2f, w * .2f, fill)
            fill.shader = null
        }
        // a sheen over the top half, as if lit from above, and a fine bright rim
        fill.shader = LinearGradient(0f, top - pad, 0f, top + size * .55f, 0x40FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        c.drawRoundRect(left - pad, top - pad, left + size + pad, top + size * .55f, r, r, fill)
        fill.shader = null
        fill.color = 0x30FFFFFF
        fill.style = Paint.Style.STROKE
        fill.strokeWidth = 2f * k
        c.drawRoundRect(left - pad + 1f, top - pad + 1f, left + size + pad - 1f, top + size + pad - 1f, r, r, fill)
        fill.style = Paint.Style.FILL
    }

    /** A chunky cross that draws itself, stroke by stroke, as [drawn] goes from 0 to 1: a dark underside, its colour, a shine. */
    fun cross(c: Canvas, cx: Float, cy: Float, r: Float, colour: Int, drawn: Float = 1f) {
        val d = r * .8f
        val width = r * .5f
        val first = (drawn / .55f).coerceIn(0f, 1f)
        val second = ((drawn - .45f) / .55f).coerceIn(0f, 1f)
        for (layer in 0..2) {
            val dy = when (layer) { 0 -> r * .16f; 1 -> 0f; else -> -r * .1f }
            shade.color = when (layer) { 0 -> mix(colour, 0xFF000000.toInt(), .38f); 1 -> colour; else -> mix(colour, 0xFFFFFFFF.toInt(), .55f) }
            shade.strokeWidth = if (layer == 2) width * .28f else width
            val inset = if (layer == 2) r * .22f else 0f
            val run = 2 * d - inset * 2
            if (first > 0f) c.drawLine(cx - d + inset, cy - d + dy + inset, cx - d + inset + run * first, cy - d + dy + inset + run * first, shade)
            if (second > 0f) c.drawLine(cx + d - inset, cy - d + dy + inset, cx + d - inset - run * second, cy - d + dy + inset + run * second, shade)
        }
    }

    /** A chunky ring that draws itself round as [drawn] goes from 0 to 1. */
    fun nought(c: Canvas, cx: Float, cy: Float, r: Float, colour: Int, drawn: Float = 1f) {
        val rr = r * .74f
        val sweep = 360f * drawn
        if (sweep <= 0f) return
        for (layer in 0..1) {
            shade.color = if (layer == 0) mix(colour, 0xFF000000.toInt(), .42f) else colour
            shade.strokeWidth = r * .44f
            val dy = if (layer == 0) r * .16f else 0f
            c.drawArc(cx - rr, cy - rr + dy, cx + rr, cy + rr + dy, -90f, sweep, false, shade)
        }
        // the shine on its upper left, once the ring has come round that far
        val shine = (sweep - 150f).coerceIn(0f, 70f)
        if (shine > 0f) {
            shade.color = 0xFFFFFFFF.toInt()
            shade.strokeWidth = r * .12f
            c.drawArc(cx - rr, cy - rr - r * .06f, cx + rr, cy + rr - r * .06f, 190f, shine, false, shade)
        }
    }

    /** A four-pointed sparkle turned by [spin]. */
    fun star(c: Canvas, fill: Paint, x: Float, y: Float, r: Float, colour: Int, spin: Float) {
        path.reset()
        for (k in 0 until 8) {
            val a = k * PI / 4 + spin
            val d = if (k % 2 == 0) r else r * .32f
            val px = x + d * cos(a).toFloat(); val py = y + d * sin(a).toFloat()
            if (k == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()
        fill.color = colour
        c.drawPath(path, fill)
    }
}
