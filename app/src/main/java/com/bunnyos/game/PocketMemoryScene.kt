package com.bunnyos.game

import android.content.res.Resources
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.bunnyos.R
import com.bunnyos.face.Bouncy
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

enum class MemAction { PLAY, REPLAY, RESUME }

/** Peekaboo's clay artwork, rendered straight down on clear backgrounds. */
class PeekArt(private val resources: Resources) {
    private fun load(id: Int) = ImageBitmap.imageResource(resources, id)

    val back = load(R.drawable.peek_back)
    val face = load(R.drawable.peek_face)
    val paw = load(R.drawable.peek_paw)
    val spark = load(R.drawable.peek_spark)
    val smile = load(R.drawable.peek_cloud_smile)
    val joy = load(R.drawable.peek_cloud_joy)
    val oh = load(R.drawable.peek_cloud_oh)
    private val symbols =
        mapOf(
            Sym.FLOWER to load(R.drawable.peek_flower),
            Sym.STAR to load(R.drawable.peek_star),
            Sym.HEART to load(R.drawable.peek_heart),
            Sym.MOON to load(R.drawable.peek_moon),
            Sym.CLOVER to load(R.drawable.peek_clover),
            Sym.BERRY to load(R.drawable.peek_berry),
        )

    fun symbol(sym: Sym): ImageBitmap = symbols.getValue(sym)
}

/** Per-tile motion state. Every value is a spring or a timer kicked by a game event. */
private class TileFx {
    val flip = Bouncy(360f, 0.55f)
    var matchT = -1f
    var shakeT = -1f
}

private val Plate = Color(0xFFFCF0EB)
private val Shade = Color(0xFFD9A58C)
private val Ring = Color(0xFFFF708A)
private val Cocoa = Color(0xFF6B4A4E)

/**
 * Everything Peekaboo draws and feels: a cloud peeking over a board of clay tiles. There are no
 * buttons: the opening scene deals the board by itself, and a finished board is dealt again by a
 * tap. Positions are fractions of the screen edge.
 */
class PocketMemoryScene(private val game: PocketMemoryGame) {
    var art: PeekArt? = null
    var reduceMotion = false
    /** Debug only: shows the crown focus ring without a crown. */
    var pinnedFocus = false
    /** Called with true for a firm buzz (a pair), false for a light tick. */
    var haptic: (Boolean) -> Unit = {}
    var onAction: (MemAction) -> Unit = {}
    /** Called after the player turns a tile, so the round can be written down. */
    var onFlip: () -> Unit = {}

    private var time = 0f
    private var introT = 0f
    private var doneT = 0f
    private var dealT = 9f
    private var joyUntil = 0f
    private var ohUntil = 0f
    private var sparkAt = -10f
    private var lastCrownAt = -10f
    private var pressedTile = -1

    private val tiles = List(MemTuning.PAIRS * 2) { TileFx() }
    private val hop = Bouncy(300f, 0.25f)
    private val press = Bouncy(520f, 0.5f)

    /** Run the opening scene again the next time the page is shown. */
    fun restartIntro() { introT = 0f }

    // ------------------------------------------------------------------ layout

    private fun rows(n: Int) = (n + 2) / 3

    private fun tileCentre(i: Int, n: Int): Offset {
        val x = 0.5f + (i % 3 - 1) * 0.18f
        val y = 0.574f + (i / 3 - (rows(n) - 1) / 2f) * 0.169f
        return Offset(x, y)
    }

    /** The tile under a screen fraction, using the whole cell around it so no tap falls in a gap. */
    private fun tileAt(x: Float, y: Float): Int {
        for (i in 0 until game.size) {
            val c = tileCentre(i, game.size)
            if (abs(x - c.x) <= 0.09f && abs(y - c.y) <= 0.0845f) return i
        }
        return -1
    }

    private fun introRunning() = game.phase == MemPhase.HOME || game.phase == MemPhase.PAUSED

    private fun leaveIntro() {
        onAction(if (game.phase == MemPhase.PAUSED) MemAction.RESUME else MemAction.PLAY)
    }

    // ------------------------------------------------------------------ input

    /** Finger down at screen fractions (x, y): only feedback; a tile turns when the finger lifts without swiping. */
    fun down(x: Float, y: Float) {
        if (game.phase != MemPhase.PLAYING) return
        val t = tileAt(x, y)
        if (t >= 0 && game.selectable(t)) { pressedTile = t; press.target = 1f }
    }

    fun up() { press.target = 0f; pressedTile = -1 }

    /** A completed tap. */
    fun tap(x: Float, y: Float) {
        when (game.phase) {
            // a tap hurries the opening scene along
            MemPhase.HOME, MemPhase.PAUSED -> leaveIntro()
            MemPhase.DONE -> if (doneT > 0.8f) onAction(MemAction.REPLAY)
            MemPhase.PLAYING -> {
                val t = tileAt(x, y)
                if (t >= 0) turn(t) else if (crownShown()) turn(game.focus)
            }
        }
    }

    private fun turn(i: Int) {
        if (game.flip(i)) onFlip()
    }

    private fun crownShown() = pinnedFocus || time - lastCrownAt < 3f

    /** One crown detent (+1 forward, -1 back). */
    fun scroll(dir: Int) {
        val shown = crownShown()
        lastCrownAt = time
        // the first detent only shows where the focus is; the next ones move it
        if (game.phase == MemPhase.PLAYING && shown) game.stepFocus(dir)
    }

    // ------------------------------------------------------------------ simulation

    fun update(rawDt: Float) {
        val dt = rawDt.coerceIn(0f, 0.05f)
        time += dt
        dealT += dt
        while (game.events.isNotEmpty()) react(game.events.removeFirst())
        if (introRunning()) {
            introT += dt
            if (introT >= INTRO_SECONDS) leaveIntro()
        } else {
            introT = 0f
        }
        doneT = if (game.phase == MemPhase.DONE) doneT + dt else 0f
        hop.step(dt)
        press.step(dt)
        for (i in 0 until minOf(game.size, tiles.size)) {
            val fx = tiles[i]
            fx.flip.target = if (game.isUp(i) || game.isMatched(i)) 1f else 0f
            fx.flip.step(dt)
            if (fx.matchT >= 0f) fx.matchT += dt
            if (fx.shakeT >= 0f) { fx.shakeT += dt; if (fx.shakeT > 0.9f) fx.shakeT = -1f }
        }
    }

    private fun react(e: MemEvent) {
        val calm = reduceMotion
        when (e) {
            MemEvent.Dealt -> {
                dealT = 0f
                joyUntil = 0f; ohUntil = 0f; sparkAt = -10f
                for (t in tiles) { t.matchT = -1f; t.shakeT = -1f }
                if (!calm) hop.kick(-0.04f)
            }
            is MemEvent.Flipped -> { if (!calm) hop.kick(-0.012f); haptic(false) }
            is MemEvent.Matched -> {
                joyUntil = time + 1.2f; ohUntil = 0f; sparkAt = time
                haptic(true)
                if (!calm) hop.kick(-0.04f)
                tiles[e.a].matchT = 0f
                tiles[e.b].matchT = 0f
            }
            is MemEvent.Mismatched -> {
                ohUntil = time + 1.0f; joyUntil = 0f
                if (!calm) { tiles[e.a].shakeT = 0f; tiles[e.b].shakeT = 0f }
            }
            MemEvent.Finished -> { sparkAt = time; haptic(true) }
        }
    }

    // ------------------------------------------------------------------ drawing

    fun draw(scope: DrawScope) = with(scope) {
        val a = art ?: return
        val s = size.minDimension
        drawRect(Color.Black)
        drawCircle(Plate, s / 2f)
        if (introRunning()) intro(a, s) else board(a, s)
    }

    private fun DrawScope.image(
        img: ImageBitmap, at: Offset, w: Float, sx: Float = 1f, scale: Float = 1f, rot: Float = 0f, alpha: Float = 1f,
    ) {
        if (scale <= 0.01f || alpha <= 0.01f) return
        val h = w * img.height / img.width
        withTransform({
            if (rot != 0f) rotate(rot, at)
            scale(scale * sx, scale, at)
        }) {
            drawImage(
                img,
                dstOffset = IntOffset((at.x - w / 2f).roundToInt(), (at.y - h / 2f).roundToInt()),
                dstSize = IntSize(w.roundToInt(), h.roundToInt()),
                alpha = alpha,
            )
        }
    }

    /** A soft pool of warm shade, so a piece sits on the plate instead of floating. */
    private fun DrawScope.shade(at: Offset, rx: Float, ry: Float, alpha: Float) {
        // a gradient cannot have no size, which a piece still popping in does
        if (rx < 1f) return
        withTransform({ scale(1f, ry / rx, at) }) {
            drawCircle(
                Brush.radialGradient(0.55f to Shade.copy(alpha = alpha), 1f to Shade.copy(alpha = 0f), center = at, radius = rx),
                rx, at,
            )
        }
    }

    private fun DrawScope.tileBody(a: PeekArt, s: Float, at: Offset, f: Float, sym: Sym?, scale: Float, rot: Float) {
        if (scale <= 0.01f) return
        val w = s * 0.181f
        val faceUp = f > 0.5f
        val turn = abs(cos(PI.toFloat() * f)).coerceAtLeast(0.05f)
        shade(Offset(at.x, at.y + s * 0.014f), w * 0.62f * scale, w * 0.58f * scale, 0.42f)
        image(if (faceUp) a.face else a.back, at, w, turn, scale, rot)
        if (faceUp && sym != null && turn > 0.18f) image(a.symbol(sym), at, w * 0.73f, turn, scale, rot)
    }

    private fun easeOutBack(u: Float): Float {
        val v = u - 1f
        return 1f + 2.70158f * v * v * v + 1.70158f * v * v
    }

    /** How far along a pop-in that starts at [from] and lasts [len] seconds is, with an overshoot. */
    private fun pop(t: Float, from: Float, len: Float = 0.36f): Float {
        if (reduceMotion) return 1f
        val u = ((t - from) / len).coerceIn(0f, 1f)
        return if (u <= 0f) 0f else easeOutBack(u)
    }

    private fun DrawScope.paws(a: PeekArt, s: Float, x: Float, y: Float, spread: Float, w: Float, scale: Float = 1f) {
        for (side in intArrayOf(-1, 1)) {
            val at = Offset((x + side * spread) * s, y * s)
            shade(Offset(at.x, at.y + s * 0.012f), w * s * 0.55f * scale, w * s * 0.45f * scale, 0.3f)
            image(a.paw, at, w * s, scale = scale)
        }
    }

    private fun DrawScope.board(a: PeekArt, s: Float) {
        val n = game.size
        if (n == 0) return
        val done = game.phase == MemPhase.DONE
        val top = tileCentre(0, n).y
        val lift = if (reduceMotion) 0f else hop.x
        val cloudY = top - 0.154f + lift
        val cloud = when {
            done || time < joyUntil -> a.joy
            time < ohUntil -> a.oh
            else -> a.smile
        }
        // the cloud rises from behind the top row as the board is dealt
        val rise = pop(dealT, 0.1f, 0.5f)
        image(cloud, Offset(s * 0.5f, s * (cloudY + (1f - rise) * 0.14f)), s * 0.36f)

        for (i in 0 until minOf(n, tiles.size)) {
            val fx = tiles[i]
            val c = tileCentre(i, n)
            var y = c.y
            if (!reduceMotion && fx.matchT >= 0f) y -= 0.03f * exp(-3.5f * fx.matchT) * abs(sin(fx.matchT * 11f))
            if (!reduceMotion && done) y -= 0.018f * abs(sin((doneT * 3f - i % 3 * 0.5f - i / 3 * 0.35f))) * exp(-doneT * 0.5f)
            val rot = if (!reduceMotion && fx.shakeT >= 0f) sin(fx.shakeT * 34f) * exp(-fx.shakeT * 5f) * 7f else 0f
            val f = if (reduceMotion) fx.flip.target else fx.flip.x
            val squash = if (pressedTile == i && !reduceMotion) 1f - 0.08f * press.x.coerceIn(0f, 1.2f) else 1f
            val rise2 = 1f + 0.07f * sin(PI.toFloat() * f.coerceIn(0f, 1f))
            tileBody(a, s, Offset(c.x * s, y * s), f, game.symbols[i], pop(dealT, i * 0.04f) * squash * rise2, rot)
        }

        if (rise > 0.9f) paws(a, s, 0.5f, top - 0.092f + lift * 0.4f, 0.093f, 0.07f)

        val since = time - sparkAt
        val sparkOn = if (done) 1f else if (since < 1.1f) 1f else 0f
        if (sparkOn > 0f) {
            val grow = if (done) 1f + 0.08f * sin(time * 6f) else pop(since, 0f, 0.25f)
            image(a.spark, Offset(s * 0.665f, s * (cloudY - 0.07f)), s * 0.095f, scale = grow)
        }

        if (game.phase == MemPhase.PLAYING && crownShown() && game.selectable(game.focus)) {
            val c = tileCentre(game.focus, n)
            val w = s * 0.19f
            drawRoundRect(
                Ring, Offset(c.x * s - w / 2f, c.y * s - w / 2f), Size(w, w), CornerRadius(w * 0.3f),
                style = Stroke(s * 0.009f),
            )
        }
    }

    /**
     * The opening scene: three tiles drop in, the cloud pops up behind them and takes hold, the
     * tiles turn over to show what is under them, and the name springs up.
     */
    private fun DrawScope.intro(a: PeekArt, s: Float) {
        val t = introT
        val still = reduceMotion
        val rise = pop(t, 0.3f, 0.55f)
        val bob = if (still) 0f else 0.006f * sin(t * 5f)
        val cloudY = 0.37f + (1f - rise) * 0.24f + bob
        if (t > 0.3f || still) {
            val cloud = when {
                t > 1.75f -> a.joy
                t > 1.15f -> a.oh
                else -> a.smile
            }
            image(cloud, Offset(s * 0.5f, s * cloudY), s * 0.55f, scale = 0.7f + 0.3f * rise)
        }
        val syms = listOf(Sym.STAR, Sym.FLOWER, Sym.HEART)
        for (j in 0 until 3) {
            val flipAt = if (j == 1) 1.05f else 1.3f + j * 0.08f
            val f = if (still) 1f else ((t - flipAt) / 0.3f).coerceIn(0f, 1f)
            val x = 0.5f + (j - 1) * 0.18f
            val y = 0.57f - if (still) 0f else 0.02f * sin(PI.toFloat() * f)
            tileBody(a, s, Offset(x * s, y * s), f, syms[j], pop(t, 0.05f + j * 0.09f), 0f)
        }
        paws(a, s, 0.5f, 0.485f + bob, 0.15f, 0.1f, pop(t, 0.75f, 0.25f))
        image(a.spark, Offset(s * 0.73f, s * 0.23f), s * 0.14f, scale = pop(t, 1.2f, 0.3f))

        val name = pop(t, 0.9f, 0.45f)
        if (name > 0.01f) {
            drawIntoCanvas { canvas ->
                val paint =
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = android.graphics.Color.rgb((Cocoa.red * 255).toInt(), (Cocoa.green * 255).toInt(), (Cocoa.blue * 255).toInt())
                        textAlign = Paint.Align.CENTER
                        typeface = Typeface.create("sans-serif-rounded", Typeface.BOLD)
                        textSize = s * 0.1f * name
                    }
                canvas.nativeCanvas.drawText("Peekaboo", s * 0.5f, s * 0.775f, paint)
            }
        }
    }

    private companion object {
        const val INTRO_SECONDS = 2.8f
    }
}
