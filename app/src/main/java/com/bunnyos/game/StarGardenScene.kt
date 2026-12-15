package com.bunnyos.game

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import com.bunnyos.face.Bouncy
import com.bunnyos.face.Expression
import com.bunnyos.face.FaceBrain
import com.bunnyos.weather.ClayColor
import com.bunnyos.weather.Numerals
import com.bunnyos.weather.circlePath
import com.bunnyos.weather.dropPath
import com.bunnyos.weather.cloudPath
import com.bunnyos.weather.piece
import com.bunnyos.weather.starPath
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

enum class Action { PLAY, REPLAY, HOME, RESUME, END, PAUSE }

private val Ink = Color(0xFF5B4A7A)
private val Butter = Color(0xFFFFD66E)
private val GrooveOuter = Color(0xFFCDBDF2)
private val GrooveInner = Color(0xFFE2D8FA)
private val starClay = ClayColor(Color(0xFFFFF6C4), Color(0xFFFFD66E), Color(0xFFEFA93C))
private val seedClay = ClayColor(Color(0xFFF2FFEA), Color(0xFFB4EDA6), Color(0xFF6FC68A))
private val pinkClay = ClayColor(Color(0xFFFFE0E8), Color(0xFFFFA9C2), Color(0xFFE27D9F))
private val periClay = ClayColor(Color(0xFFE3EBFF), Color(0xFFA9C0F5), Color(0xFF7C95D8))
private val cloudClay = ClayColor(Color(0xFFFFFFFF), Color(0xFFEAE3F9), Color(0xFFB5A8D8))
private val bunnyClay = ClayColor(Color(0xFFFFFFF8), Color(0xFFFFEBE5), Color(0xFFEBB4A6))
private val basketClay = ClayColor(Color(0xFFFFE3B8), Color(0xFFFFC98A), Color(0xFFEB9C54))
private val whiteClay = ClayColor(Color(0xFFFFFFFF), Color(0xFFFBF7FF), Color(0xFFD3C8EC))
private val inkClay = ClayColor(Color(0xFF9382C0), Color(0xFF5B4A7A), Color(0xFF3F3159))
private val leafClay = ClayColor(Color(0xFFE2FAD2), Color(0xFFA8E293), Color(0xFF5FB873))
private val hillClay = ClayColor(Color(0xFFF1FCE8), Color(0xFFCBEEBB), Color(0xFF8ECF98))
private val soilClay = ClayColor(Color(0xFFDDBEA8), Color(0xFFBC937C), Color(0xFF8E6753))
private val Origin = Offset.Zero
private fun Offset.plus(dx: Float, dy: Float) = Offset(x + dx, y + dy)

/** Petal colours and the matching core colour, one per colour turn of the garden. */
private val petals = listOf(pinkClay, starClay, periClay)
private val cores = listOf(starClay, pinkClay, starClay)

/** Debris colours for the confetti that bursts out of a catch. */
private val confetti = listOf(Color(0xFFFFD66E), Color(0xFFFFA9C2), Color(0xFFB4EDA6), Color(0xFFFFFFFF), Color(0xFFA9C0F5))

private class Burst(val x: Float, val y: Float, val big: Boolean, var t: Float = 0f)

/**
 * Everything Star Garden draws and feels: the companion under its basket, the lanes and the things
 * that fall in them, the garden, the ring on the bezel and the few big buttons. Positions are
 * fractions of the screen edge so it scales from the emulator's 454 px to the watch's 450.
 */
class StarGardenScene(private val game: StarGardenGame) {
    val brain = FaceBrain(seed = 11L).apply { autonomous = false; hour = 12f }

    var reduceMotion = false
    /** Debug only: holds the companion in one expression for review shots. */
    var pinnedPose: Expression? = null
    /** Called with true for a firm buzz (a star), false for a light tick. */
    var haptic: (Boolean) -> Unit = {}
    var onAction: (Action) -> Unit = {}
    /** Seeds banked in the garden; set by the world. */
    var bankedSeeds = 0

    init { brain.snap(Expression.CONTENT) }

    private var time = 0f
    private var shownTotal = -1f
    private var lastPhase = Phase.HOME
    private var phaseT = 0f
    /** 0 = garden screens, 1 = playfield. */
    private var blend = 0f
    private var gardenA = 0f

    // companion pose glides between the home, play and end layouts
    private var poseX = 0.5f
    private var poseY = 0.36f
    private var poseK = 0.14f
    private var gazeX = 0f
    private var blinkAt = 2.5f

    private val squash = Bouncy(420f, 0.32f)
    private val pop = Bouncy(480f, 0.30f)
    private val bounce = Bouncy(300f, 0.22f)
    private val tilt = Bouncy(220f, 0.55f)
    private val enter = Bouncy(240f, 0.42f, start = 1f).also { it.target = 1f }
    private val press = Bouncy(520f, 0.5f)
    private var pressedAction: Action? = null

    private val bursts = ArrayList<Burst>()
    private var countShown = 0
    private var countT = 9f
    private var focusIndex = 0
    private var focusVisible = false
    private var lastCrownAt = -10f
    private var ringShown = 0f
    private var gardenKick = 0f
    private var goFlash = 0f

    // ------------------------------------------------------------------ layout

    private class Btn(val action: Action, val cx: Float, val cy: Float, val w: Float, val h: Float)

    private fun buttons(): List<Btn> = when (game.phase) {
        Phase.HOME -> listOf(Btn(Action.PLAY, 0.5f, 0.6f, 0.38f, 0.17f))
        Phase.DONE -> listOf(Btn(Action.HOME, 0.31f, 0.6f, 0.17f, 0.17f), Btn(Action.REPLAY, 0.61f, 0.6f, 0.3f, 0.17f))
        Phase.PAUSED -> listOf(Btn(Action.RESUME, 0.5f, 0.6f, 0.38f, 0.17f), Btn(Action.END, 0.5f, 0.82f, 0.14f, 0.14f))
        else -> emptyList()
    }

    private val pauseZone = Btn(Action.PAUSE, 0.5f, 0.12f, 0.32f, 0.15f)

    private fun hit(b: Btn, x: Float, y: Float, slop: Float = 0.03f) =
        abs(x - b.cx) <= b.w / 2f + slop && abs(y - b.cy) <= b.h / 2f + slop

    // ------------------------------------------------------------------ input

    /** Finger down at screen fractions (x, y). Lane taps act at once; buttons wait for the lift. */
    fun down(x: Float, y: Float) {
        val b = buttons().firstOrNull { hit(it, x, y) }
        if (b != null) { pressedAction = b.action; press.target = 1f; return }
        when (game.phase) {
            Phase.PLAYING, Phase.READY -> {
                if (game.phase == Phase.PLAYING && hit(pauseZone, x, y, 0f)) { pressedAction = Action.PAUSE; press.target = 1f; return }
                if (!game.confirmFocus()) game.tapLane(Tuning.laneAt(x))
            }
            else -> {}
        }
    }

    fun up() { press.target = 0f }

    /** A completed tap. */
    fun tap(x: Float, y: Float) {
        buttons().firstOrNull { hit(it, x, y) }?.let { onAction(it.action); return }
        if (game.phase == Phase.PLAYING && hit(pauseZone, x, y, 0f)) { onAction(Action.PAUSE); return }
        if (focusVisible) buttons().getOrNull(focusIndex)?.let { onAction(it.action); return }
        // a tap on the companion itself is a tickle
        val resting = game.phase == Phase.HOME || game.phase == Phase.DONE || game.phase == Phase.PAUSED
        if (resting && abs(x - 0.5f) < 0.22f && abs(y - poseY) < 0.2f) {
            val pick = listOf(Expression.LAUGH, Expression.LOVE, Expression.WINK, Expression.EXCITED)[tickles++ % 4]
            brain.show(pick, 1.5f, true)
            if (!reduceMotion) bounce.kick(-0.03f)
            haptic(false)
        }
    }

    private var tickles = 0

    /** One crown detent (+1 forward, -1 back). */
    fun scroll(dir: Int) {
        lastCrownAt = time
        when (game.phase) {
            Phase.PLAYING, Phase.READY -> game.stepFocus(dir)
            else -> {
                val n = buttons().size
                if (n > 0) {
                    focusIndex = if (focusVisible) ((focusIndex + dir) % n + n) % n else defaultFocus()
                    focusVisible = true
                }
            }
        }
    }

    private fun defaultFocus() = when (game.phase) { Phase.DONE -> 1; else -> 0 }

    // ------------------------------------------------------------------ simulation

    fun update(rawDt: Float) {
        val dt = rawDt.coerceIn(0f, 0.05f)
        time += dt
        phaseT += dt
        if (game.phase != lastPhase) onPhase(lastPhase, game.phase)

        val still = reduceMotion
        for (e in game.events) react(e)
        game.events.clear()

        squash.step(dt); pop.step(dt); bounce.step(dt); tilt.step(dt); enter.step(dt); press.step(dt)

        // the companion leans into its own movement; reduced motion keeps it upright
        tilt.target = if (still || game.phase != Phase.PLAYING) 0f else (game.basketVelocity * 0.05f).coerceIn(-0.16f, 0.16f)

        val play = game.phase == Phase.READY || game.phase == Phase.PLAYING
        val ease = 1f - exp(-9f * dt)
        // the playfield stays faintly behind the pause card; the garden belongs to home and the end card
        val fieldTarget = when (game.phase) { Phase.READY, Phase.PLAYING -> 1f; Phase.PAUSED -> 0.3f; else -> 0f }
        blend += (fieldTarget - blend) * ease
        gardenA += ((if (game.phase == Phase.HOME || game.phase == Phase.DONE) 1f else 0f) - gardenA) * ease

        // companion pose
        val (tx, ty, tk) = when (game.phase) {
            Phase.HOME, Phase.PAUSED -> Triple(0.5f, 0.35f, 0.14f)
            Phase.DONE -> Triple(0.5f, 0.355f, 0.125f)
            else -> Triple(game.basketX, EYE_Y_PLAY, K_PLAY)
        }
        poseX = if (play && abs(poseK - K_PLAY) < 0.004f) tx else poseX + (tx - poseX) * ease
        poseY += (ty - poseY) * ease
        poseK += (tk - poseK) * ease

        // eyes follow the next thing to fall
        if (game.phase == Phase.PLAYING) {
            val next = game.items.filter { it.fate == Fate.FALLING }.maxByOrNull { it.y }
            val want = if (next == null) 0f else ((Tuning.laneX(next.lane) - game.basketX) / Tuning.LANE_W).coerceIn(-1f, 1f)
            gazeX += (want - gazeX) * (1f - exp(-8f * dt))
        } else gazeX += (0f - gazeX) * ease
        if (time > blinkAt + 0.14f) blinkAt = time + 2.4f + 2.6f * ((sin(time * 12.9898f) + 1f) / 2f)
        // the end card keeps a smile once the laugh has passed
        if (game.phase == Phase.DONE && phaseT > 2.6f && brain.expression != Expression.CONTENT) brain.show(Expression.CONTENT, 0f, false)
        pinnedPose?.let { if (brain.expression != it) brain.show(it, 0f, false) }
        brain.update(dt)

        // the garden eases up to what is banked; on the end card it waits a beat, then grows
        if (shownTotal < 0f || game.phase != Phase.DONE) shownTotal = bankedSeeds.toFloat()
        else if (phaseT > 0.7f) {
            val rate = if (still) 40f else 1f - exp(-2.2f * dt)
            shownTotal = if (still) bankedSeeds.toFloat() else shownTotal + (bankedSeeds - shownTotal) * rate
            if (abs(bankedSeeds - shownTotal) < 0.05f) shownTotal = bankedSeeds.toFloat()
        }

        // the ring's value
        val ringTarget = when (game.phase) {
            Phase.READY -> (Tuning.READY_SECONDS - game.readyLeft) / Tuning.READY_SECONDS
            Phase.PLAYING, Phase.PAUSED -> game.roundLeft / Tuning.ROUND_SECONDS
            else -> Garden.cycleFraction(shownTotal)
        }
        ringShown = if (game.phase == Phase.PLAYING) ringTarget else ringShown + (ringTarget - ringShown) * (1f - exp(-8f * dt))
        if (game.phase == Phase.PLAYING && lastPhase == Phase.READY) ringShown = 1f

        val it = bursts.iterator()
        while (it.hasNext()) { val b = it.next(); b.t += dt; if (b.t > 0.6f) it.remove() }
        countT += dt
        goFlash = max(0f, goFlash - dt * 2.5f)
        lastPhase = game.phase
        if (game.phase == Phase.DONE) gardenKick = max(0f, 1f - (phaseT - 0.7f) / 2.2f) else gardenKick = 0f
    }

    private fun onPhase(from: Phase, to: Phase) {
        phaseT = 0f
        focusVisible = false
        focusIndex = defaultFocus()
        enter.kick(-1f)
        if (reduceMotion) enter.kick(0f)
        when (to) {
            Phase.HOME -> brain.show(Expression.CONTENT, 0f, false)
            Phase.READY -> { brain.show(Expression.EXCITED, 0f, false); countShown = 0 }
            Phase.PLAYING -> brain.show(if (from == Phase.PAUSED) Expression.CONTENT else Expression.HAPPY, 0f, false)
            Phase.PAUSED -> brain.show(Expression.CONTENT, 0f, false)
            Phase.DONE -> {}
        }
    }

    private fun react(e: GameEvent) {
        val calm = reduceMotion
        when (e) {
            is GameEvent.Caught -> {
                if (e.kind == Kind.STAR) { brain.show(Expression.LOVE, 1.1f, false); haptic(true) }
                else brain.show(Expression.HAPPY, 0.55f, false)
                if (!calm) {
                    squash.kick(if (e.kind == Kind.STAR) 0.9f else 0.55f)
                    pop.kick(if (e.kind == Kind.STAR) 0.3f else 0.18f)
                    bursts.add(Burst(game.basketX, Tuning.CATCH_Y, e.kind == Kind.STAR))
                }
            }
            is GameEvent.Bonked -> brain.show(Expression.SLEEPY, 1.0f, false)
            is GameEvent.Missed -> {}
            is GameEvent.Count -> {
                countShown = e.n; countT = 0f
                brain.show(Expression.EXCITED, 0.9f, false)
                if (!calm) bounce.kick(-0.05f)
            }
            GameEvent.Go -> { goFlash = 1f; brain.show(Expression.HAPPY, 0.9f, false); if (!calm) bounce.kick(-0.06f); haptic(true) }
            GameEvent.Finished -> { brain.show(Expression.LAUGH, 2.4f, false); haptic(true) }
            is GameEvent.LaneMoved -> haptic(false)
        }
    }

    // ------------------------------------------------------------------ drawing

    private var bgBrush: Brush? = null
    private var bgSize = 0f
    private val heart = Path().apply {
        moveTo(0f, 0.85f)
        cubicTo(-1.25f, -0.05f, -0.8f, -1.0f, 0f, -0.35f)
        cubicTo(0.8f, -1.0f, 1.25f, -0.05f, 0f, 0.85f)
        close()
    }

    fun draw(scope: DrawScope) = with(scope) {
        val s = size.minDimension
        backdrop(s)
        sparkles(s)
        faded(blend) { lanes(s); pads(s) }
        faded(gardenA) { garden(s) }
        if (game.phase != Phase.PAUSED) faded(blend) { items(s) }
        companion(s)
        faded(blend) { drawBursts(s) }

        when (game.phase) {
            Phase.READY -> readyNumber(s)
            Phase.PLAYING -> scoreNumber(s)
            Phase.PAUSED -> scoreNumber(s)
            Phase.DONE -> endNumber(s)
            Phase.HOME -> {}
        }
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
        lift: Float = 0.06f, shadow: Float = 0.22f, shape: () -> Path,
    ) {
        if (alpha <= 0.01f || scale <= 0.01f) return
        withTransform({
            if (rot != 0f) rotate(rot, at)
            if (scale != 1f) scale(scale, scale, at)
        }) { piece(key, at, clay, lift, shadow, alpha, grain = false, shape = shape) }
    }

    private fun roundRectPath(w: Float, h: Float) = Path().apply {
        addRoundRect(androidx.compose.ui.geometry.RoundRect(Rect(-w / 2f, -h / 2f, w / 2f, h / 2f), CornerRadius(min(w, h) / 2f)))
    }

    /** The splash's own world: pale lilac with the two grooves running round the bezel. */
    private fun DrawScope.backdrop(s: Float) {
        if (bgBrush == null || bgSize != s) {
            bgSize = s
            bgBrush = Brush.radialGradient(
                0f to Color(0xFFFBF9FF), 0.6f to Color(0xFFF1ECFF), 1f to Color(0xFFE6DEFB),
                center = Offset(s * 0.4f, s * 0.3f), radius = s * 0.95f,
            )
        }
        drawRect(bgBrush!!)
        val c = Offset(s / 2f, s / 2f)
        // each groove is pressed in: a lit lip along its lower edge
        drawCircle(Color.White.copy(alpha = 0.8f), s * 0.49f, c.plus(0f, s * 0.005f), style = Stroke(s * 0.04f))
        drawCircle(GrooveOuter, s * 0.49f, c, style = Stroke(s * 0.04f))
        drawCircle(Color.White.copy(alpha = 0.8f), s * 0.435f, c.plus(0f, s * 0.004f), style = Stroke(s * 0.04f))
        drawCircle(GrooveInner, s * 0.435f, c, style = Stroke(s * 0.04f))
    }

    private fun DrawScope.sparkle(at: Offset, r: Float, a: Float, turn: Float) {
        if (a <= 0.01f) return
        sprite("sg.sparkle.${r.toInt()}", at, whiteClay, 1f, turn, a, 0.05f, 0.14f) { sparklePath(r) }
    }

    private fun sparklePath(r: Float) = Path().apply {
        for (i in 0 until 8) {
            val a = -PI.toFloat() / 2f + i * PI.toFloat() / 4f
            val rr = if (i % 2 == 0) r else r * 0.34f
            val x = cos(a) * rr; val y = sin(a) * rr
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }

    /** A few twinkles round the edge of the world, as on the splash. */
    private fun DrawScope.sparkles(s: Float) {
        val a = gardenA.coerceIn(0f, 1f)
        val tw = { i: Int -> if (reduceMotion) 0.9f else 0.55f + 0.45f * sin(time * 1.8f + i * 2.1f) }
        sparkle(Offset(s * 0.2f, s * 0.2f), s * 0.034f, a * tw(0), 0.2f)
        sparkle(Offset(s * 0.81f, s * 0.19f), s * 0.026f, a * tw(1), -0.3f)
        sparkle(Offset(s * 0.86f, s * 0.43f), s * 0.03f, a * tw(2), 0.1f)
        sparkle(Offset(s * 0.14f, s * 0.46f), s * 0.022f, a * tw(3), 0.4f)
        val b = blend.coerceIn(0f, 1f)
        if (b > 0.01f) {
            sparkle(Offset(s * 0.17f, s * 0.215f), s * 0.026f, b * tw(4), 0.3f)
            sparkle(Offset(s * 0.83f, s * 0.215f), s * 0.026f, b * tw(5), -0.2f)
        }
    }

    // ---- playfield

    private fun DrawScope.lanes(s: Float) {
        val w = s * 0.2f
        val top = s * 0.25f
        val h = s * 0.62f
        val lip = s * 0.005f
        for (l in 0 until Tuning.LANES) {
            val a = if (game.phase == Phase.READY) 0.7f else 1f
            val x0 = Tuning.laneX(l) * s - w / 2f
            val r = CornerRadius(w / 2f)
            // a soft channel pressed into the lilac: a lit lip below, a shaded wall above
            drawRoundRect(Color.White.copy(alpha = 0.85f * a), Offset(x0 + lip * 0.4f, top + lip), Size(w, h), r)
            drawRoundRect(Color(0xFFCFC0F0).copy(alpha = a), Offset(x0, top), Size(w, h), r)
            drawRoundRect(
                if (l == game.lane) Color(0xFFF7F2FF).copy(alpha = a) else Color(0xFFE9E1FC).copy(alpha = a),
                Offset(x0 + lip * 1.1f, top + lip * 1.3f), Size(w - lip * 1.6f, h - lip * 1.6f), r,
            )
        }
    }

    private fun DrawScope.pads(s: Float) {
        val pw = s * 0.12f
        val ph = s * 0.04f
        val padY = s * 0.86f
        val focusShown = game.focusPending || time - lastCrownAt < 2f
        for (l in 0 until Tuning.LANES) {
            val x = Tuning.laneX(l) * s
            val on = l == game.lane
            if (on) {
                sprite("sg.pad.${s.toInt()}", Offset(x, padY), starClay, lift = 0.1f, shadow = 0.12f) { roundRectPath(pw, ph) }
            } else {
                drawRoundRect(Color(0xFFD8CBF3), Offset(x - pw / 2f, padY - ph / 2f), Size(pw, ph), CornerRadius(ph / 2f))
                drawRoundRect(Color.White.copy(alpha = 0.7f), Offset(x - pw / 2f + s * 0.004f, padY - ph / 2f + s * 0.006f), Size(pw - s * 0.008f, ph - s * 0.008f), CornerRadius(ph / 2f))
            }
            if (focusShown && l == game.focus) {
                drawRoundRect(
                    Ink.copy(alpha = 0.8f), Offset(x - pw / 2f - s * 0.013f, padY - ph / 2f - s * 0.013f),
                    Size(pw + s * 0.026f, ph + s * 0.026f), CornerRadius(ph / 2f + s * 0.013f), style = Stroke(s * 0.006f),
                )
            }
        }
    }

    private fun DrawScope.items(s: Float) {
        val seedH = s * 0.15f
        val starR = s * 0.082f
        val cloudW = s * 0.2f
        for (item in game.items) {
            var x = Tuning.laneX(item.lane) * s
            var y = item.y * s
            val twinkle = if (reduceMotion) 1f else 0.85f + 0.15f * sin(time * 4f + item.id * 1.7f)
            var scale = 1f
            var alpha = (((item.y - (Tuning.SPAWN_Y - 0.015f)) / 0.07f)).coerceIn(0f, 1f)
            var rot = 0f
            var sx = 1f
            when (item.fate) {
                Fate.FALLING -> {
                    if (!reduceMotion) { x += sin(time * 1.6f + item.id) * s * 0.004f; rot = sin(time * 1.9f + item.id) * if (item.kind == Kind.STAR) 11f else 5f }
                }
                Fate.CAUGHT -> {
                    val u = (item.t / 0.34f).coerceIn(0f, 1f)
                    x = game.basketX * s
                    scale = 1f - u * u * 0.9f
                    y += u * s * 0.045f
                    alpha = 1f - u * 0.4f
                }
                Fate.BONKED -> {
                    val u = (item.t / 0.5f).coerceIn(0f, 1f)
                    scale = 1f + 0.12f * sin(u * PI.toFloat())
                    sx = 1f + 0.18f * sin(u * PI.toFloat())
                    y -= s * 0.025f * sin(u * PI.toFloat())
                    alpha = 1f - u
                }
                Fate.MISSED -> {
                    val u = ((item.y - Tuning.CATCH_Y) / (Tuning.GROUND_Y - Tuning.CATCH_Y)).coerceIn(0f, 1f)
                    alpha = (1f - u).coerceIn(0f, 1f) * 0.9f
                    scale = 1f - 0.25f * u
                }
            }
            val at = Offset(x, y)
            withTransform({ if (sx != 1f) scale(sx, 1f, at) }) {
                when (item.kind) {
                    Kind.SEED -> {
                        glow(at, s * 0.1f, 0.6f * twinkle * alpha, Color(0xFFD4F8C8))
                        sprite("sg.seed.${s.toInt()}", at, seedClay, scale, rot, alpha, 0.05f, 0.16f) { seedPath(seedH) }
                        if (alpha > 0.3f) withTransform({ rotate(rot, at); scale(scale, scale, at) }) { miniFace(at.plus(0f, seedH * 0.12f), seedH * 0.3f, Mood.GLAD, alpha) }
                    }
                    Kind.STAR -> {
                        glow(at, s * 0.13f, 0.75f * twinkle * alpha, Color(0xFFFFEFA8))
                        sprite("sg.star.${s.toInt()}", at, starClay, scale * (0.97f + 0.05f * twinkle), rot, alpha, 0.05f, 0.16f) { starPath(Origin, starR) }
                        if (alpha > 0.3f) withTransform({ rotate(rot, at); scale(scale, scale, at) }) { miniFace(at.plus(0f, starR * 0.1f), starR * 0.62f, Mood.GLAD, alpha) }
                    }
                    Kind.CLOUD -> {
                        sprite("sg.cloud.${s.toInt()}", at, cloudClay, scale, 0f, alpha, 0.08f, 0.14f) { cloudPath(Origin, cloudW) }
                        if (alpha > 0.3f) withTransform({ scale(scale, scale, at) }) { miniFace(at.plus(0f, cloudW * 0.1f), cloudW * 0.3f, Mood.DOZE, alpha) }
                    }
                }
            }
        }
    }

    private enum class Mood { GLAD, DOZE }

    /** A tiny pressed-in face for the things that fall: dot eyes and a smile, or closed eyes. */
    private fun DrawScope.miniFace(c: Offset, u: Float, mood: Mood, alpha: Float) {
        val ink = Ink.copy(alpha = alpha)
        for (side in intArrayOf(-1, 1)) {
            val ex = c.x + side * u * 0.38f
            if (mood == Mood.GLAD) {
                drawOval(ink, Offset(ex - u * 0.1f, c.y - u * 0.2f), Size(u * 0.2f, u * 0.27f))
                drawCircle(Color.White.copy(alpha = alpha), u * 0.045f, Offset(ex - u * 0.025f, c.y - u * 0.13f))
            } else {
                drawArc(ink, 10f, 160f, false, Offset(ex - u * 0.12f, c.y - u * 0.22f), Size(u * 0.24f, u * 0.2f), style = Stroke(u * 0.09f, cap = StrokeCap.Round))
            }
            drawCircle(Color(0xFFFF8FB0).copy(alpha = 0.5f * alpha), u * 0.16f, Offset(c.x + side * u * 0.7f, c.y + u * 0.2f))
        }
        drawArc(ink, 25f, 130f, false, Offset(c.x - u * 0.15f, c.y - u * 0.06f), Size(u * 0.3f, u * 0.26f), style = Stroke(u * 0.09f, cap = StrokeCap.Round))
    }

    /** A plump seed with a soft point at the top, centred on the origin. */
    private fun seedPath(h: Float) = Path().apply {
        val w = h * 0.4f
        moveTo(0f, -h * 0.5f)
        cubicTo(w * 0.35f, -h * 0.3f, w, -h * 0.05f, w, h * 0.17f)
        cubicTo(w, h * 0.38f, w * 0.55f, h * 0.5f, 0f, h * 0.5f)
        cubicTo(-w * 0.55f, h * 0.5f, -w, h * 0.38f, -w, h * 0.17f)
        cubicTo(-w, -h * 0.05f, -w * 0.35f, -h * 0.3f, 0f, -h * 0.5f)
        close()
    }

    private fun DrawScope.glow(at: Offset, r: Float, a: Float, c: Color) {
        if (a <= 0.01f) return
        drawCircle(Brush.radialGradient(listOf(c.copy(alpha = a), c.copy(alpha = 0f)), at, r), r, at)
    }

    /** A soft ring and a spray of pastel confetti that drifts up and settles as it fades. */
    private fun DrawScope.drawBursts(s: Float) {
        for (b in bursts) {
            val u = (b.t / 0.6f).coerceIn(0f, 1f)
            val e = 1f - (1f - u) * (1f - u)
            val a = 1f - u
            val c = Offset(b.x * s, b.y * s)
            val r = s * (if (b.big) 0.15f else 0.1f) * e + s * 0.03f
            drawCircle((if (b.big) Butter else Color(0xFFB4EDA6)).copy(alpha = a * 0.8f), r, c, style = Stroke(s * 0.014f * (1f - u * 0.7f)))
            val n = if (b.big) 9 else 6
            for (i in 0 until n) {
                val ang = i * 2f * PI.toFloat() / n + 0.4f
                val speed = 1f + 0.35f * ((i * 7) % 3)
                val d = r * 1.3f * speed * 0.85f
                val px = c.x + cos(ang) * d
                val py = c.y + sin(ang) * d - s * 0.05f * u + s * 0.05f * u * u
                val col = (if (b.big) confetti[i % confetti.size] else confetti[(i + 2) % 3 + 0]).copy(alpha = a)
                val dot = s * (if (i % 2 == 0) 0.011f else 0.0075f) * (1f - u * 0.4f)
                drawCircle(col, dot, Offset(px, py))
            }
        }
    }

    // ---- the companion

    /**
     * The little lop-eared bunny wearing a basket for a hat. Everything is measured in [u], the head's
     * radius, and shaded once at its biggest size then scaled down while playing.
     */
    private fun DrawScope.companion(s: Float) {
        val still = reduceMotion
        val wob = if (still || game.wobble <= 0f) 0f else sin(time * 20f) * 0.2f * (game.wobble / Tuning.WOBBLE_SECONDS)
        val sq = if (still) 0f else squash.x
        val x = poseX * s
        val dy = (if (still) 0f else bounce.x) + 0.012f * sq
        val u = poseK * s
        val cy = (poseY + dy) * s
        val angle = tilt.x + wob
        val ref = U_REF * s
        val fit = u / ref
        val c = Offset(x, cy)
        val feet = Offset(x, cy + u)
        withTransform({
            rotate(angle * 180f / PI.toFloat(), feet)
            scale(1f + 0.10f * sq, 1f - 0.12f * sq, feet)
        }) {
            // lop ears hang from under the basket
            for (side in intArrayOf(-1, 1)) {
                val at = c.plus(side * u * 1.02f, u * 0.38f)
                sprite("sg.ear.${s.toInt()}", at, bunnyClay, fit, -side * 13f, lift = 0.05f, shadow = 0.12f) { earPath(ref) }
                withTransform({ rotate(-side * 13f, at); scale(fit, fit, at) }) {
                    drawOval(Color(0xFFFFB3C6).copy(alpha = 0.85f), Offset(at.x - ref * 0.16f, at.y - ref * 0.45f), Size(ref * 0.32f, ref * 0.78f))
                }
            }
            sprite("sg.head.${s.toInt()}", c, bunnyClay, fit, lift = 0.07f, shadow = 0.18f) { circlePath(Origin, ref) }
            face(c, u)
            // the basket, with its woven grooves and a cream rim
            val bowlTop = c.plus(0f, -u * 0.98f)
            sprite("sg.basket.${s.toInt()}", bowlTop, basketClay, fit, lift = 0.08f, shadow = 0.12f) { basketPath(ref * 2.5f, ref * 0.9f) }
            withTransform({ scale(fit, fit, bowlTop) }) {
                val g = Color(0xFFD98440).copy(alpha = 0.5f)
                for (i in -1..1) {
                    val gx = bowlTop.x + i * ref * 0.55f
                    drawLine(g, Offset(gx, bowlTop.y + ref * 0.2f), Offset(gx + i * ref * 0.08f, bowlTop.y + ref * (0.74f - 0.12f * abs(i))), ref * 0.07f, StrokeCap.Round)
                }
            }
            sprite("sg.rim.${s.toInt()}", bowlTop, whiteClay, fit, lift = 0.05f, shadow = 0.12f) { roundRectPath(ref * 2.72f, ref * 0.3f) }
        }
    }

    private fun earPath(ref: Float) = Path().apply {
        addOval(Rect(-ref * 0.27f, -ref * 0.62f, ref * 0.27f, ref * 0.62f))
    }

    /** A chubby bowl hanging from the origin (its rim line) down to [h]. */
    private fun basketPath(w: Float, h: Float) = Path().apply {
        val hw = w / 2f
        moveTo(-hw * 0.96f, 0f)
        lineTo(hw * 0.96f, 0f)
        cubicTo(hw * 0.96f, h * 0.62f, hw * 0.62f, h, 0f, h)
        cubicTo(-hw * 0.62f, h, -hw * 0.96f, h * 0.62f, -hw * 0.96f, 0f)
        close()
    }

    /** The bunny's face, set by whichever expression the brain is holding. */
    private fun DrawScope.face(c: Offset, u: Float) {
        val e = brain.expression
        val joy = e == Expression.HAPPY || e == Expression.LAUGH || e == Expression.WINK
        val sleepy = e == Expression.SLEEPY || e == Expression.BORED
        val loving = e == Expression.LOVE
        val wide = e == Expression.EXCITED || e == Expression.SURPRISED
        val blinking = !reduceMotion && time > blinkAt && time < blinkAt + 0.14f
        val ey = c.y + u * 0.18f
        val ink = Ink
        val stroke = Stroke(u * 0.075f, cap = StrokeCap.Round)
        for (side in intArrayOf(-1, 1)) {
            val ex = c.x + side * u * 0.4f
            when {
                loving -> withTransform({ translate(ex, ey); scale(u * 0.2f, u * 0.2f, Offset.Zero) }) { drawPath(heart, Color(0xFFFF6F9C)) }
                joy && !(e == Expression.WINK && side < 0) ->
                    drawArc(ink, 190f, 160f, false, Offset(ex - u * 0.14f, ey - u * 0.12f), Size(u * 0.28f, u * 0.24f), style = stroke)
                sleepy || blinking ->
                    drawArc(ink, 10f, 160f, false, Offset(ex - u * 0.14f, ey - u * 0.14f), Size(u * 0.28f, u * 0.24f), style = stroke)
                else -> {
                    val k = if (wide) 1.18f else 1f
                    val rx = u * 0.115f * k
                    val ry = u * 0.16f * k
                    val px = ex + gazeX * u * 0.035f
                    drawOval(ink, Offset(px - rx, ey - ry), Size(rx * 2f, ry * 2f))
                    drawCircle(Color.White, rx * 0.4f, Offset(px - rx * 0.28f, ey - ry * 0.34f))
                }
            }
            drawCircle(Color(0xFFFF9FB6).copy(alpha = 0.6f), u * 0.15f, Offset(c.x + side * u * 0.7f, ey + u * 0.32f))
        }
        val my = ey + u * 0.3f
        when {
            e == Expression.LAUGH || wide -> {
                drawOval(ink, Offset(c.x - u * 0.15f, my - u * 0.02f), Size(u * 0.3f, u * 0.3f))
                drawOval(Color(0xFFFF8FA8), Offset(c.x - u * 0.09f, my + u * 0.12f), Size(u * 0.18f, u * 0.14f))
            }
            sleepy -> drawOval(ink, Offset(c.x - u * 0.06f, my + u * 0.02f), Size(u * 0.12f, u * 0.1f))
            else -> {
                val w = if (joy || loving) 0.18f else 0.14f
                drawArc(ink, 25f, 130f, false, Offset(c.x - u * w, my - u * 0.1f), Size(u * w * 2f, u * 0.24f), style = stroke)
            }
        }
        // a tiny nose where the smile starts
        drawOval(Color(0xFFFFA3B8), Offset(c.x - u * 0.045f, ey + u * 0.1f), Size(u * 0.09f, u * 0.065f))
    }

    // ---- the garden

    /** The garden bed: a soft mint hill rising from the bottom, in front of the grooves. */
    private fun DrawScope.plate(s: Float) {
        val c = Offset(s * 0.5f, s * 1.27f)
        val r = s * 0.56f
        val clip = Path().apply { addOval(Rect(Offset(s / 2f, s / 2f), s * 0.5f)) }
        clipPath(clip) {
            drawCircle(Color(0xFFA9D9A5), r + s * 0.008f, c.plus(0f, s * 0.006f))
            drawCircle(
                Brush.radialGradient(
                    0f to Color(0xFFF1FCE8), 0.55f to Color(0xFFCBEEBB), 1f to Color(0xFFA6DDA6),
                    center = Offset(s * 0.36f, s * 0.8f), radius = r * 1.25f,
                ),
                r, c,
            )
            drawArc(
                Color.White.copy(alpha = 0.8f), 215f, 70f, false, Offset(c.x - r + s * 0.01f, c.y - r + s * 0.01f),
                Size((r - s * 0.01f) * 2f, (r - s * 0.01f) * 2f), style = Stroke(s * 0.006f, cap = StrokeCap.Round),
            )
        }
    }

    private fun DrawScope.garden(s: Float) {
        plate(s)
        for (p in 0 until Garden.PLANTS) {
            val dx = (p - (Garden.PLANTS - 1) / 2f) * 0.088f
            val r = 0.418f
            val baseY = 0.5f + sqrt(r * r - dx * dx)
            val look = Garden.look(shownTotal.coerceAtLeast(0f), p)
            plant(s, Offset((0.5f + dx) * s, baseY * s), look.growth, look.colour, p)
        }
    }

    private fun DrawScope.plant(s: Float, base: Offset, g: Float, colour: Int, index: Int) {
        val moundW = s * 0.05f
        val moundH = s * 0.02f
        sprite("sg.mound.${s.toInt()}", base, soilClay, lift = 0.04f, shadow = 0.08f) {
            Path().apply { addOval(Rect(-moundW / 2f, -moundH * 0.6f, moundW / 2f, moundH * 0.6f)) }
        }
        if (g <= 0.001f) {
            drawCircle(Color(0xFF8E6753), s * 0.0075f, base.plus(0f, -s * 0.002f))
            drawCircle(Color(0xFFB4EDA6), s * 0.0055f, base.plus(0f, -s * 0.002f))
        }
        if (g <= 0.001f) return
        val sway = if (reduceMotion) 0f else sin(time * 1.3f + index * 0.9f) * s * 0.0035f
        val growing = if (reduceMotion) 0f else (gardenKick * (0.5f + 0.5f * sin(time * 9f + index))).coerceIn(0f, 1f)
        val growsNow = !reduceMotion && game.phase == Phase.DONE && g > 0f && g < 1f
        val full = s * 0.105f
        val stemH = full * (0.28f + 0.72f * min(1f, g / 0.68f))
        val top = Offset(base.x + sway, base.y - stemH)
        drawLine(leafClay.shade, base.plus(0f, -s * 0.004f), top, s * 0.015f, StrokeCap.Round)
        drawLine(leafClay.body, base.plus(-s * 0.001f, -s * 0.004f), top.plus(-s * 0.001f, 0f), s * 0.011f, StrokeCap.Round)
        val leafS = 0.45f + 0.55f * min(1f, g * 2.2f)
        val leafAt = Offset(base.x + sway * 0.5f, base.y - stemH * 0.5f)
        val lw = s * 0.045f
        sprite("sg.leaf.${s.toInt()}", leafAt.plus(-s * 0.012f, 0f), leafClay, leafS, -38f, lift = 0.04f, shadow = 0.1f) { leafPath(lw) }
        sprite("sg.leaf.${s.toInt()}", leafAt.plus(s * 0.012f, -s * 0.008f), leafClay, leafS, 38f, lift = 0.04f, shadow = 0.1f) { leafPath(lw) }
        if (growsNow) {
            for (i in 0 until 3) {
                val ph = (time * 0.9f + i / 3f + index * 0.17f) % 1f
                drawCircle(
                    Color.White.copy(alpha = (1f - ph) * 0.95f), s * 0.006f * (1f - ph * 0.4f),
                    Offset(top.x + sin((i * 2.1f + index).toFloat()) * s * 0.02f, top.y - ph * s * 0.05f - s * 0.012f),
                )
            }
        }
        val c = colour.coerceIn(0, Garden.COLOURS - 1)
        when {
            g >= 0.68f -> {
                val b = ((g - 0.68f) / 0.14f).coerceIn(0f, 1f)
                val sc = (0.35f + 0.65f * b) * (1f + 0.1f * growing)
                val d = s * 0.03f
                sprite("sg.flower.$c.${s.toInt()}", top, petals[c], sc, sway * 40f / s, lift = 0.05f, shadow = 0.1f) { flowerPath(d) }
                sprite("sg.core.$c.${s.toInt()}", top, cores[c], sc, lift = 0.03f, shadow = 0.08f) { circlePath(Origin, s * 0.0175f) }
            }
            g >= 0.34f -> {
                val b = ((g - 0.34f) / 0.12f).coerceIn(0f, 1f)
                val bh = s * 0.05f
                sprite("sg.bud.$c.${s.toInt()}", top.plus(0f, -bh * 0.1f), petals[c], (0.3f + 0.7f * b) * (1f + 0.1f * growing), lift = 0.05f, shadow = 0.1f) {
                    dropPath(Offset(0f, bh * 0.14f), bh)
                }
            }
        }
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

    // ---- numbers

    private fun glyph(ch: Char, h: Float): Path =
        if (ch == '+') Path().apply { val q = h * 0.26f; moveTo(-q, 0f); lineTo(q, 0f); moveTo(0f, -q); lineTo(0f, q) }
        else Numerals.glyph(ch, h)

    private fun advance(ch: Char, h: Float) = if (ch == '+') h * 0.56f else Numerals.advance(ch, h)

    private fun widthOf(text: String, h: Float) =
        text.sumOf { advance(it, h).toDouble() }.toFloat() + Numerals.gap(h) * (text.length - 1).coerceAtLeast(0)

    /** A run of fat, inflated numerals centred on the origin, as a closed shape ready to be shaded as clay. */
    private fun fatNumber(text: String, h: Float): Path {
        val paint = android.graphics.Paint().apply {
            style = android.graphics.Paint.Style.STROKE
            strokeWidth = h * 0.24f
            strokeCap = android.graphics.Paint.Cap.ROUND
            strokeJoin = android.graphics.Paint.Join.ROUND
        }
        var x = -widthOf(text, h) / 2f
        var out = Path()
        for (ch in text) {
            val adv = advance(ch, h)
            val shift = if (ch == '1') -h * 0.04f else 0f
            val g = glyph(ch, h).apply { translate(Offset(x + adv / 2f + shift, 0f)) }
            val fill = android.graphics.Path()
            @Suppress("DEPRECATION")
            paint.getFillPath(g.asAndroidPath(), fill)
            out = Path().apply { op(out, fill.asComposePath(), PathOperation.Union) }
            x += adv + Numerals.gap(h)
        }
        return out
    }

    private fun DrawScope.number(text: String, at: Offset, h: Float, clay: ClayColor, scale: Float = 1f, alpha: Float = 1f) {
        sprite("sg.num.$text.${h.toInt()}.${clay.body.value}", at, clay, scale, 0f, alpha, 0.05f, 0.15f) { fatNumber(text, h) }
    }

    private fun DrawScope.scoreNumber(s: Float) {
        val sc = if (reduceMotion) 1f else 1f + pop.x
        number(game.points.toString(), Offset(s * 0.5f, s * 0.138f), s * 0.078f, inkClay, sc)
    }

    private fun DrawScope.readyNumber(s: Float) {
        if (countShown <= 0) return
        val sc = if (reduceMotion) 1f else 1f + 0.5f * exp(-countT * 9f) * cos(countT * 14f)
        val a = (1f - ((countT - 0.7f) / 0.3f).coerceIn(0f, 1f))
        number(countShown.toString(), Offset(s * 0.5f, s * 0.36f), s * 0.24f, inkClay, sc, a.coerceAtLeast(0.2f))
    }

    private fun DrawScope.endNumber(s: Float) {
        val e = enter.x.coerceIn(0f, 1.15f)
        val shown = if (reduceMotion) game.points else run {
            // a handful of steps, so each number is shaded once and the count stays smooth
            val step = max(1, game.points / 8)
            val raw = ((phaseT - 0.25f) / 0.9f * game.points).toInt().coerceAtLeast(0)
            if (raw >= game.points) game.points else raw / step * step
        }
        val digits = shown.toString()
        val h = s * 0.09f
        val plusW = advance('+', h)
        val gap = Numerals.gap(h)
        val total = plusW + gap + widthOf(digits, h)
        val left = s * 0.5f - total / 2f
        val y = s * 0.14f
        number("+", Offset(left + plusW / 2f, y), h, starClay, e)
        number(digits, Offset(left + plusW + gap + widthOf(digits, h) / 2f, y), h, inkClay, e)
    }

    // ---- ring

    private fun DrawScope.ring(s: Float) {
        val width = s * 0.03f * (1f + (if (reduceMotion) 0f else 0.5f * goFlash))
        val radius = s * 0.49f
        val c = Offset(s / 2f, s / 2f)
        val tl = Offset(c.x - radius, c.y - radius)
        val sz = Size(radius * 2f, radius * 2f)
        // the gauge leaves a gap at six o'clock for the page dots, like the weather ring
        val start0 = 90f + RING_GAP / 2f
        val full = 360f - RING_GAP
        val frac = ringShown.coerceIn(0f, 1f)
        val draining = game.phase == Phase.PLAYING || game.phase == Phase.PAUSED
        val sweep = full * frac
        if (sweep < 0.5f) {
            if (!draining) {
                val a = Math.toRadians(start0.toDouble())
                drawCircle(Butter, width / 2f, Offset(c.x + radius * cos(a).toFloat(), c.y + radius * sin(a).toFloat()))
            }
            return
        }
        val start = if (draining) start0 + full - sweep else start0
        drawArc(Color(0xFFFFC94D), start, sweep, false, tl, sz, style = Stroke(width, cap = StrokeCap.Round))
        // the moulded highlight along the lit inner edge
        val hr = radius - width * 0.28f
        drawArc(
            Color(0xFFFFF3BF).copy(alpha = 0.85f), start, sweep, false,
            Offset(c.x - hr, c.y - hr), Size(hr * 2f, hr * 2f), style = Stroke(width * 0.22f, cap = StrokeCap.Round),
        )
    }

    // ---- buttons

    private fun DrawScope.buttonsDraw(s: Float) {
        val list = buttons()
        val e = enter.x.coerceIn(0f, 1.2f)
        for ((i, b) in list.withIndex()) {
            val pressed = if (pressedAction == b.action) press.x else 0f
            val breathe = if (reduceMotion || b.action != Action.PLAY && b.action != Action.REPLAY && b.action != Action.RESUME) 0f else 0.018f * sin(time * 2.4f)
            val sc = e * (1f - 0.1f * pressed.coerceIn(0f, 1.2f) + breathe)
            val at = Offset(b.cx * s, b.cy * s)
            val w = b.w * s
            val h = b.h * s
            val primary = b.action == Action.PLAY || b.action == Action.REPLAY || b.action == Action.RESUME
            val clay = if (primary) starClay else whiteClay
            sprite("sg.btn.${b.action.name}.${s.toInt()}", at, clay, sc, 0f, min(1f, e * 1.4f), 0.1f, 0.2f) {
                Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(Rect(-w / 2f, -h / 2f, w / 2f, h / 2f), CornerRadius(min(w, h) / 2f))) }
            }
            withTransform({ scale(sc, sc, at) }) {
                glyphFor(b.action, at, h, Ink)
                if (focusVisible && i == focusIndex) {
                    drawRoundRect(
                        Ink.copy(alpha = 0.8f), Offset(at.x - w / 2f - s * 0.014f, at.y - h / 2f - s * 0.014f),
                        Size(w + s * 0.028f, h + s * 0.028f), CornerRadius(min(w, h) / 2f + s * 0.014f), style = Stroke(s * 0.006f),
                    )
                }
            }
        }
    }

    private fun DrawScope.glyphFor(a: Action, at: Offset, h: Float, ink: Color) {
        val u = h * 0.5f
        val stroke = Stroke(h * 0.075f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (a) {
            Action.PLAY, Action.REPLAY, Action.RESUME -> {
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
            Action.HOME -> {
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
            Action.END -> {
                val r = u * 0.28f
                drawRoundRect(ink, Offset(at.x - r, at.y - r), Size(r * 2f, r * 2f), CornerRadius(r * 0.4f))
            }
            Action.PAUSE -> {}
        }
        @Suppress("UNUSED_VARIABLE") val unused = stroke
    }

    private companion object {
        /** The head's centre and radius while playing, tuned so the basket rim sits on the catch line. */
        const val K_PLAY = 0.125f
        /** The biggest the head ever is, which every shaded piece of the companion is built at. */
        const val U_REF = 0.14f
        /** Degrees left open at the bottom of the ring for the page dots. */
        const val RING_GAP = 30f
        const val EYE_Y_PLAY = Tuning.CATCH_Y + 0.98f * K_PLAY
    }
}
