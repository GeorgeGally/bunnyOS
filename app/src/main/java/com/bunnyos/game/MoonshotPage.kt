package com.bunnyos.game

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import com.bunnyos.face.ClockDial
import com.bunnyos.face.ClockPalette
import com.bunnyos.face.Expression
import com.bunnyos.face.FaceBrain
import com.bunnyos.face.FaceRenderer
import com.bunnyos.face.Glyphs
import com.bunnyos.face.rememberFrames
import com.bunnyos.pages.PageContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * Moonshot, the maths race: answer four sums before the computer's bunny finishes its lap.
 * The rules ([MoonshotRun]) are unchanged from the original; this is its page in the games
 * family: black housing, the companion's eyes reacting, cream puffy numbers, moulded buttons, and
 * the race as two rings round the edge (orange is you, cream is the computer).
 */
internal object MoonshotWorld {
    var run = MoonshotRun(); private set
    /** Paused from the page (or by leaving it): the race clock stops; the rules know nothing of it. */
    var paused = false; private set
    val brain = FaceBrain(seed = 23L).apply { autonomous = false; hour = 12f }
    internal val face = FaceRenderer(cells = 300)

    /** In a race: swipes must not leave the page by accident. */
    val racing get() = run.phase == RacePhase.RACING && !paused

    private var questions: List<MoonshotQuestion> = emptyList()
    private var questionsFor = -1 to 0
    /** A wrong choice flashes; a right one pops the chips. */
    internal var flash = 0f; internal var pop = 0f

    fun question(): MoonshotQuestion? {
        if (run.phase != RacePhase.RACING) return null
        val key = run.levelIndex to run.seed
        if (key != questionsFor) { questions = run.level.questions(run.seed); questionsFor = key }
        return questions[run.questionIndex]
    }

    fun update(dt: Float) {
        if (racing) {
            val before = run.phase
            run = run.tick((dt * 1000f).toLong())
            if (before == RacePhase.RACING && run.phase == RacePhase.LOST) brain.show(Expression.SAD, 2.4f, false)
        }
        flash = (flash - dt * 3f).coerceAtLeast(0f)
        pop = (pop - dt * 4f).coerceAtLeast(0f)
        brain.update(dt)
    }

    fun start() {
        run = run.start()
        paused = false
        brain.show(Expression.EXCITED, 1.0f, false)
    }

    fun pick(choice: Int) {
        val q = question() ?: return
        val before = run
        run = run.pick(run.questionIndex, choice, q)
        when {
            run.phase == RacePhase.WON -> brain.show(if (run.finalLevel) Expression.LAUGH else Expression.LOVE, 2.4f, false)
            run.questionIndex > before.questionIndex -> { brain.show(Expression.HAPPY, 0.6f, false); pop = 1f }
            run.missedChoices != before.missedChoices -> { brain.show(Expression.SURPRISED, 0.6f, false); flash = 1f }
        }
    }

    fun pause() { if (run.phase == RacePhase.RACING) { paused = true; brain.show(Expression.SLEEPY, 0f, false) } }
    fun resume() { paused = false; brain.show(Expression.HAPPY, 0.6f, false) }

    /** Leaving the page, the app or the screen holds the race. */
    fun leave() = pause()

    /**
     * Debug staging for screenshots: `--es moonshot ready|racing|won|lost`.
     */
    fun debugStage(name: String) {
        val base = MoonshotRun(seed = 7, levelIndex = 1)
        run = when (name) {
            "racing" -> base.start().copy(questionIndex = 2, elapsedMillis = 21_000)
            "won" -> base.start().copy(questionIndex = MoonshotRun.QUESTIONS_PER_LEVEL, elapsedMillis = 30_000, phase = RacePhase.WON)
            "lost" -> base.start().copy(questionIndex = 2, elapsedMillis = base.level.computerLapMillis, phase = RacePhase.LOST)
            else -> base
        }
        paused = false
        when (run.phase) {
            RacePhase.WON -> brain.show(Expression.LOVE, 0f, false)
            RacePhase.LOST -> brain.show(Expression.SAD, 0f, false)
            else -> brain.show(Expression.NEUTRAL, 0f, false)
        }
    }
}

@Composable
internal fun MoonshotPage(ctx: PageContext, onHome: () -> Unit) {
    DisposableEffect(ctx.active) { onDispose { if (ctx.active) MoonshotWorld.leave() } }
    val frame = rememberFrames(ctx.active) { dt -> MoonshotWorld.update(dt) }
    androidx.compose.foundation.Canvas(
        Modifier.fillMaxSize().pointerInput(Unit) {
            detectTapGestures { pos -> MoonshotScene.tap(pos.x / size.width, pos.y / size.height, onHome) }
        }
    ) {
        @Suppress("UNUSED_EXPRESSION") frame
        drawIntoCanvas { c -> MoonshotScene.draw(c.nativeCanvas, size.minDimension) }
    }
}

/** Drawing and hit-testing for [MoonshotWorld]; positions are fractions of the screen. */
internal object MoonshotScene {
    private val dial = ClockDial()
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val oval = RectF()

    private const val EYES_Y = 0.27f
    private const val PROMPT_Y = 0.5f
    private const val CHIP_Y = 0.71f
    private const val CHIP_R = 0.095f
    private const val CHIP_DX = 0.22f
    private const val PAUSE_Y = 0.88f
    private const val PAUSE_R = 0.055f
    private const val MAIN_Y = 0.7f
    private const val MAIN_R = 0.11f
    private const val SIDE_X = 0.18f

    private class Btn(val id: Int, val x: Float, val y: Float, val r: Float)
    private const val PLAY = 0
    private const val PAUSE = 1
    private const val RESUME = 2
    private const val HOME = 3
    private const val CHIP = 10

    private fun buttons(): List<Btn> {
        val w = MoonshotWorld
        return when {
            w.run.phase == RacePhase.READY -> listOf(Btn(PLAY, 0.5f, MAIN_Y, MAIN_R))
            w.run.phase == RacePhase.RACING && w.paused -> listOf(Btn(HOME, 0.5f - SIDE_X, MAIN_Y, CHIP_R), Btn(RESUME, 0.5f + SIDE_X * 0.6f, MAIN_Y, MAIN_R))
            w.run.phase == RacePhase.RACING -> (0 until 3).map { Btn(CHIP + it, 0.5f + (it - 1) * CHIP_DX, CHIP_Y, CHIP_R) } + Btn(PAUSE, 0.5f, PAUSE_Y, PAUSE_R)
            else -> listOf(Btn(HOME, 0.5f - SIDE_X, MAIN_Y, CHIP_R), Btn(PLAY, 0.5f + SIDE_X * 0.6f, MAIN_Y, MAIN_R))
        }
    }

    fun tap(x: Float, y: Float, onHome: () -> Unit) {
        val hit = buttons().firstOrNull { hypot(x - it.x, y - it.y) <= it.r * 1.3f } ?: return
        when (hit.id) {
            PLAY -> MoonshotWorld.start()
            PAUSE -> MoonshotWorld.pause()
            RESUME -> MoonshotWorld.resume()
            HOME -> { MoonshotWorld.pause(); onHome() }
            else -> {
                val choice = hit.id - CHIP
                if (MoonshotWorld.run.missedChoices and (1 shl choice) == 0) MoonshotWorld.pick(choice)
            }
        }
    }

    fun draw(c: Canvas, s: Float) {
        val w = MoonshotWorld
        c.drawColor(android.graphics.Color.BLACK)
        dotRing(c, s)
        rings(c, s)
        // the companion watches from the top; the eyes carry every reaction
        val u = 60f / s
        w.face.draw(c, s, w.brain, scale = 0.42f, eyesAt = (EYES_Y - 0.5f) * s * u, clear = false)

        val run = w.run
        when {
            run.phase == RacePhase.READY -> {
                level(c, s, 0.47f)
                dial.drawButton(c, s, s * 0.5f, s * MAIN_Y, s * MAIN_R, true, ClockDial.ICON_PLAY, 1f)
            }
            run.phase == RacePhase.RACING && w.paused -> {
                level(c, s, 0.47f)
                homeButton(c, s, 0.5f - SIDE_X)
                dial.drawButton(c, s, s * (0.5f + SIDE_X * 0.6f), s * MAIN_Y, s * MAIN_R, true, ClockDial.ICON_PLAY, 1f)
            }
            run.phase == RacePhase.RACING -> {
                val q = w.question() ?: return
                prompt(c, s, q.prompt)
                q.choices.forEachIndexed { i, label ->
                    val missed = run.missedChoices and (1 shl i) != 0
                    val shake = if (missed) sin(w.flash * 30f) * w.flash * s * 0.012f else 0f
                    val grow = 1f + 0.08f * w.pop
                    chip(c, s, s * (0.5f + (i - 1) * CHIP_DX) + shake, s * CHIP_Y, s * CHIP_R * grow, label, if (missed) 0.35f else 1f)
                }
                dial.drawButton(c, s, s * 0.5f, s * PAUSE_Y, s * PAUSE_R, false, ClockDial.ICON_PAUSE, 0.9f)
            }
            else -> {
                // the end card: the level reached, then home or go again
                val won = run.phase == RacePhase.WON
                val shown = if (won) "${run.levelIndex + 1}/${MoonshotLevel.entries.size}" else "${run.questionIndex}/${MoonshotRun.QUESTIONS_PER_LEVEL}"
                dial.drawPuffyText(c, s, shown, s * 0.5f, s * 0.48f, 0.42f, 1f, orange = won, cream = !won, tabular = false)
                homeButton(c, s, 0.5f - SIDE_X)
                dial.drawButton(c, s, s * (0.5f + SIDE_X * 0.6f), s * MAIN_Y, s * MAIN_R, true,
                    if (won && !run.finalLevel) ClockDial.ICON_PLAY else ClockDial.ICON_RESET, 1f)
            }
        }
    }

    /** "2/6": which race of the six. */
    private fun level(c: Canvas, s: Float, y: Float) {
        val run = MoonshotWorld.run
        dial.drawPuffyText(c, s, "${run.levelIndex + 1}/${MoonshotLevel.entries.size}", s * 0.5f, s * y, 0.3f, 1f, cream = true, tabular = false)
    }

    /** The race: the computer's lap as a thin cream ring, yours as the orange one inside it. */
    private fun rings(c: Canvas, s: Float) {
        val run = MoonshotWorld.run
        val ctr = s / 2f
        fun arc(radius: Float, width: Float, color: Int, alpha: Int, frac: Float) {
            ink.color = color; ink.alpha = alpha; ink.strokeWidth = width
            oval.set(ctr - radius, ctr - radius, ctr + radius, ctr + radius)
            c.drawArc(oval, -90f, 360f * frac.coerceIn(0f, 1f), false, ink)
        }
        val cpuR = s * 0.47f
        val youR = s * 0.425f
        arc(cpuR, s * 0.012f, ClockPalette.DIAL, 50, 1f)
        arc(youR, s * 0.028f, ClockPalette.ORANGE, 45, 1f)
        if (run.phase == RacePhase.READY) return
        arc(cpuR, s * 0.012f, ClockPalette.DIAL, 230, run.computerProgress)
        arc(youR, s * 0.028f, ClockPalette.ORANGE, 255, run.playerProgress)
        // runners: a bead at the head of each lap
        fun head(radius: Float, frac: Float) = (ctr + radius * sin(2 * PI * frac).toFloat()) to (ctr - radius * cos(2 * PI * frac).toFloat())
        head(youR, run.playerProgress).let { (x, y) -> dial.drawBead(c, s, x, y, s * 0.026f) }
        head(cpuR, run.computerProgress).let { (x, y) ->
            fill.color = ClockPalette.DIAL_LIT; fill.alpha = 255
            c.drawCircle(x, y, s * 0.016f, fill)
        }
    }

    /** The question, in cream puffy figures; fractions shaded as a row of little tiles. */
    private fun prompt(c: Canvas, s: Float, p: MoonshotPrompt) {
        val text = when (p) {
            is MoonshotPrompt.Equation -> "${p.left} ${p.sign} ${p.right} = ?"
            is MoonshotPrompt.FractionOf -> "${p.numerator}/${p.denominator} of ${p.total}"
            is MoonshotPrompt.FractionSum -> "${p.left}/${p.denominator} + ${p.right}/${p.denominator}"
            is MoonshotPrompt.Shaded -> { shaded(c, s, p); return }
        }
        // fit the width of the screen's middle
        val gap = 1.6f
        val units = Glyphs.width(text, gap)
        val maxH = s * 0.5f * ClockDial.DIGIT_H * 0.42f
        val h = min(maxH, s * 0.66f / units * 10f)
        dial.drawPuffyText(c, s, text, s * 0.5f, s * PROMPT_Y, h / (s * 0.5f * ClockDial.DIGIT_H), 1f, cream = true, tabular = false)
    }

    private fun shaded(c: Canvas, s: Float, p: MoonshotPrompt.Shaded) {
        val n = p.total
        val tw = s * 0.06f; val th = s * 0.08f; val gap = s * 0.014f
        val total = n * tw + (n - 1) * gap
        var x = s * 0.5f - total / 2f
        for (i in 0 until n) {
            val on = i < p.shaded
            fill.color = if (on) ClockPalette.ORANGE else ClockPalette.DIAL_SHADE
            fill.alpha = if (on) 255 else 90
            oval.set(x, s * PROMPT_Y - th / 2f, x + tw, s * PROMPT_Y + th / 2f)
            c.drawRoundRect(oval, tw * 0.3f, tw * 0.3f, fill)
            x += tw + gap
        }
    }

    /** A moulded cream answer chip with its label in ink, scaled to fit. */
    private fun chip(c: Canvas, s: Float, cx: Float, cy: Float, r: Float, label: String, alpha: Float) {
        dial.drawButton(c, s, cx, cy, r, false, -1, alpha)
        val gap = 1.6f
        val units = Glyphs.width(label, gap)
        val h = min(r * 0.8f, r * 1.3f / units * 10f)
        Glyphs.path(path, label, cx, cy, h, gap)
        ink.color = ClockPalette.INK; ink.alpha = (255 * alpha).toInt(); ink.strokeWidth = h * 0.2f
        c.drawPath(path, ink)
    }

    /** A cream button with a little house: back to the games home. */
    private fun homeButton(c: Canvas, s: Float, x: Float) {
        val cx = s * x; val cy = s * MAIN_Y; val r = s * CHIP_R
        dial.drawButton(c, s, cx, cy, r, false, -1, 1f)
        val k = r * 0.42f
        path.reset()
        path.moveTo(cx - k, cy - k * 0.05f); path.lineTo(cx, cy - k * 0.95f); path.lineTo(cx + k, cy - k * 0.05f)
        path.moveTo(cx - k * 0.7f, cy - k * 0.25f); path.lineTo(cx - k * 0.7f, cy + k * 0.8f); path.lineTo(cx + k * 0.7f, cy + k * 0.8f); path.lineTo(cx + k * 0.7f, cy - k * 0.25f)
        ink.color = ClockPalette.INK; ink.alpha = 255; ink.strokeWidth = r * 0.16f
        c.drawPath(path, ink)
    }

    /** The compass's ring of tiny dots, like the other games. */
    private fun dotRing(c: Canvas, s: Float) {
        val ctr = s / 2f
        val r = s * 0.39f
        for (i in 0 until 60) {
            val a = i * 6.0 * PI / 180.0
            val hour = i % 5 == 0
            fill.color = ClockPalette.DIAL; fill.alpha = if (hour) 70 else 34
            c.drawCircle(ctr + r * sin(a).toFloat(), ctr - r * cos(a).toFloat(), s * if (hour) 0.0048f else 0.0028f, fill)
        }
    }
}
