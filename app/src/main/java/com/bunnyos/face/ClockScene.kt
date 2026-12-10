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
 * analog (the default) → digital → stopwatch → timer. The clock is only a clock; the creature
 * lives on the Face page. Stopwatch and timer state lives in [Chrono], so both keep running
 * while you are elsewhere.
 */
class ClockScene {
    val hands = ClockHands()
    private val dial = ClockDial()

    /** Requested face in the stack; the drawing springs towards it. */
    var mode = ANALOG
    /** Compatibility with the two-face clock: true = digital. */
    var digital: Boolean
        get() = mode == DIGITAL
        set(v) { mode = if (v) DIGITAL else ANALOG }

    private var p = 0f
    private var pv = 0f
    private var night = 0f
    private var press = 0f
    private var pressed = -1

    var h = 0; private set
    var m = 0; private set
    var s = 0; private set
    private var secFrac = 0f

    fun snap(hour: Int, minute: Int, second: Int, digitalNow: Boolean = digital) {
        h = hour; m = minute; s = second
        hands.snap(hour, minute, second)
        digital = digitalNow
        p = mode.toFloat(); pv = 0f
        night = if (isNight(hour + minute / 60f)) 1f else 0f
    }

    fun snapMode(newMode: Int) { mode = newMode; p = newMode.toFloat(); pv = 0f }

    /** Crown or vertical swipe: one face down (+1) or up (-1) the stack. */
    fun scroll(dir: Int, context: Context?) {
        if (mode == TIMER && Chrono.editing && context != null) { Chrono.nudgeMinutes(context, -dir); return }
        mode = (mode + dir).coerceIn(ANALOG, TIMER)
    }

    /** Advance hands, the stack spring, the night tone and the timer's finish. */
    fun update(dt: Float, hour: Int, minute: Int, second: Int, fraction: Float, smooth: Float = 0f) {
        h = hour; m = minute; s = second; secFrac = fraction
        hands.update(dt, hour, minute, second, smooth)
        val k = 150f; val z = 0.8f
        var rem = dt
        while (rem > 0f) {
            val st = minOf(rem, 1f / 240f)
            pv += (k * (mode - p) - 2f * z * sqrt(k) * pv) * st
            p += pv * st
            rem -= st
        }
        val nightTarget = if (isNight(hour + minute / 60f)) 1f else 0f
        night += (nightTarget - night) * (1f - kotlin.math.exp(-dt * 1.5f))
        if (Chrono.timerRunning && Chrono.timerLeftMs() == 0L) Chrono.finish()
        press = (press - dt * 5f).coerceAtLeast(0f)
    }

    private fun weight(i: Int) = (1f - abs(i - p) * 1.25f).coerceIn(0f, 1f)

    fun draw(canvas: Canvas, size: Float) {
        val r = size / 2f
        val c = size / 2f
        val now = Chrono.clock()
        val wA = weight(ANALOG); val wD = weight(DIGITAL); val wS = weight(STOPWATCH); val wT = weight(TIMER)
        val swMs = Chrono.stopwatchMs(now)
        val dotDeg = when {
            wD > 0.5f -> (s + secFrac) * 6f
            wS > 0.5f -> (swMs % 60_000L) / 1000f * 6f
            else -> -1f
        }
        val ringing = Chrono.finishedAt != 0L
        val led = maxOf(hands.minuteFlash * wA, if (ringing && wT > 0.5f) (0.5f + 0.5f * sin(now / 120f)) else 0f, if (Chrono.swRunning) wS * 0.6f else 0f)
        dial.drawDial(canvas, size, wA, night, led, dotDeg)
        if (wA > 0.01f) dial.drawHands(canvas, size, hands, wA, seconds = true)

        fun slide(i: Int, block: () -> Unit) {
            val w = weight(i)
            if (w <= 0.01f) return
            canvas.save()
            canvas.translate(0f, (i - p) * r * 0.32f)
            block()
            canvas.restore()
        }

        slide(DIGITAL) {
            val text = (if (h % 12 == 0) 12 else h % 12).toString() + ":" + m.toString().padStart(2, '0')
            val glow = 0.5f + 0.5f * cos(secFrac * 2f * PI.toFloat())
            dial.drawDigital(canvas, size, text, wD, 0f, glow)
        }

        slide(STOPWATCH) {
            val total = swMs / 1000L
            val text = "${total / 60}:" + (total % 60).toString().padStart(2, '0')
            // big m:ss with a small tenths digit sitting on its baseline
            val tenths = ((swMs / 100) % 10).toString()
            val hBig = r * ClockDial.DIGIT_H * SW_S
            val hSmall = r * ClockDial.DIGIT_H * SW_TENTHS_S
            val wBig = Glyphs.width(text, ClockDial.DIGIT_GAP) * hBig / 10f
            val wSmall = Glyphs.width(tenths, ClockDial.DIGIT_GAP) * hSmall / 10f
            val gapPx = r * 0.12f
            val x0 = c - (wBig + gapPx + wSmall) / 2f
            val cyBig = c - r * 0.1f
            dial.drawPuffyText(canvas, size, text, x0 + wBig / 2f, cyBig, SW_S, wS, if (Chrono.swRunning) 0.5f + 0.5f * cos((swMs % 1000) / 1000f * 2f * PI.toFloat()) else 1f)
            dial.drawPuffyText(canvas, size, tenths, x0 + wBig + gapPx + wSmall / 2f, cyBig + (hBig - hSmall) / 2f, SW_TENTHS_S, wS, orange = true)
            Chrono.laps.lastOrNull()?.let { lap ->
                val prev = if (Chrono.laps.size > 1) Chrono.laps[Chrono.laps.size - 2] else 0L
                val sec = (lap - prev) / 1000L
                dial.drawPuffyText(canvas, size, "${sec / 60}:" + (sec % 60).toString().padStart(2, '0'), c, c - r * 0.43f, 0.3f, wS * 0.8f, orange = true)
            }
            dial.drawButton(canvas, size, c - r * BTN_SIDE_X, c + r * BTN_Y, r * BTN_SMALL, false,
                if (Chrono.swRunning) ClockDial.ICON_LAP else ClockDial.ICON_RESET, wS, if (pressed == 10) press else 0f)
            dial.drawButton(canvas, size, c + r * BTN_SIDE_X, c + r * BTN_Y, r * BTN_BIG, true,
                if (Chrono.swRunning) ClockDial.ICON_PAUSE else ClockDial.ICON_PLAY, wS, if (pressed == 11) press else 0f)
        }

        slide(TIMER) {
            val left = Chrono.timerLeftMs(now)
            val frac = left / Chrono.timerTotalMs().toFloat()
            val pulse = if (ringing) (0.5f + 0.5f * sin((now - Chrono.finishedAt) / 160f)) else 0f
            dial.drawRing(canvas, size, if (ringing) 1f else frac, wT, pulse)
            val secs = if (ringing) 0L else (left + 999) / 1000
            val text = "${secs / 60}:" + (secs % 60).toString().padStart(2, '0')
            val bounce = if (ringing) -abs(sin((now - Chrono.finishedAt) / 140f)) * r * 0.05f else 0f
            dial.drawPuffyText(canvas, size, text, c, c - r * 0.14f + bounce, 0.8f, wT, 1f, orange = Chrono.editing || ringing)
            val idle = !Chrono.timerRunning && Chrono.timerLeftMs(now) == Chrono.timerTotalMs() && !ringing
            if (idle) {
                Chrono.presets.forEachIndexed { i, mins ->
                    val x = c + (i - 1.5f) * r * CHIP_STEP
                    dial.drawChip(canvas, size, x, c + r * CHIP_Y, r * CHIP_R, mins.toString(), mins == Chrono.timerMinutes, wT)
                }
            } else if (ringing) {
                // done: one big centred button, any tap dismisses
                dial.drawButton(canvas, size, c, c + r * BTN_Y, r * BTN_BIG, true, ClockDial.ICON_RESET, wT)
            } else {
                dial.drawButton(canvas, size, c - r * BTN_SIDE_X, c + r * BTN_Y, r * BTN_SMALL, false, ClockDial.ICON_RESET, wT, if (pressed == 20) press else 0f)
            }
            if (!ringing) {
                val x = if (idle) c else c + r * BTN_SIDE_X
                dial.drawButton(canvas, size, x, c + r * BTN_Y, r * BTN_BIG, true,
                    if (Chrono.timerRunning) ClockDial.ICON_PAUSE else ClockDial.ICON_PLAY, wT, if (pressed == 21) press else 0f)
            }
        }
    }

    /**
     * A tap at screen pixel (x, y) on a `size` canvas. Returns true when it hit a control.
     */
    fun tap(x: Float, y: Float, size: Float, context: Context): Boolean {
        val r = size / 2f
        val c = size / 2f
        fun hit(cx: Float, cy: Float, rad: Float) = hypot(x - cx, y - cy) <= rad * 1.35f
        when (mode) {
            STOPWATCH -> {
                if (hit(c - r * BTN_SIDE_X, c + r * BTN_Y, r * BTN_SMALL)) { Chrono.stopwatchLapOrReset(); pressed = 10; press = 1f; return true }
                if (hit(c + r * BTN_SIDE_X, c + r * BTN_Y, r * BTN_BIG) || hit(c, c - r * 0.1f, r * 0.3f)) { Chrono.stopwatchToggle(); pressed = 11; press = 1f; return true }
            }
            TIMER -> {
                if (Chrono.finishedAt != 0L) { Chrono.dismiss(); Chrono.resetTimer(context); return true }
                val now = Chrono.clock()
                val idle = !Chrono.timerRunning && Chrono.timerLeftMs(now) == Chrono.timerTotalMs()
                if (idle) {
                    Chrono.presets.forEachIndexed { i, mins ->
                        if (hit(c + (i - 1.5f) * r * CHIP_STEP, c + r * CHIP_Y, r * CHIP_R)) { Chrono.setMinutes(context, mins); return true }
                    }
                    if (hit(c, c + r * BTN_Y, r * BTN_BIG)) { Chrono.timerToggle(context); pressed = 21; press = 1f; return true }
                    if (hit(c, c - r * 0.14f, r * 0.3f)) { Chrono.editing = !Chrono.editing; return true }
                } else {
                    if (hit(c - r * BTN_SIDE_X, c + r * BTN_Y, r * BTN_SMALL)) { Chrono.resetTimer(context); pressed = 20; press = 1f; return true }
                    if (hit(c + r * BTN_SIDE_X, c + r * BTN_Y, r * BTN_BIG) || hit(c, c - r * 0.14f, r * 0.3f)) { Chrono.timerToggle(context); pressed = 21; press = 1f; return true }
                }
            }
        }
        return false
    }

    /** Low-power ambient clock. Drift is in layout units (60 across). */
    fun drawAmbient(canvas: Canvas, size: Float, hour: Int, minute: Int, driftX: Float, driftY: Float) {
        dial.drawAmbient(canvas, size, hour, minute, driftX, driftY)
    }

    companion object {
        private const val SW_S = 0.8f
        private const val SW_TENTHS_S = 0.36f
        const val ANALOG = 0
        const val DIGITAL = 1
        const val STOPWATCH = 2
        const val TIMER = 3

        private const val BTN_Y = 0.47f
        private const val BTN_SIDE_X = 0.27f
        private const val BTN_BIG = 0.16f
        private const val BTN_SMALL = 0.11f
        private const val CHIP_Y = 0.2f
        private const val CHIP_R = 0.095f
        private const val CHIP_STEP = 0.25f

        fun isNight(hour: Float) = hour >= 21.5f || hour < 6.5f

        /** Burn-in drift for a given minute, in layout units. */
        fun drift(minuteOfEpoch: Long): Pair<Float, Float> =
            (sin(minuteOfEpoch * 0.7) * 1.6).toFloat() to (cos(minuteOfEpoch * 1.3) * 1.6).toFloat()
    }
}
