package com.bunnyos.game

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import com.bunnyos.face.Bouncy
import com.bunnyos.face.Expression
import com.bunnyos.face.FaceBrain
import com.bunnyos.face.FaceRenderer
import com.bunnyos.weather.Clay
import com.bunnyos.weather.ClayColor
import com.bunnyos.weather.circlePath
import com.bunnyos.weather.dropPath
import com.bunnyos.weather.piece
import com.bunnyos.weather.starPath
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

enum class MemAction { PLAY, REPLAY, HOME, RESUME, END, PAUSE }

private val Cream = Color(0xFFF2ECE1)
private val OrangeC = Color(0xFFFF5A1F)
private val Ink = Color(0xFF1E1B19)
private val creamClay = ClayColor(Color(0xFFFBF8F2), Color(0xFFF2ECE1), Color(0xFFC9BFAE))
private val orangeClay = ClayColor(Color(0xFFFF9A66), Color(0xFFFF5A1F), Color(0xFFC93A0A))
private val leafClay = ClayColor(Color(0xFFE3FA86), Color(0xFFC5F23C), Color(0xFF8FB61F))
private val pinkClay = ClayColor(Color(0xFFFFC4CF), Color(0xFFFF8FA3), Color(0xFFD9607A))
private val butterClay = ClayColor(Color(0xFFFFEFB8), Color(0xFFFFD96A), Color(0xFFE5A92A))
private val inkClay = ClayColor(Color(0xFF5E5650), Color(0xFF2C2826), Color(0xFF0F0D0C))
private val dishClay = ClayColor(Color(0xFFC93A0A), Color(0xFFE64A14), Color(0xFFFF8A55))
private val Origin = Offset.Zero

private class MemBurst(val x: Float, val y: Float, var t: Float = 0f)

/** Per-tile motion state. Every value is a spring or a timer kicked by a game event. */
private class TileFx {
    val flip = Bouncy(360f, 0.52f)
    var matchT = -1f
    var shakeT = -1f
}

/**
 * Everything Pocket Memory draws and feels: the companion above its tray, the tiles and what is
 * printed on them, the progress ring on the bezel and the few big buttons. Positions are fractions
 * of the screen edge so it scales from the emulator's 454 px to the watch's 450.
 */
class PocketMemoryScene(private val game: PocketMemoryGame) {
    val brain = FaceBrain(seed = 23L).apply { autonomous = false; hour = 12f }
    private val face = FaceRenderer()

    var reduceMotion = false
    /** Debug only: holds the companion in one expression for review shots. */
    var pinnedPose: Expression? = null
    /** Debug only: shows the crown focus ring without a crown. */
    var pinnedFocus = false
    /** Called with true for a firm buzz (a pair), false for a light tick. */
    var haptic: (Boolean) -> Unit = {}
    var onAction: (MemAction) -> Unit = {}
    /** Called after the player turns a tile, so the round can be written down. */
    var onFlip: () -> Unit = {}

    init { brain.snap(Expression.HAPPY) }

    private var time = 0f
    private var phaseT = 0f
    private var lastPhase = MemPhase.HOME
    private var dealT = 9f
    private var reactUntil = 0f
    private var watchTile = -1
    private var watchUntil = 0f
    private var ringShown = 0f
    private var ringKick = 0f
    private var tilesA = 0f
    private var plateA = 0f
    private var tickles = 0
    private var homeHopT = -1f
    private var lastCrownAt = -10f
    private var focusIndex = 0
    private var focusVisible = false
    private var pressedAction: MemAction? = null
    private var pressedTile = -1

    private var poseX = 0.5f
    private var poseY = 0.31f
    private var poseK = 0.62f

    private val tiles = List(6) { TileFx() }
    private val bounce = Bouncy(300f, 0.22f)
    private val enter = Bouncy(240f, 0.42f, start = 1f).also { it.target = 1f }
    private val press = Bouncy(520f, 0.5f)
    private val bursts = ArrayList<MemBurst>()

    // ------------------------------------------------------------------ layout

    private class Grid(val cols: Int, val tw: Float, val th: Float, val gap: Float, val cy: Float)

    private fun grid(n: Int) = if (n <= 4) Grid(2, 0.255f, 0.255f, 0.035f, 0.565f) else Grid(3, 0.21f, 0.215f, 0.03f, 0.565f)

    private fun tileCentre(i: Int, n: Int): Offset {
        val g = grid(n)
        val rows = n / g.cols
        val col = i % g.cols
        val row = i / g.cols
        val x = 0.5f + (col - (g.cols - 1) / 2f) * (g.tw + g.gap)
        val y = g.cy + (row - (rows - 1) / 2f) * (g.th + g.gap)
        return Offset(x, y)
    }

    /** The tile under a screen fraction, using the whole cell around it so no tap falls in a gap. */
    private fun tileAt(x: Float, y: Float): Int {
        val n = game.size
        if (n == 0) return -1
        val g = grid(n)
        for (i in 0 until n) {
            val c = tileCentre(i, n)
            if (abs(x - c.x) <= (g.tw + g.gap) / 2f && abs(y - c.y) <= (g.th + g.gap) / 2f) return i
        }
        return -1
    }

    private class Btn(val action: MemAction, val cx: Float, val cy: Float, val w: Float, val h: Float)

    private fun buttons(): List<Btn> = when (game.phase) {
        MemPhase.HOME -> listOf(Btn(MemAction.PLAY, 0.5f, 0.6f, 0.34f, 0.14f))
        MemPhase.DONE -> listOf(Btn(MemAction.HOME, 0.34f, 0.6f, 0.14f, 0.14f), Btn(MemAction.REPLAY, 0.625f, 0.6f, 0.26f, 0.14f))
        MemPhase.PAUSED -> listOf(Btn(MemAction.RESUME, 0.5f, 0.58f, 0.34f, 0.14f), Btn(MemAction.END, 0.5f, 0.79f, 0.12f, 0.12f))
        else -> emptyList()
    }

    private fun hit(b: Btn, x: Float, y: Float, slop: Float = 0.03f) =
        abs(x - b.cx) <= b.w / 2f + slop && abs(y - b.cy) <= b.h / 2f + slop

    private fun onCompanion(x: Float, y: Float) = abs(x - 0.5f) < 0.24f && y < max(0.27f, poseY + 0.12f) && y > poseY - 0.17f

    // ------------------------------------------------------------------ input

    /** Finger down at screen fractions (x, y): only feedback; a tile turns when the finger lifts without swiping. */
    fun down(x: Float, y: Float) {
        val b = buttons().firstOrNull { hit(it, x, y) }
        if (b != null) { pressedAction = b.action; press.target = 1f; return }
        if (game.phase == MemPhase.PLAYING) {
            val t = tileAt(x, y)
            if (t >= 0 && game.selectable(t)) { pressedTile = t; press.target = 1f }
        }
    }

    fun up() { press.target = 0f; pressedAction = null; pressedTile = -1 }

    /** A completed tap. */
    fun tap(x: Float, y: Float) {
        buttons().firstOrNull { hit(it, x, y) }?.let { onAction(it.action); return }
        if (game.phase == MemPhase.PLAYING) {
            val t = tileAt(x, y)
            if (t >= 0) { turn(t); return }
            if (onCompanion(x, y)) { onAction(MemAction.PAUSE); return }
            if (crownShown()) turn(game.focus)
            return
        }
        if (focusVisible) { buttons().getOrNull(focusIndex)?.let { onAction(it.action); return } }
        if (game.phase != MemPhase.PLAYING && abs(x - 0.5f) < 0.22f && abs(y - poseY) < 0.17f) {
            val pick = listOf(Expression.LAUGH, Expression.LOVE, Expression.WINK, Expression.EXCITED)[tickles++ % 4]
            brain.show(pick, 1.5f, true)
            reactUntil = time + 1.6f
            if (!reduceMotion) { bounce.kick(-0.03f); homeHopT = 0f }
            haptic(false)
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
        if (game.phase == MemPhase.PLAYING) {
            // the first detent only shows where the focus is; the next ones move it
            if (shown) game.stepFocus(dir)
        } else {
            val n = buttons().size
            if (n > 0) {
                focusIndex = if (focusVisible) ((focusIndex + dir) % n + n) % n else defaultFocus()
                focusVisible = true
            }
        }
    }

    private fun defaultFocus() = when (game.phase) { MemPhase.DONE -> 1; else -> 0 }

    // ------------------------------------------------------------------ simulation

    fun update(rawDt: Float) {
        val dt = rawDt.coerceIn(0f, 0.05f)
        time += dt
        phaseT += dt
        dealT += dt
        if (game.phase != lastPhase) onPhase(lastPhase, game.phase)
        val still = reduceMotion

        while (game.events.isNotEmpty()) react(game.events.removeFirst())

        bounce.step(dt); enter.step(dt); press.step(dt)
        val n = game.size
        for (i in 0 until min(n, tiles.size)) {
            val fx = tiles[i]
            fx.flip.target = if (game.isUp(i) || game.isMatched(i)) 1f else 0f
            fx.flip.step(dt)
            if (fx.matchT >= 0f) fx.matchT += dt
            if (fx.shakeT >= 0f) { fx.shakeT += dt; if (fx.shakeT > 0.9f) fx.shakeT = -1f }
        }
        if (homeHopT >= 0f) { homeHopT += dt; if (homeHopT > 1.2f) homeHopT = -1f }

        val ease = 1f - exp(-9f * dt)
        val tilesTarget = when (game.phase) { MemPhase.PLAYING -> 1f; else -> 0f }
        tilesA += (tilesTarget - tilesA) * ease
        plateA += ((if (game.phase == MemPhase.HOME || game.phase == MemPhase.DONE) 1f else 0f) - plateA) * ease

        val (tx, ty, tk) = when (game.phase) {
            MemPhase.PLAYING -> Triple(0.5f, 0.175f, 0.56f)
            MemPhase.DONE -> Triple(0.5f, 0.31f, 0.62f)
            else -> Triple(0.5f, 0.31f, 0.62f)
        }
        poseX += (tx - poseX) * ease
        poseY += (ty - poseY) * ease
        poseK += (tk - poseK) * ease

        // the eyes follow the tile that was just turned
        if (game.phase == MemPhase.PLAYING && watchTile in 0 until n && time < watchUntil) {
            val c = tileCentre(watchTile, n)
            brain.attend(((c.x - 0.5f) / 0.3f).coerceIn(-1f, 1f), ((c.y - poseY) / 0.3f).coerceIn(-0.2f, 1f))
        }
        if (time > reactUntil && brain.expression == Expression.NEUTRAL) brain.show(Expression.HAPPY, 0f, false)
        pinnedPose?.let { if (brain.expression != it) brain.show(it, 0f, false) }
        brain.update(dt)

        val ringTarget = when (game.phase) {
            MemPhase.HOME -> 0f
            MemPhase.DONE -> 1f
            else -> if (game.pairs > 0) game.matchedPairs.toFloat() / game.pairs else 0f
        }
        ringShown = if (still) ringTarget else ringShown + (ringTarget - ringShown) * (1f - exp(-6f * dt))
        ringKick = max(0f, ringKick - dt * 2.2f)

        val it = bursts.iterator()
        while (it.hasNext()) { val b = it.next(); b.t += dt; if (b.t > 0.6f) it.remove() }
        lastPhase = game.phase
    }

    private fun onPhase(from: MemPhase, to: MemPhase) {
        phaseT = 0f
        focusVisible = false
        focusIndex = defaultFocus()
        enter.kick(-1f)
        if (reduceMotion) enter.kick(0f)
        if (to == MemPhase.HOME || to == MemPhase.PAUSED) { brain.show(Expression.HAPPY, 0f, false); reactUntil = 0f }
        if (to == MemPhase.PLAYING && from == MemPhase.PAUSED) brain.show(Expression.HAPPY, 0f, false)
    }

    private fun react(e: MemEvent) {
        val calm = reduceMotion
        val n = game.size
        when (e) {
            MemEvent.Dealt -> {
                dealT = 0f
                for (t in tiles) { t.matchT = -1f; t.shakeT = -1f }
                brain.show(Expression.EXCITED, 0.9f, false); reactUntil = time + 0.9f
                if (!calm) bounce.kick(-0.05f)
                watchTile = -1
            }
            is MemEvent.Flipped -> {
                watchTile = e.tile; watchUntil = time + 1.6f
                if (!calm) bounce.kick(-0.012f)
                haptic(false)
            }
            is MemEvent.Matched -> {
                brain.show(Expression.LOVE, 1.3f, false); reactUntil = time + 1.3f
                haptic(true)
                if (!calm) {
                    bounce.kick(-0.05f)
                    ringKick = 1f
                    for (i in intArrayOf(e.a, e.b)) {
                        tiles[i].matchT = 0f
                        val c = tileCentre(i, n)
                        bursts.add(MemBurst(c.x, c.y))
                    }
                } else { tiles[e.a].matchT = 0f; tiles[e.b].matchT = 0f }
            }
            is MemEvent.Mismatched -> {
                brain.show(Expression.THINKING, 1.0f, false); reactUntil = time + 1.0f
                if (!calm) { tiles[e.a].shakeT = 0f; tiles[e.b].shakeT = 0f }
            }
            MemEvent.Finished -> { brain.show(Expression.LAUGH, 2.4f, false); reactUntil = time + 2.4f; haptic(true) }
        }
    }

    // ------------------------------------------------------------------ drawing

    fun draw(scope: DrawScope) = with(scope) {
        val s = size.minDimension
        drawRect(Color.Black)
        // the face fills the page with black first, so it goes under everything else
        companion(s)
        dotRing(s)
        faded(tilesA) { tray(s) }
        faded(tilesA) { drawBursts(s) }
        faded(plateA) { plate(s) }
        if (game.phase == MemPhase.HOME || game.phase == MemPhase.DONE) bed(s)
        ring(s)
        buttonsDraw(s)
    }

    private inline fun DrawScope.faded(alpha: Float, block: DrawScope.() -> Unit) {
        if (alpha <= 0.01f) return
        if (alpha >= 0.99f) { block(); return }
        val paint = Paint().apply { this.alpha = alpha }
        drawContext.canvas.saveLayer(Rect(0f, 0f, size.width, size.height), paint)
        block()
        drawContext.canvas.restore()
    }

    private fun DrawScope.sprite(
        key: String, at: Offset, clay: ClayColor, scale: Float = 1f, rot: Float = 0f, alpha: Float = 1f,
        lift: Float = 0.06f, shadow: Float = 0.22f, sx: Float = 1f, shape: () -> Path,
    ) {
        if (alpha <= 0.01f || scale <= 0.01f) return
        withTransform({
            if (rot != 0f) rotate(rot, at)
            if (scale != 1f || sx != 1f) scale(scale * sx, scale, at)
        }) { piece(key, at, clay, lift, shadow, alpha, shape) }
    }

    private fun roundRect(w: Float, h: Float, r: Float) =
        Path().apply { addRoundRect(RoundRect(Rect(-w / 2f, -h / 2f, w / 2f, h / 2f), CornerRadius(r))) }

    // ---- the companion

    private fun DrawScope.companion(s: Float) {
        val sq = if (reduceMotion) 0f else bounce.x
        val cx = poseX * s
        val cy = (poseY + sq) * s
        val k = poseK
        drawIntoCanvas { c ->
            val cv = c.nativeCanvas
            cv.save()
            // the renderer paints the whole page; this puts its eye line at (cx, cy) at scale k
            cv.translate(cx, cy)
            cv.scale(k, k)
            cv.translate(-s / 2f, -(s / 2f + s / 60f))
            face.draw(cv, s, brain)
            cv.restore()
        }
    }

    // ---- the tray

    private fun DrawScope.tray(s: Float) {
        val n = game.size
        for (i in 0 until min(n, tiles.size)) well(s, i, n)
        for (i in 0 until min(n, tiles.size)) tile(s, i, n)
        if (game.phase == MemPhase.PLAYING && crownShown() && game.selectable(game.focus)) {
            val c = tileCentre(game.focus, n)
            val g = grid(n)
            val at = Offset(c.x * s, c.y * s)
            val w = g.tw * s
            val h = g.th * s
            val m = s * 0.013f
            drawRoundRect(
                Cream.copy(alpha = 0.95f), Offset(at.x - w / 2f - m, at.y - h / 2f - m),
                Size(w + m * 2f, h + m * 2f), CornerRadius(min(w, h) * 0.3f + m), style = Stroke(s * 0.006f),
            )
        }
    }

    /** A socket in the black housing for each tile: shadowed wall on the upper left, lit lip on the lower right, like Star Garden's lanes. */
    private fun DrawScope.well(s: Float, i: Int, n: Int) {
        val g = grid(n)
        val c = tileCentre(i, n)
        val w = g.tw * s + s * 0.026f
        val h = g.th * s + s * 0.026f
        val r = CornerRadius(min(w, h) * 0.3f)
        val x0 = c.x * s - w / 2f
        val y0 = c.y * s - h / 2f
        val lip = s * 0.0045f
        drawRoundRect(Color(0xFF3A3530), Offset(x0 + lip, y0 + lip), Size(w, h), r)
        drawRoundRect(Color(0xFF0A0908), Offset(x0, y0), Size(w, h), r)
        drawRoundRect(
            Brush.verticalGradient(listOf(Color(0xFF191614), Color(0xFF110F0D)), startY = y0, endY = y0 + h),
            Offset(x0 + lip * 0.6f, y0 + lip * 0.6f), Size(w - lip * 0.6f, h - lip * 0.6f), r,
        )
    }

    private fun easeOutBack(u: Float): Float {
        val c1 = 1.70158f
        val c3 = c1 + 1f
        val v = u - 1f
        return 1f + c3 * v * v * v + c1 * v * v
    }

    private fun DrawScope.tile(s: Float, i: Int, n: Int) {
        val g = grid(n)
        val fx = tiles[i]
        val still = reduceMotion
        val w = g.tw * s
        val h = g.th * s
        val m = min(w, h)
        val c = tileCentre(i, n)
        // the deal: tiles pop in one after another
        val u = ((dealT - i * 0.06f) / 0.34f).coerceIn(0f, 1f)
        val dealScale = if (still) 1f else if (u <= 0f) 0f else easeOutBack(u)
        val f = if (still) fx.flip.target else fx.flip.x
        val faceUp = f > 0.5f
        val turn = abs(cos(PI.toFloat() * f)).coerceAtLeast(0.04f)
        val rise = if (still) 1f else 1f + 0.08f * sin(PI.toFloat() * f.coerceIn(0f, 1f))
        val squash = if (pressedTile == i && !still) 1f - 0.07f * press.x.coerceIn(0f, 1.2f) else 1f
        // a pair that clicked hops, a wrong pair shakes its head
        var hop = 0f
        if (!still && fx.matchT >= 0f) hop = -0.035f * exp(-3.5f * fx.matchT) * abs(sin(fx.matchT * 11f))
        var rot = 0f
        if (!still && fx.shakeT >= 0f) rot = sin(fx.shakeT * 34f) * exp(-fx.shakeT * 5f) * 7f
        val at = Offset(c.x * s, (c.y + hop) * s)
        val scale = dealScale * rise * squash
        if (scale <= 0.01f) return
        sprite("pm.tile.${if (faceUp) "f" else "b"}.${w.toInt()}x${h.toInt()}", at, if (faceUp) creamClay else orangeClay, scale, rot, 1f, 0.07f, 0.22f, turn) {
            roundRect(w, h, m * 0.3f)
        }
        if (turn < 0.18f) return
        withTransform({ if (rot != 0f) rotate(rot, at); scale(scale * turn, scale, at) }) {
            if (faceUp) symbol(game.symbols[i], at, m) else rivet(at, m)
        }
    }

    private fun DrawScope.rivet(at: Offset, m: Float) {
        // a shallow dish around the button, lit the other way round so it reads as pressed in
        sprite("pm.dish.${m.toInt()}", at, dishClay, lift = 0f, shadow = 0f) { circlePath(Origin, m * 0.22f) }
        sprite("pm.rivet.${m.toInt()}", at, creamClay, lift = 0.05f, shadow = 0.2f) { circlePath(Origin, m * 0.14f) }
        drawCircle(Ink, m * 0.036f, at)
    }

    /** One of the three symbols, centred on [at], sized to sit in a tile of edge [m]. */
    private fun DrawScope.symbol(sym: Sym, at: Offset, m: Float, scale: Float = 1f, alpha: Float = 1f) {
        val key = "pm.${sym.name}.${m.toInt()}"
        when (sym) {
            Sym.STAR -> sprite(key, at, Clay.star, scale, 0f, alpha, 0.05f, 0.18f) { starPath(Origin, m * 0.37f) }
            Sym.FLOWER -> {
                sprite("$key.p", at, pinkClay, scale, 0f, alpha, 0.05f, 0.18f) { flowerPath(m * 0.135f) }
                sprite("$key.c", at, butterClay, scale, 0f, alpha, 0.03f, 0.12f) { circlePath(Origin, m * 0.095f) }
            }
            Sym.TULIP -> {
                val stem = Offset(at.x, at.y + m * 0.17f * scale)
                sprite("$key.s", stem, leafClay, scale, 0f, alpha, 0.03f, 0.12f) { roundRect(m * 0.06f, m * 0.36f, m * 0.03f) }
                val base = Offset(at.x, at.y + m * 0.29f * scale)
                sprite("$key.l", base, leafClay, scale, -150f, alpha, 0.04f, 0.14f) { leafPath(m * 0.27f) }
                sprite("$key.l", base, leafClay, scale, -30f, alpha, 0.04f, 0.14f) { leafPath(m * 0.27f) }
                sprite("$key.b", Offset(at.x, at.y - m * 0.07f * scale), orangeClay, scale, 0f, alpha, 0.05f, 0.18f) { tulipPath(m) }
            }
        }
    }

    /** A tulip cup: a tall middle petal between two round ones, centred on the origin. */
    private fun tulipPath(m: Float): Path {
        var out = dropPath(Origin, m * 0.46f)
        for (p in listOf(circlePath(Offset(-m * 0.085f, m * 0.03f), m * 0.115f), circlePath(Offset(m * 0.085f, m * 0.03f), m * 0.115f), circlePath(Offset(0f, m * 0.06f), m * 0.125f))) {
            out = Path().apply { op(out, p, PathOperation.Union) }
        }
        return out
    }

    private fun leafPath(w: Float) = Path().apply {
        moveTo(0f, 0f)
        cubicTo(w * 0.25f, -w * 0.42f, w * 0.78f, -w * 0.4f, w, -w * 0.08f)
        cubicTo(w * 0.78f, w * 0.34f, w * 0.25f, w * 0.36f, 0f, 0f)
        close()
    }

    private fun flowerPath(d: Float): Path {
        var out = Path()
        for (i in 0 until 5) {
            val a = -PI.toFloat() / 2f + i * 2f * PI.toFloat() / 5f
            val petal = circlePath(Offset(cos(a) * d, sin(a) * d), d * 0.92f)
            out = Path().apply { op(out, petal, PathOperation.Union) }
        }
        return out
    }

    private fun DrawScope.drawBursts(s: Float) {
        for (b in bursts) {
            val u = (b.t / 0.6f).coerceIn(0f, 1f)
            val e = 1f - (1f - u) * (1f - u)
            val a = 1f - u
            val c = Offset(b.x * s, b.y * s)
            val r = s * 0.1f * e + s * 0.06f
            drawCircle(OrangeC.copy(alpha = a * 0.9f), r, c, style = Stroke(s * 0.012f * (1f - u * 0.7f)))
            for (i in 0 until 6) {
                val ang = i * 2f * PI.toFloat() / 6 + 0.4f
                val d = r * 1.2f
                drawCircle(Color(0xFFFFD96A).copy(alpha = a), s * 0.008f * (1f - u * 0.5f), Offset(c.x + cos(ang) * d, c.y + sin(ang) * d))
            }
        }
    }

    // ---- home bed and end card

    /** A convex cream plate rising from the bottom, lit from the top left like the clock dial: the bed the little tiles sit on. */
    private fun DrawScope.plate(s: Float) {
        val c = Offset(s * 0.5f, s * 1.27f)
        val r = s * 0.56f
        val clip = Path().apply { addOval(Rect(Offset(s / 2f, s / 2f), s * 0.452f)) }
        clipPath(clip) {
            drawCircle(Color(0xFFB9AE9C), r + s * 0.006f, c.plus(0f, s * 0.004f))
            drawCircle(
                Brush.radialGradient(
                    0f to Color(0xFFFBF8F2), 0.55f to Color(0xFFF2ECE1), 1f to Color(0xFFDCD3C4),
                    center = Offset(s * 0.36f, s * 0.8f), radius = r * 1.25f,
                ),
                r, c,
            )
            drawArc(
                Color.White.copy(alpha = 0.7f), 215f, 70f, false, Offset(c.x - r + s * 0.008f, c.y - r + s * 0.008f),
                Size((r - s * 0.008f) * 2f, (r - s * 0.008f) * 2f), style = Stroke(s * 0.004f, cap = StrokeCap.Round),
            )
        }
    }

    private fun Offset.plus(dx: Float, dy: Float) = Offset(x + dx, y + dy)

    /**
     * Home: three little tiles on the plate that turn over in turn, showing what the game is made of.
     * End card: the pairs that were found, face up, popping in one after another.
     */
    private fun DrawScope.bed(s: Float) {
        val done = game.phase == MemPhase.DONE
        val syms = if (done) game.symbols.distinct() else Sym.entries
        val n = syms.size
        val m = s * 0.115f
        for ((j, sym) in syms.withIndex()) {
            val dx = (j - (n - 1) / 2f) * (if (n == 3) 0.175f else 0.2f)
            val y = 0.5f + kotlin.math.sqrt(0.385f * 0.385f - dx * dx)
            var hop = 0f
            if (!reduceMotion && homeHopT >= 0f) {
                val t = homeHopT - j * 0.12f
                if (t > 0f) hop = -0.04f * exp(-4f * t) * abs(sin(t * 10f))
            }
            val at = Offset((0.5f + dx) * s, (y + hop) * s)
            val rot = dx * 70f
            val still = reduceMotion
            val scale: Float
            val f: Float
            if (done) {
                val t = ((phaseT - 0.3f - j * 0.18f) / 0.4f).coerceIn(0f, 1f)
                scale = if (still) (if (t > 0f) 1f else 0f) else if (t <= 0f) 0f else easeOutBack(t)
                f = 1f
            } else {
                scale = enter.x.coerceIn(0f, 1.2f)
                f = if (still) 1f else {
                    // a slow loop: each tile turns face up for a moment, one after another
                    val t = (time - j * 0.8f).mod(5.6f)
                    when {
                        t < 0.4f -> smooth(t / 0.4f)
                        t < 1.7f -> 1f
                        t < 2.1f -> 1f - smooth((t - 1.7f) / 0.4f)
                        else -> 0f
                    }
                }
            }
            if (scale <= 0.01f) continue
            val faceUp = f > 0.5f
            val turn = abs(cos(PI.toFloat() * f)).coerceAtLeast(0.04f)
            sprite("pm.mini.${if (faceUp) "f" else "b"}.${m.toInt()}", at, if (faceUp) inkClay else orangeClay, scale, rot, 1f, 0.07f, 0.24f, turn) {
                roundRect(m, m * 1.08f, m * 0.3f)
            }
            if (turn >= 0.18f) withTransform({ rotate(rot, at); scale(scale * turn, scale, at) }) {
                if (faceUp) symbol(sym, at, m) else rivet(at, m)
            }
        }
    }

    private fun smooth(u: Float) = u * u * (3f - 2f * u)

    // ---- bezel

    /** The compass's ring of tiny dots, inside the gauge: every 6 degrees, a bigger one on the hours, open at six for the page dots. */
    private fun DrawScope.dotRing(s: Float) {
        val c = Offset(s / 2f, s / 2f)
        val r = s * 0.443f
        for (i in 0 until 60) {
            val deg = i * 6f
            if (abs(deg - 180f) < 16f) continue
            val a = Math.toRadians((deg - 90f).toDouble())
            val hour = i % 5 == 0
            drawCircle(Cream.copy(alpha = if (hour) 0.34f else 0.16f), s * (if (hour) 0.0048f else 0.0028f), Offset(c.x + r * cos(a).toFloat(), c.y + r * sin(a).toFloat()))
        }
    }

    /** Progress, not time: the ring fills a share for every pair found. */
    private fun DrawScope.ring(s: Float) {
        val width = s * 0.02f * (1f + (if (reduceMotion) 0f else 0.6f * ringKick))
        val radius = s * 0.5f - s * 0.01f - s * 0.011f - width * 0.5f
        val c = Offset(s / 2f, s / 2f)
        val tl = Offset(c.x - radius, c.y - radius)
        val sz = Size(radius * 2f, radius * 2f)
        val start0 = 90f + RING_GAP / 2f
        val full = 360f - RING_GAP
        drawArc(Cream.copy(alpha = 0.10f), start0, full, false, tl, sz, style = Stroke(width, cap = StrokeCap.Round))
        val sweep = full * ringShown.coerceIn(0f, 1f)
        if (sweep < 0.5f) {
            val a = Math.toRadians(start0.toDouble())
            drawCircle(OrangeC, width / 2f, Offset(c.x + radius * cos(a).toFloat(), c.y + radius * sin(a).toFloat()))
            return
        }
        drawArc(OrangeC, start0, sweep, false, tl, sz, style = Stroke(width, cap = StrokeCap.Round))
        val hr = radius - width * 0.28f
        drawArc(
            Color(0xFFFF9A66).copy(alpha = 0.55f), start0, sweep, false,
            Offset(c.x - hr, c.y - hr), Size(hr * 2f, hr * 2f), style = Stroke(width * 0.22f, cap = StrokeCap.Round),
        )
    }

    // ---- buttons

    private fun DrawScope.buttonsDraw(s: Float) {
        val list = buttons()
        val e = enter.x.coerceIn(0f, 1.2f)
        for ((i, b) in list.withIndex()) {
            val pressed = if (pressedAction == b.action) press.x else 0f
            val primary = b.action == MemAction.PLAY || b.action == MemAction.REPLAY || b.action == MemAction.RESUME
            val breathe = if (reduceMotion || !primary) 0f else 0.018f * sin(time * 2.4f)
            val sc = e * (1f - 0.1f * pressed.coerceIn(0f, 1.2f) + breathe)
            val at = Offset(b.cx * s, b.cy * s)
            val w = b.w * s
            val h = b.h * s
            sprite("pm.btn.${b.action.name}.${s.toInt()}", at, if (primary) orangeClay else creamClay, sc, 0f, min(1f, e * 1.4f), 0.1f, 0.2f) {
                roundRect(w, h, min(w, h) / 2f)
            }
            withTransform({ scale(sc, sc, at) }) {
                glyphFor(b.action, at, h, if (primary) Cream else Ink)
                if (focusVisible && i == focusIndex) {
                    drawRoundRect(
                        Cream.copy(alpha = 0.95f), Offset(at.x - w / 2f - s * 0.014f, at.y - h / 2f - s * 0.014f),
                        Size(w + s * 0.028f, h + s * 0.028f), CornerRadius(min(w, h) / 2f + s * 0.014f), style = Stroke(s * 0.006f),
                    )
                }
            }
        }
    }

    private fun DrawScope.glyphFor(a: MemAction, at: Offset, h: Float, ink: Color) {
        val u = h * 0.5f
        when (a) {
            MemAction.PLAY, MemAction.REPLAY, MemAction.RESUME -> {
                val r = u * 0.42f
                val p = Path().apply {
                    moveTo(at.x - r * 0.62f + r * 0.1f, at.y - r)
                    lineTo(at.x + r * 0.95f, at.y)
                    lineTo(at.x - r * 0.62f + r * 0.1f, at.y + r)
                    close()
                }
                drawPath(p, ink, style = Stroke(h * 0.16f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                drawPath(p, ink)
            }
            MemAction.HOME -> {
                val r = u * 0.5f
                val p = Path().apply {
                    moveTo(at.x - r, at.y - r * 0.05f)
                    lineTo(at.x, at.y - r * 0.9f)
                    lineTo(at.x + r, at.y - r * 0.05f)
                    moveTo(at.x - r * 0.68f, at.y - r * 0.15f)
                    lineTo(at.x - r * 0.68f, at.y + r * 0.8f)
                    lineTo(at.x + r * 0.68f, at.y + r * 0.8f)
                    lineTo(at.x + r * 0.68f, at.y - r * 0.15f)
                }
                drawPath(p, ink, style = Stroke(h * 0.09f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            MemAction.END -> {
                val r = u * 0.28f
                drawRoundRect(ink, Offset(at.x - r, at.y - r), Size(r * 2f, r * 2f), CornerRadius(r * 0.4f))
            }
            MemAction.PAUSE -> {}
        }
    }

    private companion object {
        /** Degrees left open at the bottom of the ring for the page dots. */
        const val RING_GAP = 30f
    }
}
