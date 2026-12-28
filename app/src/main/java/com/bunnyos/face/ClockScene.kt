package com.bunnyos.face

import android.content.Context
import android.graphics.Canvas
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The clock app: one moulded dial with a vertical stack of faces the crown scrolls through,
 * analog (the default) → alarms → timer → stopwatch, looping back to analog. The clock is only a clock; the creature
 * lives on the Face page. Stopwatch and timer state lives in [Chrono], so both keep running
 * while you are elsewhere.
 */
class ClockScene {
    val hands = ClockHands()
    private val dial = ClockDial()
    /** The watch face chosen for the analog clock; null is the moulded dial. */
    internal var look: com.bunnyos.faces.ClockLook? = null
    /** The chosen look is still loading: the analog clock waits for it rather than showing the dial in its place. */
    @Volatile internal var awaiting = false
    /**
     * Faces whose splash is still to come over them (the timer's and the stopwatch's): they are not drawn under it, so the
     * slide in shows the splash and never its digits first.
     */
    internal val veiled = BooleanArray(FACES)

    /** Unbounded step count through the stack; it loops, so stopwatch goes on to analog. */
    private var goal = ANALOG
    /** Requested face in the stack; the drawing springs towards it. */
    var mode: Int
        get() = goal.mod(FACES)
        set(v) { goal = com.bunnyos.pages.Loop.nearest(goal, v, FACES) }

    private var p = 0f
    private var pv = 0f
    private var night = 0f
    private var pressed = -1

    // playful motion: every bit of bounce is a spring, kicked by an event and left to settle
    private val squash = Bouncy(420f, 0.28f)       // the pressed button squashes and springs back
    private val pop = Bouncy(260f, 0.32f)          // numerals pop when they change or are set
    private val ring = Bouncy(70f, 0.55f, 1f)      // the timer ring fills and drains with a springy ease
    private val jiggle = Bouncy(300f, 0.16f)       // the whole dial jiggles when the timer finishes
    private val chips = Array(Chrono.presets.size) { Bouncy(380f, 0.2f) }
    private val lift = Bouncy(150f, 0.75f, 1f)     // the timer's time sits high over the presets (1), lower and wider without them (0)
    private var lastTick = -1L
    private val signal = Bouncy(320f, 0.22f)        // the speaking clock's bead: a nudge each second, a burst on the signal
    private var signalSec = Long.MIN_VALUE
    private var signalPhase = SpeakingClock.Phase.IDLE
    private var lastJiggle = 0L

    var h = 0; private set
    var m = 0; private set
    var s = 0; private set
    private var secFrac = 0f

    fun snap(hour: Int, minute: Int, second: Int) {
        h = hour; m = minute; s = second
        hands.snap(hour, minute, second)
        p = goal.toFloat(); pv = 0f
        night = if (isNight(hour + minute / 60f)) 1f else 0f
    }

    fun snapMode(newMode: Int) { mode = newMode; p = goal.toFloat(); pv = 0f }

    /** Crown or vertical swipe: one face down (+1) or up (-1) the stack. */
    fun scroll(dir: Int, context: Context?) {
        if (mode == TIMER && Chrono.editing && context != null) { Chrono.nudgeMinutes(context, -dir); pop.kick(0.08f); return }
        goal += dir
    }

    /** Advance hands, the stack spring, the night tone and the timer's finish. */
    fun update(dt: Float, hour: Int, minute: Int, second: Int, fraction: Float, smooth: Float = 0f) {
        h = hour; m = minute; s = second; secFrac = fraction
        hands.update(dt, hour, minute, second, smooth)
        val k = 150f; val z = 0.8f
        var rem = dt
        while (rem > 0f) {
            val st = minOf(rem, 1f / 240f)
            pv += (k * (goal - p) - 2f * z * sqrt(k) * pv) * st
            p += pv * st
            rem -= st
        }
        val nightTarget = if (isNight(hour + minute / 60f)) 1f else 0f
        night += (nightTarget - night) * (1f - kotlin.math.exp(-dt * 1.5f))
        if (Chrono.timerRunning && Chrono.timerLeftMs() == 0L) Chrono.finish()

        // a small pop on every visible tick of the stopwatch or timer
        val now = Chrono.clock()
        val tick = when (mode) {
            STOPWATCH -> Chrono.stopwatchMs(now) / 1000L
            TIMER -> (Chrono.timerLeftMs(now) + 999) / 1000
            else -> -1L
        }
        if (tick != lastTick) { if (lastTick >= 0 && tick >= 0) pop.kick(TICK_POP); lastTick = tick }
        // the ring follows the time left; finishing fills it right back up
        ring.target = if (Chrono.finishedAt != 0L) 1f else Chrono.timerLeftMs(now) / Chrono.timerTotalMs().toFloat()
        lift.target = if (Chrono.timerIdle) 1f else 0f
        if (Chrono.finishedAt != 0L && now - lastJiggle > JIGGLE_EVERY_MS) { jiggle.kick(JIGGLE_DEG); pop.kick(0.09f); lastJiggle = now }
        if (Chrono.finishedAt == 0L) lastJiggle = 0L
        // the speaking clock's cue nudges once a second while it counts down and bursts on the signal
        val phase = SpeakingClock.phase
        if (phase == SpeakingClock.Phase.COUNTING) {
            val sec = (SpeakingClock.targetNanos - System.nanoTime()) / 1_000_000_000L
            if (sec != signalSec) { if (signalSec != Long.MIN_VALUE) signal.kick(SIGNAL_TICK); signalSec = sec }
        } else signalSec = Long.MIN_VALUE
        if (phase == SpeakingClock.Phase.SIGNAL && signalPhase != phase) signal.kick(SIGNAL_BURST)
        if (phase == SpeakingClock.Phase.COUNTING && signalPhase == SpeakingClock.Phase.IDLE) signal.kick(SIGNAL_TICK)
        signalPhase = phase
        // a stopped stopwatch holds its digits perfectly still
        if (mode == STOPWATCH && !Chrono.swRunning) pop.rest()
        squash.step(dt); pop.step(dt); ring.step(dt); jiggle.step(dt); signal.step(dt); lift.step(dt)
        chips.forEach { it.step(dt) }
    }

    /** How far the numerals are stretched by their pop right now; 0 is at rest. */
    internal val stretch get() = pop.x

    /** The stopwatch is showing, stopped, and everything around it has settled: the next frame would look the same. */
    // a veiled stopwatch keeps drawing, so its digits come the frame its splash leaves
    val still get() = mode == STOPWATCH && !veiled[STOPWATCH] && !Chrono.swRunning && abs(goal - p) < 0.0005f && abs(pv) < 0.005f &&
        pop.settled && squash.settled && (night < 0.002f || night > 0.998f)

    /** Signed distance of face [i] from the stack's position, around the loop. */
    private fun offset(i: Int) = com.bunnyos.pages.Loop.distance(i, p, FACES)
    private fun weight(i: Int) = (1f - abs(offset(i)) * 1.25f).coerceIn(0f, 1f)
    /** How present face [i] is in the stack right now, 0..1 (the alarms layer fades with it). */
    fun faceWeight(i: Int) = weight(i)
    /** Signed distance of face [i] from the stack's position, in faces. */
    fun faceOffset(i: Int) = offset(i)

    fun draw(canvas: Canvas, size: Float) {
        val r = size / 2f
        val c = size / 2f
        val now = Chrono.clock()
        canvas.save()
        canvas.rotate(jiggle.x * weight(TIMER), c, c)
        val wA = weight(ANALOG); val wS = weight(STOPWATCH); val wT = weight(TIMER)
        val swMs = Chrono.stopwatchMs(now)
        val ringing = Chrono.finishedAt != 0L
        val look = look
        val waiting = look == null && awaiting
        if (waiting && wA > 0.99f) canvas.drawColor(android.graphics.Color.BLACK)
        else {
            // the clock's plate is the system colour, solid, with its marks in ink and the second hand in its candy
            val base = com.bunnyos.Accent.base
            dial.secondColour = com.bunnyos.Candy.behind(base)
            // stopwatch, timer and alarm writing then reads on it too: white on a dark colour, ink on a light one
            dial.ground = base
            dial.drawDial(canvas, size, if (look == null && !waiting) wA else 0f, night)
        }
        if (wA > 0.01f && !waiting) {
            if (look != null) look.draw(canvas, size, wA, h, m, s, secFrac)
            else dial.drawHands(canvas, size, hands, wA, seconds = true)
        }

        fun slide(i: Int, block: () -> Unit) {
            val w = weight(i)
            if (w <= 0.01f || veiled[i]) return
            canvas.save()
            canvas.translate(0f, offset(i) * r * 0.32f)
            block()
            canvas.restore()
        }

        if (SpeakingClock.phase != SpeakingClock.Phase.IDLE && wA > 0.01f) drawSignal(canvas, size, wA)

        slide(STOPWATCH) {
            // big MM:SS with the milliseconds under it, in the system colour; an hour and more shrinks to fit
            val text = Chrono.minSec(swMs)
            val unit = Glyphs.width(text, ClockDial.DIGIT_GAP, tabular = true) * ClockDial.DIGIT_H / 10f
            val big = minOf(SW_S, SW_MAX_W / unit)
            val cyBig = c + r * SW_Y
            popped(canvas, c, cyBig) {
                dial.drawPuffyText(canvas, size, text, c, cyBig, big, wS, if (Chrono.swRunning) 0.5f + 0.5f * cos((swMs % 1000) / 1000f * 2f * PI.toFloat()) else 1f)
            }
            dial.drawPuffyText(canvas, size, Chrono.millis(swMs), c, c + r * SW_MS_Y, SW_MS_S, wS, orange = true)
            Chrono.laps.lastOrNull()?.let { lap ->
                val prev = if (Chrono.laps.size > 1) Chrono.laps[Chrono.laps.size - 2] else 0L
                dial.drawPuffyText(canvas, size, Chrono.minSec(lap - prev) + "." + Chrono.millis(lap - prev), c, c + r * SW_LAP_Y, 0.3f, wS * 0.8f, orange = true)
            }
            dial.drawRing(canvas, size, (swMs % 60_000L) / 60_000f, wS, 0f)
            button(canvas, size, 10, c - r * BTN_SIDE_X, c + r * BTN_Y, r * BTN_SMALL, false,
                if (Chrono.swRunning) ClockDial.ICON_LAP else ClockDial.ICON_RESET, wS)
            button(canvas, size, 11, c + r * BTN_SIDE_X, c + r * BTN_Y, r * BTN_BIG, true,
                if (Chrono.swRunning) ClockDial.ICON_PAUSE else ClockDial.ICON_PLAY, wS)
        }

        slide(TIMER) {
            val left = Chrono.timerLeftMs(now)
            val frac = left / Chrono.timerTotalMs().toFloat()
            val pulse = if (ringing) (0.5f + 0.5f * sin((now - Chrono.finishedAt) / 160f)) else 0f
            dial.drawRing(canvas, size, ring.x, wT, pulse)
            val secs = if (ringing) 0L else (left + 999) / 1000
            val text = "${secs / 60}:" + (secs % 60).toString().padStart(2, '0')
            val bounce = if (ringing) -abs(sin((now - Chrono.finishedAt) / 140f)) * r * 0.05f else 0f
            val cyTime = c + r * timeY(lift.x)
            popped(canvas, c, cyTime) {
                dial.drawPuffyText(canvas, size, text, c, cyTime + bounce, timeScale(text, lift.x), wT, 1f, orange = Chrono.editing || ringing, colonGap = TIME_COLON_GAP)
            }
            val idle = !Chrono.timerRunning && Chrono.timerLeftMs(now) == Chrono.timerTotalMs() && !ringing
            val playY = if (idle) RIM_R else TIMER_BTN_Y
            if (idle) {
                Chrono.presets.forEachIndexed { i, mins ->
                    val x = c + r * chipX(i)
                    val cy = c + r * chipY(i)
                    canvas.save()
                    canvas.rotate(chips[i].x, x, cy)
                    val sc = 1f + chips[i].x / 120f
                    canvas.scale(sc, sc, x, cy)
                    dial.drawChip(canvas, size, x, cy, r * CHIP_R, mins.toString(), mins == Chrono.timerMinutes, wT)
                    canvas.restore()
                }
            } else if (ringing) {
                // done: one big centred button, any tap dismisses
                button(canvas, size, 30, c, c + r * TIMER_BTN_Y, r * BTN_BIG, true, ClockDial.ICON_RESET, wT)
            } else {
                button(canvas, size, 20, c - r * BTN_SIDE_X, c + r * TIMER_BTN_Y, r * BTN_SMALL, false, ClockDial.ICON_RESET, wT)
            }
            if (!ringing) {
                val x = if (idle) c else c + r * BTN_SIDE_X
                button(canvas, size, 21, x, c + r * playY, r * BTN_BIG, true,
                    if (Chrono.timerRunning) ClockDial.ICON_PAUSE else ClockDial.ICON_PLAY, wT)
            }
        }
        canvas.restore()
    }

    /**
     * The speaking clock's cue, low on the dial: a bead that nudges each second while the
     * announcement counts down, never the time as digits. On the signal it bursts into a ring that fades out.
     */
    private fun drawSignal(canvas: Canvas, size: Float, alpha: Float) {
        val r = size / 2f
        val cx = r
        val cy = r + r * SIGNAL_Y
        val a = (alpha * 255).toInt()
        canvas.saveLayerAlpha(0f, 0f, size, size, a)
        val sc = 1f + signal.x
        canvas.save()
        canvas.scale(sc, sc, cx, cy)
        if (SpeakingClock.phase == SpeakingClock.Phase.COUNTING) dial.drawBead(canvas, size, cx, cy, r * SIGNAL_BEAD_R)
        canvas.restore()
        if (SpeakingClock.phase == SpeakingClock.Phase.SIGNAL) {
            val t = ((System.nanoTime() - SpeakingClock.targetNanos) / 1e9f / 0.6f).coerceIn(0f, 1f)
            val e = 1f - (1f - t) * (1f - t)
            burst.strokeWidth = r * 0.035f * (1f - t) + 1f
            burst.alpha = ((1f - t) * 255).toInt()
            canvas.drawCircle(cx, cy, r * (SIGNAL_BEAD_R + 0.2f * e), burst)
        }
        canvas.restore()
    }

    private val burst = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE
        color = ClockPalette.ORANGE
    }

    /** Press depth of a button: 0..1 while its squash spring is moving. */
    private val press get() = squash.x.coerceIn(0f, 1f)

    /** Draw a button squashed by its spring: wider and shorter when pressed, then a little wobble. */
    private fun button(canvas: Canvas, size: Float, id: Int, cx: Float, cy: Float, radius: Float, primary: Boolean, icon: Int, alpha: Float) {
        val q = if (pressed == id) squash.x * 0.16f else 0f
        canvas.save()
        canvas.scale(1f + q, 1f - q, cx, cy + radius)
        dial.drawButton(canvas, size, cx, cy, radius, primary, icon, alpha, if (pressed == id) press else 0f)
        canvas.restore()
    }

    /** Numerals at (cx, cy) inside the current pop: a little squash and stretch around their centre. */
    private inline fun popped(canvas: Canvas, cx: Float, cy: Float, block: () -> Unit) {
        canvas.save()
        canvas.scale(1f + pop.x, 1f - pop.x * 0.6f, cx, cy)
        block()
        canvas.restore()
    }

    private fun press(id: Int) { pressed = id; squash.kick(1f) }

    /**
     * A tap at screen pixel (x, y) on a `size` canvas. Returns true when it hit a control.
     */
    fun tap(x: Float, y: Float, size: Float, context: Context): Boolean {
        val r = size / 2f
        val c = size / 2f
        fun hit(cx: Float, cy: Float, rad: Float) = hypot(x - cx, y - cy) <= rad * 1.35f
        when (mode) {
            ANALOG -> { SpeakingClock.toggle(context); return true }
            STOPWATCH -> {
                if (hit(c - r * BTN_SIDE_X, c + r * BTN_Y, r * BTN_SMALL)) { Chrono.stopwatchLapOrReset(); press(10); if (Chrono.swRunning) pop.kick(0.06f); return true }
                if (hit(c + r * BTN_SIDE_X, c + r * BTN_Y, r * BTN_BIG) || hit(c, c + r * SW_Y, r * 0.3f)) {
                    // starting crouches first, then springs; stopping freezes the digits mid-bounce
                    Chrono.stopwatchToggle()
                    if (Chrono.swRunning) pop.kick(START_CROUCH) else pop.rest()
                    press(11); return true
                }
            }
            TIMER -> {
                if (Chrono.finishedAt != 0L) { press(30); Chrono.dismiss(); Chrono.resetTimer(context); pop.kick(0.08f); return true }
                val now = Chrono.clock()
                val idle = !Chrono.timerRunning && Chrono.timerLeftMs(now) == Chrono.timerTotalMs()
                if (idle) {
                    Chrono.presets.forEachIndexed { i, mins ->
                        if (hypot(x - c - r * chipX(i), y - c - r * chipY(i)) <= r * CHIP_HIT) {
                            Chrono.setMinutes(context, mins); chips[i].kick(CHIP_WOBBLE_DEG); pop.kick(0.1f); return true
                        }
                    }
                    if (hit(c, c + r * RIM_R, r * BTN_BIG)) { pop.kick(START_CROUCH); Chrono.timerToggle(context); press(21); return true }
                    if (hit(c, c + r * timeY(lift.target), r * 0.3f)) { Chrono.editing = !Chrono.editing; return true }
                } else {
                    if (hit(c - r * BTN_SIDE_X, c + r * TIMER_BTN_Y, r * BTN_SMALL)) { Chrono.resetTimer(context); press(20); pop.kick(0.08f); return true }
                    if (hit(c + r * BTN_SIDE_X, c + r * TIMER_BTN_Y, r * BTN_BIG) || hit(c, c + r * timeY(lift.target), r * 0.3f)) {
                        pop.kick(if (Chrono.timerRunning) 0.07f else START_CROUCH)
                        Chrono.timerToggle(context); press(21); return true
                    }
                }
            }
        }
        return false
    }

    /** Low-power ambient clock. Drift is in layout units (60 across). */
    fun drawAmbient(canvas: Canvas, size: Float, hour: Int, minute: Int, driftX: Float, driftY: Float) {
        canvas.drawColor(android.graphics.Color.BLACK)
        // a sleeping screen is lit so little that a thin grey line cannot be seen: the same lines, brighter and thicker
        val step = size * SLEEP_LINE
        for (i in 0 until 4) {
            val layer = canvas.saveLayer(0f, 0f, size, size, sleepPaint)
            canvas.drawColor(android.graphics.Color.BLACK)
            canvas.translate(if (i % 2 == 0) 0f else step, if (i < 2) 0f else step)
            if (look?.drawAmbient(canvas, size, hour, minute, driftX, driftY) != true) dial.drawAmbient(canvas, size, hour, minute, driftX, driftY)
            canvas.restoreToCount(layer)
        }
    }

    private val sleepPaint = android.graphics.Paint().apply {
        xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.LIGHTEN)
        colorFilter = android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix().apply { setScale(1.7f, 1.7f, 1.7f, 1f) })
    }

    companion object {
        /** The stopwatch: numeral scales, the widest its time may get, and the rows' heights, in radii. */
        private const val SW_S = 0.92f
        private const val SW_MS_S = 0.44f
        private const val SW_MAX_W = 1.45f
        private const val SW_LAP_Y = -0.58f
        private const val SW_Y = -0.24f
        private const val SW_MS_Y = 0.135f
        /** How much the sleeping clock's lines are thickened, in dial widths: about two pixels. */
        private const val SLEEP_LINE = 0.0045f
        const val ANALOG = 0
        const val ALARMS = 1
        const val TIMER = 2
        const val STOPWATCH = 3
        const val FACES = 4

        private const val BTN_Y = 0.47f
        private const val TIMER_BTN_Y = 0.55f
        private const val BTN_SIDE_X = 0.27f
        private const val BTN_BIG = 0.16f
        private const val BTN_SMALL = 0.11f

        /** The waiting timer: start at the bottom of the rim, the presets on either side of it, in radii. */
        internal const val RIM_R = 0.665f
        internal const val CHIP_R = 0.2f
        /** A preset's touch radius: 44 dp across on the smallest (192 dp) dial. */
        internal const val CHIP_HIT = 0.23f
        private val CHIP_DEG = floatArrayOf(171f, 130f, 50f, 9f)
        internal fun chipX(i: Int) = RIM_R * cos(Math.toRadians(CHIP_DEG[i].toDouble())).toFloat()
        internal fun chipY(i: Int) = RIM_R * sin(Math.toRadians(CHIP_DEG[i].toDouble())).toFloat()

        /** The timer's numerals: their scale, and the widest they may get (radii) over the presets and without them. */
        private const val TIME_S = 1.12f
        private const val TIME_COLON_GAP = 1.1f
        internal fun timeY(lift: Float) = -0.14f - 0.25f * lift
        internal fun timeWidth(text: String, s: Float) =
            Glyphs.width(text, ClockDial.DIGIT_GAP, tabular = true, colonGap = TIME_COLON_GAP) * ClockDial.DIGIT_H / 10f * s
        internal fun timeScale(text: String, lift: Float) =
            minOf(TIME_S, (1.5f - 0.19f * lift) / timeWidth(text, 1f))

        private const val TICK_POP = 0.035f
        private const val START_CROUCH = -0.12f
        private const val CHIP_WOBBLE_DEG = 14f
        private const val JIGGLE_DEG = 4f
        private const val JIGGLE_EVERY_MS = 1600L

        private const val SIGNAL_Y = 0.42f
        private const val SIGNAL_BEAD_R = 0.05f
        private const val SIGNAL_TICK = 0.25f
        private const val SIGNAL_BURST = 0.6f

        fun isNight(hour: Float) = hour >= 21.5f || hour < 6.5f

        /** Burn-in drift for a given minute, in layout units. */
        fun drift(minuteOfEpoch: Long): Pair<Float, Float> =
            (sin(minuteOfEpoch * 0.7) * 1.6).toFloat() to (cos(minuteOfEpoch * 1.3) * 1.6).toFloat()
    }
}
