package com.bunnyos.face

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/** Critically or under-damped spring stepped with small fixed substeps. */
internal class Springs(n: Int) {
    val x = FloatArray(n)
    val v = FloatArray(n)
    val target = FloatArray(n)
    val k = FloatArray(n) { 260f }
    val zeta = FloatArray(n) { 0.55f }

    fun set(i: Int, value: Float) { x[i] = value; v[i] = 0f; target[i] = value }

    fun step(dt: Float) {
        var remaining = dt
        while (remaining > 0f) {
            val h = min(remaining, 1f / 240f)
            for (i in x.indices) {
                val c = 2f * zeta[i] * kotlin.math.sqrt(k[i])
                val a = k[i] * (target[i] - x[i]) - c * v[i]
                v[i] += a * h
                x[i] += v[i] * h
            }
            remaining -= h
        }
    }
}

/**
 * The creature's behaviour: expression springs, gaze, blinks, breathing, squash and stretch,
 * idle life, reactions to touch and crown, and the day cycle. Pure Kotlin, no Android types,
 * so the same brain drives the app, the watch face and the offline reel renderer.
 */
class FaceBrain(seed: Long = System.nanoTime()) {
    private val rnd = Random(seed)

    // ---- expression params
    private val face = Springs(P.COUNT).also { s ->
        for (i in 0 until P.COUNT) {
            s.set(i, P.DEFAULTS[i])
            if (P.isAlpha(i)) { s.k[i] = 170f; s.zeta[i] = 1f } else { s.k[i] = 240f; s.zeta[i] = 0.52f }
        }
        s.k[P.LOOK_X] = 120f; s.zeta[P.LOOK_X] = 0.8f
        s.k[P.LOOK_Y] = 120f; s.zeta[P.LOOK_Y] = 0.8f
        s.k[P.TILT] = 90f; s.zeta[P.TILT] = 0.45f
    }
    val params: FloatArray get() = face.x

    // ---- body: 0 gazeX 1 gazeY 2 scaleX 3 scaleY 4 offsetY 5 (unused) 6 clock 7 offsetX
    private val body = Springs(8).also { s ->
        s.k[0] = 700f; s.zeta[0] = 0.78f
        s.k[1] = 700f; s.zeta[1] = 0.78f
        s.set(2, 1f); s.k[2] = 380f; s.zeta[2] = 0.32f
        s.set(3, 1f); s.k[3] = 380f; s.zeta[3] = 0.32f
        s.k[4] = 300f; s.zeta[4] = 0.35f
        s.k[5] = 40f; s.zeta[5] = 0.95f
        s.k[6] = 70f; s.zeta[6] = 0.82f
        s.k[7] = 300f; s.zeta[7] = 0.4f
    }
    val gazeX get() = body.x[0]
    val gazeY get() = body.x[1]
    val scaleX get() = body.x[2]
    val scaleY get() = body.x[3]
    val offsetY get() = body.x[4]
    val offsetX get() = body.x[7]

    var time = 0f; private set
    var blink = 0f; private set
    var expression = Expression.NEUTRAL; private set
    var autonomous = true
    /** Puppet mode: no blinks, saccades or idle life; the face holds exactly what it is shown. */
    var puppet = false
    var watchFaceMode = false
    /** Local hour as a fraction (e.g. 21.5). Supplied by the host every frame. */
    var hour = 12f

    // firefly (a little surprise the creature chases)
    var fireflyAlpha = 0f; private set
    var fireflyX = 0f; private set
    var fireflyY = 0f; private set
    private var fireflyT = -1f
    private var fireflyDir = 1f

    // timers
    private var holdUntil = 0f
    private var nextBlinkAt = 1.2f
    private var blinkStart = -1f
    private var doubleBlinkPending = false
    private var nextSaccadeAt = 0.6f
    private var nextMicroAt = 0.3f
    private var nextIdleAt = 7f
    private var lastInteraction = 0f
    private var saccadeX = 0f
    private var saccadeY = 0f
    private var touchActive = false
    private var touchX = 0f
    private var touchY = 0f
    private var touchReleasedAt = -10f
    private var listening = false
    private val tapTimes = ArrayDeque<Float>()
    private val crownSteps = ArrayDeque<Float>()
    private var wheelIndex = 0
    private var pendingRight: FloatArray? = null
    private var pendingRightAt = 0f
    private var followUp: (() -> Unit)? = null
    private var followUpAt = 0f
    private var laughBounceUntil = 0f
    private var dizzyUntil = 0f
    private var lastMinute = -1

    // something on screen worth watching (the second hand), refreshed by the host every frame
    private var attnX = 0f
    private var attnY = 0f
    private var attnUntil = -1f

    /** Look at a screen-normalised point for the next moment (call every frame to keep looking). */
    fun attend(nx: Float, ny: Float) {
        attnX = nx; attnY = ny; attnUntil = time + 0.15f
    }


    // ------------------------------------------------------------------ expressions

    /** Show an expression; hold = seconds before drifting back to the mood of the hour (0 = stay). */
    fun show(e: Expression, hold: Float = 0f, anticipation: Boolean = true) {
        showTargets(e.targets, hold, anticipation)
        expression = e
    }

    fun snap(e: Expression) {
        expression = e
        for (i in 0 until P.COUNT) face.set(i, e.targets[i])
        holdUntil = 0f
    }

    private fun showTargets(t: FloatArray, hold: Float, anticipation: Boolean) {
        // Left side and shared params move now; right-side params follow 45 ms later.
        val right = intArrayOf(P.W_R, P.H_R, P.LID_R, P.ARCH_R, P.BROW_Y_R)
        for (i in 0 until P.COUNT) if (i !in right) face.target[i] = t[i]
        pendingRight = t.copyOf()
        pendingRightAt = time + 0.045f
        holdUntil = if (hold > 0f) time + hold else 0f
        if (anticipation) {
            anticipate(1f)
            if (rnd.nextFloat() < 0.7f) blinkNow()
        }
    }

    private fun anticipate(strength: Float) {
        body.v[3] -= 2.6f * strength
        body.v[2] += 1.2f * strength
        body.v[4] += 9f * strength
    }

    fun blinkNow() {
        if (blinkStart < 0f) blinkStart = time
    }

    /** The mood the creature returns to when nothing is happening, from the time of day. */
    fun restingExpression(): Expression = when {
        hour >= 21.5f || hour < 6.5f -> Expression.SLEEPY
        else -> Expression.NEUTRAL
    }

    // ------------------------------------------------------------------ input

    /** Finger position in screen-normalised coords (-1..1). */
    fun touch(nx: Float, ny: Float) {
        touchActive = true
        touchX = nx; touchY = ny
        lastInteraction = time
        if (expression == Expression.SLEEPY) show(Expression.SURPRISED, 1.2f)
    }

    fun release() {
        touchActive = false
        touchReleasedAt = time
    }

    // where gravity pulls the eyes, from the accelerometer (screen-normalised, 0 when off)
    private var tiltX = 0f
    private var tiltY = 0f

    /** The accelerometer's pull on the eyes this frame; see [TiltEyes]. */
    fun tilt(x: Float, y: Float) { tiltX = x; tiltY = y }

    /** A sudden knock: a quick startled blink and a little squash. */
    fun jolt() {
        if (puppet) return
        blinkNow()
        anticipate(0.5f)
    }

    /** A proper shake: startled, then back to the mood of the hour. */
    fun shake() {
        if (puppet) return
        lastInteraction = time
        show(Expression.SURPRISED, 1.2f)
    }

    /** A tap at screen-normalised (nx, ny); eyeHit = -1 left eye, 1 right eye, 0 neither. */
    fun tap(eyeHit: Int) {
        lastInteraction = time
        tapTimes.addLast(time)
        while (tapTimes.isNotEmpty() && time - tapTimes.first() > 2.4f) tapTimes.removeFirst()
        if (tapTimes.size >= 5) {
            tapTimes.clear()
            makeDizzy()
            return
        }
        if (expression == Expression.SLEEPY || restingExpression() == Expression.SLEEPY && expression == Expression.NEUTRAL) {
            show(Expression.SURPRISED, 0.9f)
            then(0.9f) { show(Expression.SHY, 2.2f) }
            return
        }
        if (eyeHit != 0) {
            // Poked in the eye: that eye squeezes shut, the other goes wide, then a giggle.
            val t = Expression.SURPRISED.targets.copyOf()
            t[P.EXCLAIM] = 0f
            if (eyeHit < 0) { t[P.ARCH_L] = 1f; t[P.H_L] = 1f } else { t[P.ARCH_R] = 1f; t[P.H_R] = 1f }
            t[P.MOUTH_O] = 0.7f; t[P.TILT] = 0.1f * eyeHit
            showTargets(t, 0.9f, true)
            expression = Expression.SURPRISED
            body.v[7] -= 14f * eyeHit
            then(0.75f) { show(Expression.LAUGH, 1.3f); laughBounceUntil = time + 1.0f }
            return
        }
        val pick = when (rnd.nextInt(4)) {
            0 -> Expression.LAUGH
            1 -> Expression.HAPPY
            2 -> Expression.EXCITED
            else -> Expression.WINK
        }
        show(pick, 1.6f)
        if (pick == Expression.LAUGH || pick == Expression.EXCITED) laughBounceUntil = time + 1.1f
    }

    fun doubleTap() {
        lastInteraction = time
        show(Expression.LOVE, 3.2f)
        laughBounceUntil = time + 0.5f
    }

    fun longPressStart() {
        lastInteraction = time
        listening = true
        show(Expression.LISTENING, 0f)
    }

    fun longPressEnd() {
        if (!listening) return
        listening = false
        lastInteraction = time
        show(Expression.THINKING, 1.5f)
        then(1.5f) { show(Expression.HAPPY, 1.8f); nod() }
    }

    /**
     * Crown or vertical swipe on the face: one step through the expression wheel.
     * Spinning the crown fast makes the creature dizzy.
     */
    fun stepExpression(dir: Int) {
        lastInteraction = time
        crownSteps.addLast(time)
        while (crownSteps.isNotEmpty() && time - crownSteps.first() > 1.2f) crownSteps.removeFirst()
        if (crownSteps.size >= 8) {
            crownSteps.clear()
            makeDizzy()
            return
        }
        // walk from the last mood she picked, not from whatever the creature drifted into
        val wheel = Expression.wheel
        wheelIndex = ((wheelIndex + dir) % wheel.size + wheel.size) % wheel.size
        show(wheel[wheelIndex], 5f)
        body.v[0] += 5f * dir
    }

    private fun makeDizzy() {
        show(Expression.DIZZY, 2.6f)
        dizzyUntil = time + 2.6f
        then(2.6f) { show(Expression.SHY, 1.6f) }
    }

    private fun nod() { body.v[4] += 26f }

    private fun then(delay: Float, action: () -> Unit) {
        followUp = action
        followUpAt = time + delay
    }

    /** A new minute on the watch face: blink, glance down at the numerals, a little hop. */
    fun minuteTick() {
        blinkNow()
        doubleBlinkPending = rnd.nextFloat() < 0.4f
        saccadeX = 0f; saccadeY = 1f
        nextSaccadeAt = time + 1.4f
        body.v[4] -= 10f
    }

    // ------------------------------------------------------------------ simulation

    fun update(dt: Float, minuteOfDay: Int = -1) {
        time += dt
        pendingRight?.let { t ->
            if (time >= pendingRightAt) {
                face.target[P.W_R] = t[P.W_R]; face.target[P.H_R] = t[P.H_R]; face.target[P.LID_R] = t[P.LID_R]
                face.target[P.ARCH_R] = t[P.ARCH_R]; face.target[P.BROW_Y_R] = t[P.BROW_Y_R]
                pendingRight = null
            }
        }
        followUp?.let { if (time >= followUpAt) { followUp = null; it() } }

        if (watchFaceMode && minuteOfDay >= 0) {
            if (lastMinute >= 0 && minuteOfDay != lastMinute) minuteTick()
            lastMinute = minuteOfDay
        }

        // return from held expressions to the mood of the hour
        if (holdUntil > 0f && time > holdUntil && followUp == null && !listening) {
            holdUntil = 0f
            show(restingExpression(), 0f)
        }
        if (autonomous && holdUntil == 0f && !listening && followUp == null && expression != restingExpression() &&
            (expression == Expression.NEUTRAL || expression == Expression.SLEEPY)
        ) {
            show(restingExpression(), 0f)
        }

        if (autonomous && !puppet) idle()
        blinks()
        gaze()
        breathe()
        firefly(dt)

        face.step(dt)
        body.step(dt)
    }

    private fun idle() {
        if (time < nextIdleAt || listening || followUp != null || holdUntil > 0f || touchActive) return
        val quiet = time - lastInteraction
        nextIdleAt = time + 7f + rnd.nextFloat() * 8f
        if (restingExpression() == Expression.SLEEPY) {
            // Night: mostly asleep; now and then a stretch or a peek.
            when (rnd.nextInt(5)) {
                0 -> { show(Expression.CURIOUS, 1.6f, false); then(1.6f) { show(Expression.SLEEPY) } }
                1 -> { saccadeX = rnd.nextFloat() * 1.2f - 0.6f }
                else -> Unit
            }
            return
        }
        val morning = hour in 6.5f..10f
        val roll = rnd.nextFloat()
        when {
            roll < 0.14f && fireflyT < 0f -> startFirefly()
            roll < (if (morning) 0.36f else 0.24f) -> show(Expression.COFFEE, 6f)
            roll < 0.4f && quiet > 20f -> show(Expression.BORED, 5f)
            roll < 0.5f -> show(Expression.CURIOUS, 2.4f)
            roll < 0.6f -> { show(Expression.HAPPY, 2.0f) }
            roll < 0.66f -> { show(Expression.SLEEPY, 1.4f); then(1.4f) { show(Expression.HAPPY, 1.4f) } } // a yawn
            roll < 0.72f -> show(Expression.THINKING, 2.4f)
            roll < 0.76f -> show(Expression.WINK, 1.2f)
            else -> {
                // a look-around
                saccadeX = if (rnd.nextBoolean()) -0.8f else 0.8f
                saccadeY = rnd.nextFloat() * 0.6f - 0.3f
                nextSaccadeAt = time + 0.9f
            }
        }
    }

    private fun blinks() {
        if (puppet) { blink = 0f; blinkStart = -1f; return }
        val sleepyNow = expression == Expression.SLEEPY
        if (blinkStart < 0f && time >= nextBlinkAt) {
            blinkStart = time
            doubleBlinkPending = rnd.nextFloat() < 0.18f
        }
        if (blinkStart >= 0f) {
            val closeT = if (sleepyNow) 0.14f else 0.06f
            val holdT = if (sleepyNow) 0.12f else 0.025f
            val openT = if (sleepyNow) 0.3f else 0.12f
            val e = time - blinkStart
            blink = when {
                e < closeT -> easeIn(e / closeT)
                e < closeT + holdT -> 1f
                e < closeT + holdT + openT -> 1f - easeOut((e - closeT - holdT) / openT)
                else -> {
                    blinkStart = -1f
                    if (doubleBlinkPending) {
                        doubleBlinkPending = false
                        nextBlinkAt = time + 0.09f
                    } else {
                        nextBlinkAt = time + (if (sleepyNow) 4f else 2.2f) + rnd.nextFloat() * 4f
                    }
                    0f
                }
            }
        } else blink = 0f
    }

    private fun gaze() {
        var tx: Float
        var ty: Float
        if (puppet) {
            tx = 0f; ty = 0f
        } else if (touchActive || time - touchReleasedAt < 0.5f) {
            tx = (touchX * 1.25f).coerceIn(-1f, 1f)
            ty = (touchY * 1.25f).coerceIn(-1f, 1f)
        } else if (time < attnUntil) {
            tx = attnX.coerceIn(-1f, 1f)
            ty = attnY.coerceIn(-1f, 1f)
        } else if (fireflyAlpha > 0.05f) {
            tx = (fireflyX / 22f).coerceIn(-1f, 1f)
            ty = (fireflyY / 22f).coerceIn(-1f, 1f)
        } else {
            if (time >= nextSaccadeAt) {
                val calm = expression == Expression.SLEEPY || expression == Expression.BORED
                if (rnd.nextFloat() < 0.45f) { saccadeX = 0f; saccadeY = 0f } else {
                    saccadeX = (rnd.nextFloat() * 2f - 1f) * 0.65f
                    saccadeY = (rnd.nextFloat() * 2f - 1f) * 0.4f
                }
                if (watchFaceMode && rnd.nextFloat() < 0.3f) { saccadeX = 0f; saccadeY = 1f }
                nextSaccadeAt = time + (if (calm) 2.5f else 0.8f) + rnd.nextFloat() * 2.2f
            }
            tx = saccadeX
            ty = saccadeY
            if (time >= nextMicroAt) {
                nextMicroAt = time + 0.25f + rnd.nextFloat() * 0.5f
                body.v[0] += (rnd.nextFloat() - 0.5f) * 0.5f
                body.v[1] += (rnd.nextFloat() - 0.5f) * 0.4f
            }
        }
        // gravity: a tilt pulls the eyes its way and mostly overrides idle glances; a finger wins
        if (!puppet && !touchActive && time - touchReleasedAt >= 0.5f) {
            val m = min(1f, kotlin.math.hypot(tiltX, tiltY))
            tx = tx * (1f - 0.8f * m) + tiltX
            ty = ty * (1f - 0.8f * m) + tiltY
        }
        if (time < dizzyUntil) {
            tx = sin(time * 9f) * 0.5f
            ty = cos(time * 9f) * 0.3f
        }
        body.target[0] = (tx + face.x[P.LOOK_X]).coerceIn(-1.2f, 1.2f)
        body.target[1] = (ty + face.x[P.LOOK_Y]).coerceIn(-1.2f, 1.2f)
    }

    private fun breathe() {
        val sleepy = expression == Expression.SLEEPY
        val period = if (sleepy) 5.2f else 3.8f
        val amp = if (sleepy) 0.022f else 0.009f
        val b = sin(time * 2f * PI.toFloat() / period)
        body.target[3] = 1f + amp * b
        body.target[2] = 1f - amp * 0.5f * b
        var oy = if (sleepy) 0.6f * b else 0f
        if (time < laughBounceUntil) oy += -abs(sin(time * 15f)) * 1.3f
        body.target[4] = oy
        body.target[7] = if (time < dizzyUntil) sin(time * 6f) * 1.2f else 0f
    }

    private fun startFirefly() {
        fireflyT = 0f
        fireflyDir = if (rnd.nextBoolean()) 1f else -1f
        show(Expression.CURIOUS, 0f, false)
    }

    private fun firefly(dt: Float) {
        if (fireflyT < 0f) { fireflyAlpha = 0f; return }
        fireflyT += dt
        val dur = 7f
        val u = fireflyT / dur
        fireflyX = fireflyDir * (-32f + 64f * u) + sin(fireflyT * 2.3f) * 4f
        fireflyY = -12f + sin(fireflyT * 1.7f) * 7f + cos(fireflyT * 3.1f) * 2f
        fireflyAlpha = (0.55f + 0.45f * sin(fireflyT * 7f)) * min(1f, min(fireflyT * 2f, (dur - fireflyT) * 2f)).coerceAtLeast(0f)
        if (u > 0.55f && expression == Expression.CURIOUS) show(Expression.EXCITED, 0f, false)
        if (fireflyT >= dur) {
            fireflyT = -1f
            fireflyAlpha = 0f
            show(Expression.HAPPY, 1.6f)
        }
    }

    /** Hit-test helper shared by hosts: which eye (if any) sits under a screen-normalised point. */
    fun eyeAt(nx: Float, ny: Float, layout: FaceLayout): Int {
        val ux = nx * 30f
        val uy = ny * 30f
        for (side in intArrayOf(-1, 1)) {
            val ex = side * layout.sep
            if (hypot(ux - ex, uy - layout.eyeY) < max(layout.w, layout.h) * 1.25f) return side
        }
        return 0
    }

    private fun easeIn(t: Float) = t * t
    private fun easeOut(t: Float) = 1f - (1f - t) * (1f - t)

    companion object {
        fun smooth(a: Float, b: Float, rate: Float, dt: Float) = b + (a - b) * exp(-rate * dt)
    }
}
