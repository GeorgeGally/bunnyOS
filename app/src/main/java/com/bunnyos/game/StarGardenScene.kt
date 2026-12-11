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
import com.bunnyos.face.FaceRenderer
import com.bunnyos.weather.Clay
import com.bunnyos.weather.ClayColor
import com.bunnyos.weather.Numerals
import com.bunnyos.weather.beadFace
import com.bunnyos.weather.circlePath
import com.bunnyos.weather.cloudPath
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
import kotlin.math.sqrt

enum class Action { PLAY, REPLAY, HOME, RESUME, END, PAUSE }

private val Cream = Color(0xFFF2ECE1)
private val OrangeC = Color(0xFFFF5A1F)
private val creamClay = ClayColor(Color(0xFFFBF8F2), Color(0xFFF2ECE1), Color(0xFFC9BFAE))
private val orangeClay = ClayColor(Color(0xFFFF9A66), Color(0xFFFF5A1F), Color(0xFFC93A0A))
private val charcoalClay = ClayColor(Color(0xFF5E5650), Color(0xFF2C2826), Color(0xFF0F0D0C))
private val leafClay = ClayColor(Color(0xFFE3FA86), Color(0xFFC5F23C), Color(0xFF8FB61F))
private val pinkClay = ClayColor(Color(0xFFFFC4CF), Color(0xFFFF8FA3), Color(0xFFD9607A))
private val butterClay = ClayColor(Color(0xFFFFEFB8), Color(0xFFFFD96A), Color(0xFFE5A92A))
private val soilClay = ClayColor(Color(0xFF6B5240), Color(0xFF45362B), Color(0xFF241A13))
private val seedClay = ClayColor(Color(0xFFEFFFA6), Color(0xFFC5F23C), Color(0xFF86AE1B))
private val cloudClay = ClayColor(Color(0xFFF3EEE5), Color(0xFFD6CEC1), Color(0xFFA39A8D))
private val Origin = Offset.Zero
private fun Offset.plus(dx: Float, dy: Float) = Offset(x + dx, y + dy)

/** Petal colours and the matching core colour, one per colour turn of the garden. */
private val petals = listOf(orangeClay, pinkClay, butterClay)
private val cores = listOf(creamClay, creamClay, orangeClay)

private class Burst(val x: Float, val y: Float, val big: Boolean, var t: Float = 0f)

/**
 * Everything Star Garden draws and feels: the companion under its basket, the lanes and the things
 * that fall in them, the garden, the ring on the bezel and the few big buttons. Positions are
 * fractions of the screen edge so it scales from the emulator's 454 px to the watch's 450.
 */
class StarGardenScene(private val game: StarGardenGame) {
    val brain = FaceBrain(seed = 11L).apply { autonomous = false; hour = 12f }
    private val face = FaceRenderer(cells = 360)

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
    private var poseK = 0.5f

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
        Phase.HOME -> listOf(Btn(Action.PLAY, 0.5f, 0.57f, 0.34f, 0.14f))
        Phase.DONE -> listOf(Btn(Action.HOME, 0.34f, 0.585f, 0.14f, 0.14f), Btn(Action.REPLAY, 0.625f, 0.585f, 0.26f, 0.14f))
        Phase.PAUSED -> listOf(Btn(Action.RESUME, 0.5f, 0.58f, 0.34f, 0.14f), Btn(Action.END, 0.5f, 0.79f, 0.12f, 0.12f))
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
        if (resting && abs(x - 0.5f) < 0.22f && abs(y - poseY) < 0.17f) {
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
            Phase.HOME, Phase.PAUSED -> Triple(0.5f, 0.36f, 0.5f)
            Phase.DONE -> Triple(0.5f, 0.365f, 0.4f)
            else -> Triple(game.basketX, EYE_Y_PLAY, K_PLAY)
        }
        poseX = if (play && abs(poseK - K_PLAY) < 0.012f) tx else poseX + (tx - poseX) * ease
        poseY += (ty - poseY) * ease
        poseK += (tk - poseK) * ease

        // eyes follow the next thing to fall
        if (game.phase == Phase.PLAYING) {
            val next = game.items.filter { it.fate == Fate.FALLING }.maxByOrNull { it.y }
            if (next != null) {
                val gx = ((Tuning.laneX(next.lane) - game.basketX) / Tuning.LANE_W).coerceIn(-1f, 1f)
                brain.attend(gx, -0.7f)
            }
        }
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

    fun draw(scope: DrawScope) = with(scope) {
        val s = size.minDimension
        drawRect(Color.Black)

        dotRing(s)
        faded(blend) { lanes(s); pads(s) }
        if (game.phase != Phase.PAUSED) faded(blend) { items(s) }
        faded(gardenA) { garden(s) }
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
        }) { piece(key, at, clay, lift, shadow, alpha, shape) }
    }

    // ---- playfield

    private fun DrawScope.lanes(s: Float) {
        val w = s * 0.21f
        val top = s * 0.215f
        val h = s * 0.655f
        val lip = s * 0.0045f
        for (l in 0 until Tuning.LANES) {
            val a = if (game.phase == Phase.READY) 0.6f else 1f
            val x0 = Tuning.laneX(l) * s - w / 2f
            val r = CornerRadius(w / 2f)
            // an inset channel in the black housing: lit lip on the lower right, shadowed wall on the upper left
            drawRoundRect(Color(0xFF3A3530).copy(alpha = a), Offset(x0 + lip, top + lip), Size(w, h), r)
            drawRoundRect(Color(0xFF0A0908).copy(alpha = a), Offset(x0, top), Size(w, h), r)
            drawRoundRect(
                Brush.verticalGradient(
                    listOf(Color(0xFF191614).copy(alpha = a), Color(0xFF110F0D).copy(alpha = a)), startY = top, endY = top + h,
                ),
                Offset(x0 + lip * 0.6f, top + lip * 0.6f), Size(w - lip * 0.6f, h - lip * 0.6f), r,
            )
            if (l == game.lane) {
                drawRoundRect(Color(0xFFFF5A1F).copy(alpha = 0.05f * a), Offset(x0, top), Size(w, h), r)
            }
            // a column of tiny dots down the middle, the same dot detail as the compass ring
            val cx = x0 + w / 2f
            val dotA = (if (l == game.lane) 0.2f else 0.1f) * a
            var y = top + w * 0.62f
            while (y < top + h - s * 0.1f) {
                drawCircle(Cream.copy(alpha = dotA), s * 0.0032f, Offset(cx, y))
                y += s * 0.048f
            }
        }
    }

    private fun DrawScope.pads(s: Float) {
        val pw = s * 0.105f
        val ph = s * 0.032f
        val padY = s * 0.835f
        val focusShown = game.focusPending || time - lastCrownAt < 2f
        for (l in 0 until Tuning.LANES) {
            val x = Tuning.laneX(l) * s
            val on = l == game.lane
            if (on) {
                sprite("sg.pad.${s.toInt()}", Offset(x, padY), orangeClay, lift = 0.1f, shadow = 0.1f) {
                    Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(Rect(-pw / 2f, -ph / 2f, pw / 2f, ph / 2f), CornerRadius(ph / 2f))) }
                }
            } else {
                drawRoundRect(Color(0xFF2C2825), Offset(x - pw / 2f, padY - ph / 2f), Size(pw, ph), CornerRadius(ph / 2f))
                drawRoundRect(Cream.copy(alpha = 0.28f), Offset(x - pw / 2f, padY - ph / 2f), Size(pw, ph), CornerRadius(ph / 2f), style = Stroke(s * 0.003f))
            }
            if (focusShown && l == game.focus) {
                drawRoundRect(
                    Cream.copy(alpha = 0.9f), Offset(x - pw / 2f - s * 0.012f, padY - ph / 2f - s * 0.012f),
                    Size(pw + s * 0.024f, ph + s * 0.024f), CornerRadius(ph / 2f + s * 0.012f), style = Stroke(s * 0.006f),
                )
            }
        }
    }

    private fun DrawScope.items(s: Float) {
        val seedH = s * 0.115f
        val starR = s * 0.066f
        val cloudW = s * 0.18f
        for (item in game.items) {
            var x = Tuning.laneX(item.lane) * s
            var y = item.y * s
            val twinkle = if (reduceMotion) 1f else 0.82f + 0.18f * sin(time * 4f + item.id * 1.7f)
            var scale = 1f
            var alpha = (((item.y - (Tuning.SPAWN_Y - 0.015f)) / 0.07f)).coerceIn(0f, 1f)
            var rot = 0f
            var sx = 1f
            when (item.fate) {
                Fate.FALLING -> {
                    if (!reduceMotion) { x += sin(time * 1.6f + item.id) * s * 0.004f; if (item.kind == Kind.STAR) rot = sin(time * 1.3f + item.id) * 9f }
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
            val trailA = if (item.fate == Fate.FALLING) alpha else 0f
            val at = Offset(x, y)
            withTransform({ if (sx != 1f) scale(sx, 1f, at) }) {
                when (item.kind) {
                    Kind.SEED -> {
                        trail(at, s * 0.012f, s * 0.085f, Color(0xFFC5F23C), 0.3f * trailA)
                        glow(at, s * 0.075f, 0.34f * twinkle * alpha, Color(0xFFC5F23C))
                        sprite("sg.seed.${s.toInt()}", at, seedClay, scale, rot, alpha, 0.05f, 0.1f) {
                            seedPath(seedH)
                        }
                    }
                    Kind.STAR -> {
                        trail(at, s * 0.016f, s * 0.12f, Color(0xFFFFB347), 0.34f * trailA)
                        glow(at, s * 0.1f, 0.42f * twinkle * alpha, Color(0xFFFFB347))
                        sprite("sg.star.${s.toInt()}", at, Clay.star, scale * (0.97f + 0.05f * twinkle), rot, alpha, 0.05f, 0.1f) {
                            starPath(Origin, starR)
                        }
                    }
                    Kind.CLOUD -> {
                        sprite("sg.cloud.${s.toInt()}", at, cloudClay, scale, 0f, alpha, 0.08f, 0.1f) { cloudPath(Origin, cloudW) }
                        if (alpha > 0.3f) withTransform({ scale(scale, scale, at) }) {
                            beadFace(at.plus(-cloudW * 0.02f, cloudW * 0.17f), cloudW * 0.42f, 0f, sleepy = true)
                        }
                    }
                }
            }
        }
    }

    /** A plump seed with a soft point at the top, centred on the origin. */
    private fun seedPath(h: Float) = Path().apply {
        val w = h * 0.38f
        moveTo(0f, -h * 0.5f)
        cubicTo(w * 0.35f, -h * 0.3f, w, -h * 0.05f, w, h * 0.17f)
        cubicTo(w, h * 0.38f, w * 0.55f, h * 0.5f, 0f, h * 0.5f)
        cubicTo(-w * 0.55f, h * 0.5f, -w, h * 0.38f, -w, h * 0.17f)
        cubicTo(-w, -h * 0.05f, -w * 0.35f, -h * 0.3f, 0f, -h * 0.5f)
        close()
    }

    /** A short soft tail above a falling light. Only the fall itself leaves one. */
    private fun DrawScope.trail(at: Offset, w: Float, h: Float, c: Color, a: Float) {
        if (a <= 0.01f) return
        drawRoundRect(
            Brush.verticalGradient(listOf(c.copy(alpha = 0f), c.copy(alpha = a)), startY = at.y - h, endY = at.y),
            Offset(at.x - w / 2f, at.y - h), Size(w, h), CornerRadius(w / 2f),
        )
    }

    private fun DrawScope.glow(at: Offset, r: Float, a: Float, c: Color) {
        if (a <= 0.01f) return
        drawCircle(Brush.radialGradient(listOf(c.copy(alpha = a), c.copy(alpha = 0f)), at, r), r, at)
    }

    private fun DrawScope.drawBursts(s: Float) {
        for (b in bursts) {
            val u = (b.t / 0.6f).coerceIn(0f, 1f)
            val e = 1f - (1f - u) * (1f - u)
            val a = 1f - u
            val c = Offset(b.x * s, b.y * s)
            val r = s * (if (b.big) 0.16f else 0.1f) * e + s * 0.03f
            drawCircle((if (b.big) OrangeC else Cream).copy(alpha = a * 0.9f), r, c, style = Stroke(s * 0.012f * (1f - u * 0.7f)))
            val n = if (b.big) 7 else 5
            for (i in 0 until n) {
                val ang = i * 2f * PI.toFloat() / n + 0.4f
                val d = r * 1.25f
                drawCircle(
                    (if (b.big) Color(0xFFFFD96A) else Cream).copy(alpha = a), s * 0.008f * (1f - u * 0.5f),
                    Offset(c.x + cos(ang) * d, c.y + sin(ang) * d),
                )
            }
        }
    }

    // ---- the companion

    private fun DrawScope.companion(s: Float) {
        val k = poseK
        val still = reduceMotion
        val wob = if (still || game.wobble <= 0f) 0f else sin(time * 20f) * 0.2f * (game.wobble / Tuning.WOBBLE_SECONDS)
        val sq = if (still) 0f else squash.x
        val x = poseX * s
        val dy = (if (still) 0f else bounce.x) + 0.012f * sq
        val eyeY = (poseY + dy) * s
        val angle = tilt.x + wob
        val basketH = 0.225f * k * s
        val bottom = eyeY - 0.1f * k * s
        val top = bottom - basketH
        val pivot = Offset(x, eyeY)
        val u = 60f / s
        // the face, then the basket over it like a hat
        drawIntoCanvas { c ->
            face.draw(
                c.nativeCanvas, s, brain, scale = k, eyesAt = (eyeY - s / 2f) * u, eyesAtX = (x - s / 2f) * u,
                tiltAdd = angle, clear = false,
            )
        }
        // the basket is shaded once at its biggest and scaled down while playing
        val refW = 0.58f * K_REF * s
        val refH = 0.225f * K_REF * s
        val fit = k / K_REF
        withTransform({ rotate(angle * 180f / PI.toFloat(), pivot); scale(1f + 0.10f * sq, 1f - 0.12f * sq, Offset(x, bottom)) }) {
            val at = Offset(x, top)
            sprite("sg.basket.${s.toInt()}", at, orangeClay, fit, lift = 0.08f, shadow = 0.1f) { basketPath(refW, refH) }
            // woven grooves down the bowl
            withTransform({ scale(fit, fit, at) }) {
                val g = Color(0xFFC93A0A).copy(alpha = 0.55f)
                for (i in -1..1) {
                    val gx = at.x + i * refW * 0.22f
                    drawLine(g, Offset(gx, at.y + refH * 0.2f), Offset(gx + i * refW * 0.03f, at.y + refH * (0.86f - 0.1f * abs(i))), refW * 0.014f, StrokeCap.Round)
                }
            }
            sprite("sg.rim.${s.toInt()}", at, creamClay, fit, lift = 0.04f, shadow = 0.1f) {
                val rw = refW * 1.08f
                val rh = refH * 0.26f
                Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(Rect(-rw / 2f, -rh * 0.5f, rw / 2f, rh * 0.5f), CornerRadius(rh / 2f))) }
            }
        }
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

    // ---- the garden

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

    /** The garden bed: a convex cream plate rising from the bottom, lit from the top left like the clock dial. */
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
            // a thin lit line along the top-left rim, and a soft shade pooling at the bottom
            drawArc(
                Color.White.copy(alpha = 0.7f), 215f, 70f, false, Offset(c.x - r + s * 0.008f, c.y - r + s * 0.008f),
                Size((r - s * 0.008f) * 2f, (r - s * 0.008f) * 2f), style = Stroke(s * 0.004f, cap = StrokeCap.Round),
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
        val moundW = s * 0.046f
        val moundH = s * 0.017f
        sprite("sg.mound.${s.toInt()}", base, soilClay, lift = 0.04f, shadow = 0.05f) {
            Path().apply { addOval(Rect(-moundW / 2f, -moundH * 0.6f, moundW / 2f, moundH * 0.6f)) }
        }
        if (g <= 0.001f) {
            drawCircle(Color(0xFF45362B), s * 0.0068f, base.plus(0f, -s * 0.002f))
            drawCircle(Color(0xFFC5F23C), s * 0.0048f, base.plus(0f, -s * 0.002f))
        }
        if (g <= 0.001f) return
        val sway = if (reduceMotion) 0f else sin(time * 1.3f + index * 0.9f) * s * 0.0035f
        val growing = if (reduceMotion) 0f else (gardenKick * (0.5f + 0.5f * sin(time * 9f + index))).coerceIn(0f, 1f)
        val growsNow = !reduceMotion && game.phase == Phase.DONE && g > 0f && g < 1f
        val full = s * 0.1f
        val stemH = full * (0.28f + 0.72f * min(1f, g / 0.68f))
        val top = Offset(base.x + sway, base.y - stemH)
        // stem, with a lit edge
        drawLine(leafClay.shade, base.plus(0f, -s * 0.004f), top, s * 0.013f, StrokeCap.Round)
        drawLine(leafClay.body, base.plus(-s * 0.001f, -s * 0.004f), top.plus(-s * 0.001f, 0f), s * 0.009f, StrokeCap.Round)
        // leaves
        val leafS = 0.45f + 0.55f * min(1f, g * 2.2f)
        val leafAt = Offset(base.x + sway * 0.5f, base.y - stemH * 0.5f)
        val lw = s * 0.04f
        sprite("sg.leaf.${s.toInt()}", leafAt.plus(-s * 0.012f, 0f), leafClay, leafS, -38f, lift = 0.04f, shadow = 0.1f) { leafPath(lw) }
        sprite("sg.leaf.${s.toInt()}", leafAt.plus(s * 0.012f, -s * 0.008f), leafClay, leafS, 38f + 180f * 0f, lift = 0.04f, shadow = 0.1f) { leafPath(lw) }
        if (growsNow) {
            for (i in 0 until 3) {
                val ph = (time * 0.9f + i / 3f + index * 0.17f) % 1f
                drawCircle(
                    Color(0xFFC5F23C).copy(alpha = (1f - ph) * 0.9f), s * 0.0055f * (1f - ph * 0.4f),
                    Offset(top.x + sin((i * 2.1f + index).toFloat()) * s * 0.02f, top.y - ph * s * 0.05f - s * 0.012f),
                )
            }
        }
        // bud, then bloom
        val c = colour.coerceIn(0, Garden.COLOURS - 1)
        when {
            g >= 0.68f -> {
                val b = ((g - 0.68f) / 0.14f).coerceIn(0f, 1f)
                val sc = (0.35f + 0.65f * b) * (1f + 0.1f * growing)
                val d = s * 0.025f
                sprite("sg.flower.$c.${s.toInt()}", top, petals[c], sc, sway * 40f / s, lift = 0.05f, shadow = 0.1f) { flowerPath(d) }
                sprite("sg.core.$c.${s.toInt()}", top, cores[c], sc, lift = 0.03f, shadow = 0.08f) { circlePath(Origin, s * 0.0148f) }
            }
            g >= 0.34f -> {
                val b = ((g - 0.34f) / 0.12f).coerceIn(0f, 1f)
                val bh = s * 0.044f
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
        number(game.points.toString(), Offset(s * 0.5f, s * 0.123f), s * 0.078f, creamClay, sc)
    }

    private fun DrawScope.readyNumber(s: Float) {
        if (countShown <= 0) return
        val sc = if (reduceMotion) 1f else 1f + 0.5f * exp(-countT * 9f) * cos(countT * 14f)
        val a = (1f - ((countT - 0.7f) / 0.3f).coerceIn(0f, 1f))
        number(countShown.toString(), Offset(s * 0.5f, s * 0.3f), s * 0.2f, creamClay, sc, a.coerceAtLeast(0.2f))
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
        val y = s * 0.125f
        number("+", Offset(left + plusW / 2f, y), h, orangeClay, e)
        number(digits, Offset(left + plusW + gap + widthOf(digits, h) / 2f, y), h, creamClay, e)
    }

    // ---- ring

    private fun DrawScope.ring(s: Float) {
        val width = s * 0.02f * (1f + (if (reduceMotion) 0f else 0.6f * goFlash))
        val radius = s * 0.5f - s * 0.01f - s * 0.011f - width * 0.5f
        val c = Offset(s / 2f, s / 2f)
        val tl = Offset(c.x - radius, c.y - radius)
        val sz = Size(radius * 2f, radius * 2f)
        // the gauge leaves a gap at six o'clock for the page dots, like the weather ring
        val start0 = 90f + RING_GAP / 2f
        val full = 360f - RING_GAP
        drawArc(Cream.copy(alpha = 0.10f), start0, full, false, tl, sz, style = Stroke(width, cap = StrokeCap.Round))
        val frac = ringShown.coerceIn(0f, 1f)
        val draining = game.phase == Phase.PLAYING || game.phase == Phase.PAUSED
        val sweep = full * frac
        if (sweep < 0.5f) {
            if (!draining) {
                val a = Math.toRadians(start0.toDouble())
                drawCircle(OrangeC, width / 2f, Offset(c.x + radius * cos(a).toFloat(), c.y + radius * sin(a).toFloat()))
            }
            return
        }
        val start = if (draining) start0 + full - sweep else start0
        drawArc(OrangeC, start, sweep, false, tl, sz, style = Stroke(width, cap = StrokeCap.Round))
        // the moulded highlight along the lit inner edge
        val hr = radius - width * 0.28f
        drawArc(
            Color(0xFFFF9A66).copy(alpha = 0.55f), start, sweep, false,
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
            val clay = if (primary) orangeClay else creamClay
            sprite("sg.btn.${b.action.name}.${s.toInt()}", at, clay, sc, 0f, min(1f, e * 1.4f), 0.1f, 0.2f) {
                Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(Rect(-w / 2f, -h / 2f, w / 2f, h / 2f), CornerRadius(min(w, h) / 2f))) }
            }
            withTransform({ scale(sc, sc, at) }) {
                glyphFor(b.action, at, h, if (primary) Cream else Color(0xFF1E1B19))
                if (focusVisible && i == focusIndex) {
                    drawRoundRect(
                        Cream.copy(alpha = 0.95f), Offset(at.x - w / 2f - s * 0.014f, at.y - h / 2f - s * 0.014f),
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
        /** The companion's eye line and size while playing, tuned so the basket rim sits on the catch line. */
        const val K_PLAY = 0.44f
        const val K_REF = 0.5f
        /** Degrees left open at the bottom of the ring for the page dots. */
        const val RING_GAP = 30f
        const val EYE_Y_PLAY = Tuning.CATCH_Y + 0.225f * K_PLAY + 0.1f * K_PLAY
    }
}
