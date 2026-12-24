package com.bunnyos.friends

import com.bunnyos.friends.face.BlinkScheduler
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/** A damped spring that can be stepped by any frame time without blowing up. */
internal class Spring(freqHz: Float, zeta: Float) {
    private val k = (2f * PI.toFloat() * freqHz).let { it * it }
    private val c = 2f * zeta * 2f * PI.toFloat() * freqHz
    var x = 0f
    var v = 0f

    fun step(target: Float, dt: Float) {
        var rest = dt.coerceIn(0f, .1f)
        while (rest > 0f) {
            val h = min(rest, 1f / 240f)
            v += (k * (target - x) - c * v) * h
            x += v * h
            rest -= h
        }
    }

    fun reset() { x = 0f; v = 0f }
}

/** What the friend can do besides breathe. */
internal enum class Reaction(val seconds: Float) {
    TILT_HEAD(1.1f), BOUNCE(.8f), WAVE(1.5f), BLINK(.9f), EAR_WIGGLE(1.0f), JUMP(1.05f),
    HUG(.9f), GIGGLE(1.2f), DIZZY(2.8f), STARTLE(.9f), SWAY(1.6f), SHRUG(1.1f), LEAP(.95f),
}

internal enum class Zone { HEAD, BODY }

/** How busy the friend is, so the page can draw as rarely as it can get away with. */
internal enum class Mood { BUSY, IDLE, ASLEEP }

internal object Reactions {
    val headTaps = listOf(Reaction.TILT_HEAD, Reaction.BLINK, Reaction.EAR_WIGGLE, Reaction.WAVE)
    val bodyTaps = listOf(Reaction.BOUNCE, Reaction.WAVE, Reaction.SWAY, Reaction.SHRUG)
    val fidgets = listOf(Reaction.SWAY, Reaction.SHRUG, Reaction.EAR_WIGGLE, Reaction.TILT_HEAD)

    /** Rapid tapping tickles; a sleeper is startled awake; otherwise rotate through the zone's moves. */
    fun forTap(zone: Zone, rapid: Int, asleep: Boolean, last: Reaction?, roll: Int): Reaction {
        if (asleep) return Reaction.STARTLE
        if (rapid >= RAPID_TAPS) return Reaction.GIGGLE
        return pick(if (zone == Zone.HEAD) headTaps else bodyTaps, last, roll)
    }

    fun pick(pool: List<Reaction>, last: Reaction?, roll: Int): Reaction {
        val choices = pool.filter { it != last }
        return choices[roll.mod(choices.size)]
    }

    fun zoneAt(ny: Float) = if (ny < HEAD_BOTTOM) Zone.HEAD else Zone.BODY

    const val RAPID_TAPS = 4
    /** Screen-normalised y (−1 top .. 1 bottom) below which a touch is on the head. */
    const val HEAD_BOTTOM = .2f
}

/**
 * The friend's behaviour as plain numbers: no clock, no Android. Feed it touches, tilt and shakes,
 * step it with [update], and read the pose out with [apply].
 *
 * Springs follow the tilt, so the body leans and the head leads it; the ears and arms are springs
 * kicked by how fast the head and body move, so they lag and flop. On top of that sit breathing,
 * blinking and looking around, an occasional fidget, and one-shot [Reaction]s. With nothing
 * touched or tilted for a while it gets drowsy, then sleeps.
 */
internal class FriendBrain(private val random: Random = Random.Default) {
    // inputs
    private var tiltX = 0f
    private var tiltY = 0f
    private var anchorX = 0f
    private var anchorY = 0f
    private var touching = false
    private var touchX = 0f
    private var touchY = 0f

    // springs: body leans, head leads
    private val bodyRoll = Spring(2.2f, .55f)
    private val bodyPitch = Spring(2.2f, .6f)
    private val headRoll = Spring(3.0f, .42f)
    private val headPitch = Spring(3.0f, .5f)
    private val headYaw = Spring(3.4f, .55f)
    private val earL = Spring(3.8f, .22f)
    private val earR = Spring(3.8f, .22f)
    private val armL = Spring(3.2f, .3f)
    private val armR = Spring(3.2f, .3f)
    private val tail = Spring(3.0f, .25f)
    // the crown's turn: each detent asks for one more whole turn, and the spring carries on from
    // its own angle and speed, so a detent mid-turn never starts the turn over
    private val turn = Spring(TURN_HZ, 1f)
    private var turnTarget = 0f
    private var prevHeadRoll = 0f
    private var prevBodyRoll = 0f

    // clocks
    private var time = 0f
    private var idle = 0f
    private var sinceTap = 99f
    private var taps = 0
    private var breath = 0f
    private val blink = BlinkScheduler(random)
    private var lookIn = 2f
    private var lookX = 0f
    private var lookY = 0f
    private var fidgetIn = 9f

    /** True in the evening and at night, when it dozes off sooner. */
    var night = false

    /** In conversation: stays awake, looks at you and does not fidget. */
    var engaged = false

    var sleep = 0f
        private set
    var reaction: Reaction? = null
        private set
    private var reactionTime = 0f
    private var reactionDir = 1f
    private var held = false
    private var lastReaction: Reaction? = null

    // one-shot offsets, rebuilt each step
    private var oRoll = 0f
    private var oHeadRoll = 0f
    private var oHeadPitch = 0f
    private var oHeadYaw = 0f
    private var oHop = 0f
    private var oSquash = 0f
    private var oClose = 0f
    private var oArmL = 0f
    private var oArmR = 0f
    private var oEarL = 0f
    private var oEarR = 0f
    private var oSpin = 0f
    private var oGazeX = 0f
    private var oGazeY = 0f
    private var oEyeWide = 0f

    // walking: steps heard lately make it bounce along, and it calms when they stop
    private val stepTimes = FloatArray(STEPS_KEPT)
    private var stepCount = 0
    private var walkPhase = 0f
    private var walkHz = WALK_HZ
    private var walkGate = 0f

    /** 0 when still, up to 1 while walking along. */
    var walkAmount = 0f
        private set

    /** Extra eye motion for the face to add: a swirl while dizzy, and how much wider they are. */
    val eyeGazeX get() = oGazeX
    val eyeGazeY get() = oGazeY
    val eyeWide get() = oEyeWide

    /** Vertical lift in model units; the page uses it to shrink the shadow. */
    var hop = 0f
        private set
    var eyeOpen = 1f
        private set
    var mood = Mood.IDLE
        private set

    /** Device tilt as the smoothed screen-plane pull, x right and y down, each −1..1. */
    fun tilt(x: Float, y: Float) {
        tiltX = x.coerceIn(-1f, 1f)
        tiltY = y.coerceIn(-1f, 1f)
        // slow drift does not count, but a real change of pose wakes it
        if (hypot(x - anchorX, y - anchorY) > MOVED) { idle = 0f; anchorX = x; anchorY = y }
    }

    fun touch(nx: Float, ny: Float) {
        touching = true
        touchX = nx.coerceIn(-1f, 1f)
        touchY = ny.coerceIn(-1f, 1f)
        wakeUp()
    }

    fun release() { touching = false }

    /** Where the finger last landed, -1..1 across the page. */
    val touchedX get() = touchX
    val touchedY get() = touchY

    /** The page went away mid-touch: let go of everything held. */
    fun settle() { touching = false; held = false }

    /** A poke, where the finger last landed unless told otherwise. */
    fun tap(nx: Float = touchX, ny: Float = touchY) {
        val asleep = sleep > .6f
        taps = if (sinceTap < RAPID_WINDOW) taps + 1 else 1
        sinceTap = 0f
        play(Reactions.forTap(Reactions.zoneAt(ny), taps, asleep, lastReaction, random.nextInt(1000)), if (nx < 0f) -1f else 1f)
        wakeUp()
    }

    fun doubleTap() {
        play(if (sleep > .6f) Reaction.STARTLE else Reaction.JUMP, if (random.nextBoolean()) 1f else -1f)
        wakeUp()
    }

    fun longPress() {
        if (sleep > .6f) { play(Reaction.STARTLE, 1f); wakeUp(); return }
        held = true
        play(Reaction.HUG, 1f)
        wakeUp()
    }

    fun longPressEnd() { held = false }

    /** One footstep from the step sensor. Ignored in conversation, where the friend stays put. */
    fun step() {
        if (engaged) return
        stepTimes[stepCount % STEPS_KEPT] = time
        stepCount++
        wakeUp()
    }

    /** True while at least [WALK_STEPS] steps landed within the last [WALK_WINDOW] seconds. */
    val walking: Boolean
        get() {
            if (engaged) return false
            var recent = 0
            for (i in 0 until min(stepCount, STEPS_KEPT)) if (time - stepTimes[i] <= WALK_WINDOW) recent++
            return recent >= WALK_STEPS
        }

    fun shake() {
        if (engaged) return
        play(Reaction.DIZZY, if (random.nextBoolean()) 1f else -1f)
        wakeUp()
    }

    /** The watch was lifted quickly: a crouch, a leap with a small arc and a landing bounce. Not while it is busy elsewhere. */
    fun lift() {
        if (engaged || reaction == Reaction.DIZZY || walking || (reaction == Reaction.HUG && held)) return
        play(Reaction.LEAP, 1f)
        wakeUp()
    }

    /** Counts footfalls of the leap, so the page can tick the wrist as it lands. */
    var landings = 0
        private set
    private var landed = false

    /** A small knock: the friend is startled if asleep, otherwise just stays awake. */
    fun jolt() {
        if (engaged) return
        if (sleep > .6f) play(Reaction.STARTLE, 1f)
        wakeUp()
    }

    /** The crown turns the friend around: one whole turn per detent, never more than [TURN_LEAD] turns ahead. */
    fun crown(dir: Int) {
        if (reaction == Reaction.DIZZY) return
        if (sleep > .6f) play(Reaction.STARTLE, 1f)
        else {
            val next = turnTarget + TAU * (if (dir < 0) -1f else 1f)
            if (abs(next - turn.x) <= TAU * TURN_LEAD) turnTarget = next
        }
        wakeUp()
    }

    /** Back on this page after a while away: wake gently if asleep, and count as company. */
    fun arrive() {
        settle()
        if (sleep > .5f) play(Reaction.STARTLE, 1f)
        wakeUp()
    }

    fun wake() {
        wakeUp()
        play(Reaction.STARTLE, 1f)
    }

    private fun wakeUp() { idle = 0f }

    internal fun play(next: Reaction, dir: Float = 1f) {
        // dizzy runs its course; a hug is only interrupted by a stronger move
        if (reaction == Reaction.DIZZY && next != Reaction.DIZZY) return
        reaction = next
        reactionTime = 0f
        reactionDir = dir
        lastReaction = next
    }

    fun update(rawDt: Float) {
        val dt = rawDt.coerceIn(0f, .05f)
        time += dt
        // never drowsy in conversation, yet calm enough to draw at the idle rate
        idle = if (engaged) min(idle + dt, BUSY_AFTER_INPUT) else idle + dt
        sinceTap += dt
        breath += dt * 2f * PI.toFloat() * (.3f - .14f * sleep)

        updateSleep(dt)
        blink.step(dt, 1f + sleep)
        updateLook(dt)
        updateFidget(dt)
        updateReaction(dt)
        updateTurn(dt)
        updateWalk(dt)

        val follow = 1f - sleep * .7f
        val wander = if (engaged) .2f else 1f
        val lx = if (touching) touchX else lookX * wander + tiltX * .5f
        val ly = if (touching) touchY else lookY * wander + tiltY * .3f

        bodyRoll.step(tiltX * LEAN * follow + oRoll + sleepSlump(), dt)
        bodyPitch.step(-tiltY * .09f * follow, dt)
        headRoll.step(tiltX * LEAN * 1.5f * follow + (if (touching) lx * .12f else 0f) + oHeadRoll, dt)
        headPitch.step(-ly * .34f - tiltY * .14f - SLEEP_NOD * sleep + oHeadPitch, dt)
        headYaw.step(lx * .5f + oHeadYaw, dt)

        // loose parts: swing against how fast the part they hang from is turning
        val headSpin = (headRoll.x - prevHeadRoll) / max(dt, 1e-3f)
        val bodySpin = (bodyRoll.x - prevBodyRoll) / max(dt, 1e-3f)
        prevHeadRoll = headRoll.x
        prevBodyRoll = bodyRoll.x
        val droop = .12f * (1f - sleep * .5f)
        // ears stand up, so a positive turn leans them right; arms hang, so it swings them left
        earL.step(-(droop + oEarL) - headSpin * .13f + headYaw.v * .08f, dt)
        earR.step(droop + oEarR - headSpin * .13f - headYaw.v * .08f, dt)
        armL.step(.1f + oArmL + bodySpin * .16f, dt)
        armR.step(-(.1f + oArmR) + bodySpin * .16f, dt)
        tail.step(-bodySpin * .2f, dt)

        hop = max(0f, oHop)
        eyeOpen = ((1f - max(blink.amount, oClose)) * (1f - sleep * .94f)).coerceIn(.06f, 1f)
        mood = when {
            reaction != null || walkAmount > .01f || touching || idle < BUSY_AFTER_INPUT || sinceTap < 1f || springsMoving() -> Mood.BUSY
            sleep > .95f -> Mood.ASLEEP
            else -> Mood.IDLE
        }
    }

    private fun springsMoving(): Boolean {
        val speed = abs(turn.v) + abs(bodyRoll.v) + abs(headRoll.v) + abs(headPitch.v) + abs(headYaw.v) + abs(earL.v) + abs(armR.v)
        return speed > .05f
    }

    private fun turning() = abs(turnTarget - turn.x) > .01f || abs(turn.v) > .05f

    /** Follows the crown's turn; the arms lift and it hops a little with the speed of it. */
    private fun updateTurn(dt: Float) {
        turn.step(turnTarget, dt)
        // facing front again: drop the whole turns so the angle stays small
        if (!turning()) { turn.reset(); turnTarget = 0f }
        val pace = min(1f, abs(turn.v) / TURN_PEAK)
        oSpin += turn.x
        oHop += .12f * pace; oArmL += .6f * pace; oArmR += .6f * pace
    }

    private fun sleepSlump() = sleep * .05f

    private fun updateSleep(dt: Float) {
        val scale = if (night) .5f else 1f
        val drowsy = DROWSY_AFTER * scale
        val asleep = SLEEP_AFTER * scale
        val target = when {
            idle >= asleep -> 1f
            idle > drowsy -> (idle - drowsy) / (asleep - drowsy) * .55f
            else -> 0f
        }
        val rate = if (target < sleep) 6f else 1.4f
        sleep += (target - sleep) * (1f - exp(-dt * rate))
        if (target == 0f && sleep < .002f) sleep = 0f
    }

    private fun updateLook(dt: Float) {
        lookIn -= dt
        if (lookIn <= 0f) {
            lookIn = 1.8f + random.nextFloat() * 4.5f
            // mostly drifts near the middle, now and then a proper glance to the side
            val wide = random.nextInt(4) == 0
            lookX = (random.nextFloat() * 2f - 1f) * (if (wide) .9f else .4f)
            lookY = (random.nextFloat() * 2f - 1f) * .3f - .05f
        }
    }

    private fun updateFidget(dt: Float) {
        if (engaged || sleep > .2f || reaction != null || touching || turning()) { fidgetIn = max(fidgetIn, 3f); return }
        fidgetIn -= dt
        if (fidgetIn <= 0f) {
            fidgetIn = 7f + random.nextFloat() * 8f
            play(Reactions.pick(Reactions.fidgets, lastReaction, random.nextInt(1000)), if (random.nextBoolean()) 1f else -1f)
        }
    }

    private fun updateReaction(dt: Float) {
        oRoll = 0f; oHeadRoll = 0f; oHeadPitch = 0f; oHeadYaw = 0f; oHop = 0f; oSquash = 0f
        oClose = 0f; oArmL = 0f; oArmR = 0f; oEarL = 0f; oEarR = 0f; oSpin = 0f
        oGazeX = 0f; oGazeY = 0f; oEyeWide = 0f
        val r = reaction ?: run { landed = false; return }
        if (r != Reaction.LEAP) landed = false
        reactionTime += dt
        if (r == Reaction.HUG && held) reactionTime = min(reactionTime, HUG_HOLD)
        if (reactionTime >= r.seconds) { reaction = null; return }
        val u = reactionTime / r.seconds
        val t = reactionTime
        val d = reactionDir
        val bell = sin(PI.toFloat() * u)
        val fade = 1f - u
        val tau = 2f * PI.toFloat()
        when (r) {
            Reaction.TILT_HEAD -> {
                oHeadRoll = .45f * bell * d; oHeadYaw = .16f * bell * d; oHeadPitch = -.05f * bell
                oEarL = .2f * bell * d; oEarR = .2f * bell * d
            }
            Reaction.BOUNCE -> {
                oHop = abs(sin(tau * u)) * .3f * (1f - u * .5f)
                oSquash = -.1f * abs(cos(tau * u)).pow(8) * fade
                oArmL = .5f * bell; oArmR = .5f * bell
            }
            Reaction.WAVE -> {
                val raise = min(1f, bell * 2.4f)
                oArmR = (1.55f + .3f * sin(tau * 3.2f * t)) * raise
                oHeadRoll = -.14f * raise * d; oRoll = .04f * raise; oHeadYaw = .1f * raise
            }
            Reaction.BLINK -> {
                oClose = bell.pow(.6f); oHeadRoll = .16f * bell * d; oHeadPitch = .06f * bell
            }
            Reaction.EAR_WIGGLE -> {
                oEarL = .55f * sin(tau * 6f * t) * fade; oEarR = .55f * sin(tau * 6f * t + 2f) * fade
                oHeadRoll = .08f * sin(tau * 3f * t) * fade
            }
            Reaction.JUMP -> {
                val lift = ((u - .14f) / .72f).coerceIn(0f, 1f)
                oHop = .62f * sin(PI.toFloat() * lift)
                oSquash = when {
                    u < .14f -> -.14f * sin(PI.toFloat() * u / .14f)
                    u > .86f -> -.12f * sin(PI.toFloat() * (u - .86f) / .14f)
                    else -> .05f
                }
                oSpin = tau * smooth(lift) * d
                oArmL = 1.1f * bell; oArmR = 1.1f * bell
                oEarL = .3f * bell; oEarR = .3f * bell
            }
            Reaction.LEAP -> {
                // crouch, spring up and over a low arc, land squashed, then a small second bounce
                val lift = ((u - .16f) / .46f).coerceIn(0f, 1f)
                val settle = ((u - .62f) / .38f).coerceIn(0f, 1f)
                oHop = .3f * sin(PI.toFloat() * lift) + .05f * abs(sin(PI.toFloat() * 2f * settle)) * (1f - settle)
                oSquash = when {
                    u < .16f -> -.13f * sin(PI.toFloat() * .5f * u / .16f)
                    u < .22f -> -.13f * (1f - (u - .16f) / .06f) + .06f * ((u - .16f) / .06f)
                    u < .62f -> .06f * (1f - (u - .22f) / .4f)
                    else -> -.11f * sin(PI.toFloat() * min(1f, (u - .62f) / .2f)) * (1f - settle * .5f)
                }
                oArmL = .9f * sin(PI.toFloat() * lift); oArmR = .9f * sin(PI.toFloat() * lift)
                oEarL = .3f * bell; oEarR = .3f * bell
                if (u >= .62f && !landed) { landed = true; landings++ }
            }
            Reaction.HUG -> {
                val env = if (t < HUG_HOLD) t / HUG_HOLD else 1f - (t - HUG_HOLD) / (r.seconds - HUG_HOLD)
                oSquash = -.07f * env + .006f * sin(tau * 5f * t) * env
                oClose = .92f * env; oHeadRoll = .2f * env * d
                oArmL = -.55f * env; oArmR = -.55f * env
                oEarL = .25f * env; oEarR = .25f * env
            }
            Reaction.GIGGLE -> {
                oRoll = .07f * sin(tau * 9f * t) * fade
                oHeadRoll = .1f * sin(tau * 9f * t + 1f) * fade
                oHop = abs(sin(tau * 4.5f * t)) * .07f * fade
                oClose = .7f * bell
                oArmL = .35f * bell; oArmR = .35f * bell
            }
            Reaction.DIZZY -> {
                val env = min(1f, t / .3f) * min(1f, (r.seconds - t) / .8f)
                val w = tau * 1.9f * t
                oHeadRoll = .45f * sin(w) * env; oHeadPitch = .2f * cos(w) * env
                oHeadYaw = .5f * sin(tau * 1.4f * t + 1f) * env
                oRoll = .13f * sin(w + .8f) * env
                oClose = (.25f + .2f * sin(tau * 3f * t)) * env
                oArmL = .4f * sin(w + 2f) * env; oArmR = .4f * sin(w + 4f) * env
                // eyes swirl round and swell, as if the room were turning
                oGazeX = .03f * cos(tau * 2.6f * t) * env; oGazeY = .03f * sin(tau * 2.6f * t) * env
                oEyeWide = (.16f + .1f * sin(tau * 2.6f * t)) * env
            }
            Reaction.STARTLE -> {
                val pop = sin(PI.toFloat() * min(1f, u / .3f))
                oHop = .22f * pop * (if (u < .3f) 1f else 0f)
                oArmL = .8f * bell; oArmR = .8f * bell
                oHeadPitch = .22f * bell; oEarL = .35f * bell; oEarR = .35f * bell
                oClose = if (u > .45f) bell * .5f else 0f
            }
            Reaction.SWAY -> {
                oRoll = .12f * sin(tau * 1.25f * u) * bell
                oHeadRoll = -.08f * sin(tau * 1.25f * u) * bell
                oArmL = -.25f * sin(tau * 1.25f * u) * bell; oArmR = -.25f * sin(tau * 1.25f * u) * bell
            }
            Reaction.SHRUG -> {
                oArmL = .85f * bell; oArmR = .85f * bell; oHop = .04f * bell
                oHeadPitch = .08f * bell; oSquash = .02f * bell
                oEarL = .25f * bell; oEarR = .25f * bell
            }
        }
    }

    private fun updateWalk(dt: Float) {
        val target = if (walking && sleep < .6f && reaction == null) 1f else 0f
        walkAmount += (target - walkAmount) * (1f - exp(-dt * (if (target > walkAmount) 5f else 2.6f)))
        if (target == 0f && walkAmount < .004f) { walkAmount = 0f; walkPhase = 0f }
        // a reaction takes over the body; the walk eases back in after it
        val allow = if (reaction == null) 1f else 0f
        walkGate += (allow - walkGate) * (1f - exp(-dt * 7f))
        if (walkAmount * walkGate <= 0f) return
        // the stride follows the walker's own pace: two steps to a stride
        val pace = (stepRate() / 2f).coerceIn(WALK_HZ_MIN, WALK_HZ_MAX)
        walkHz += (pace - walkHz) * (1f - exp(-dt * 2f))
        walkPhase = (walkPhase + dt * walkHz) % 1f
    }

    /** Steps per second over the recent steps, or a gentle default. */
    private fun stepRate(): Float {
        val n = min(stepCount, STEPS_KEPT)
        if (n < 2) return 2f * WALK_HZ
        var first = Float.MAX_VALUE; var last = -Float.MAX_VALUE
        for (i in 0 until n) { first = min(first, stepTimes[i]); last = max(last, stepTimes[i]) }
        return if (last - first < .1f) 2f * WALK_HZ else (n - 1) / (last - first)
    }

    /** Write the pose. Called every frame, allocates nothing. */
    fun apply(rig: Rig) {
        val breathe = sin(breath)
        val deep = .012f * (1f + sleep * .8f)
        rig[Part.ROOT, Ch.RY] = oSpin
        rig[Part.ROOT, Ch.TY] = -hop
        val squash = oSquash
        rig[Part.ROOT, Ch.SY] = 1f + squash
        rig[Part.ROOT, Ch.SX] = 1f - squash * .5f
        rig[Part.ROOT, Ch.SZ] = 1f - squash * .5f
        rig[Part.BODY, Ch.RZ] = bodyRoll.x
        rig[Part.BODY, Ch.RX] = bodyPitch.x
        rig[Part.BODY, Ch.SY] = 1f + deep * breathe
        rig[Part.BODY, Ch.SX] = 1f - deep * .5f * breathe
        rig[Part.HEAD, Ch.RZ] = headRoll.x - bodyRoll.x * .35f
        rig[Part.HEAD, Ch.RX] = headPitch.x
        rig[Part.HEAD, Ch.RY] = headYaw.x
        rig[Part.HEAD, Ch.TY] = -.006f * breathe
        rig[Part.EAR_L, Ch.RZ] = earL.x
        rig[Part.EAR_R, Ch.RZ] = earR.x
        rig[Part.ARM_L, Ch.RZ] = armL.x
        rig[Part.ARM_R, Ch.RZ] = armR.x
        rig[Part.TAIL, Ch.RZ] = tail.x
        rig[Part.EYE_L, Ch.SY] = eyeOpen
        rig[Part.EYE_R, Ch.SY] = eyeOpen
        Gait.apply(rig, walkPhase, walkAmount * walkGate)
        rig.solve()
    }

    companion object {
        const val LEAN = .26f
        const val SLEEP_NOD = .42f
        const val DROWSY_AFTER = 20f
        const val SLEEP_AFTER = 40f
        const val BUSY_AFTER_INPUT = 1.5f
        const val MOVED = .12f
        const val RAPID_WINDOW = 1.0f
        const val HUG_HOLD = .4f
        const val STEPS_KEPT = 4
        const val WALK_STEPS = 3
        const val WALK_WINDOW = 2.4f
        const val WALK_HZ = 1f
        const val WALK_HZ_MIN = .7f
        const val WALK_HZ_MAX = 1.5f
        const val TURN_HZ = .8f
        /** Detents past this many turns ahead are dropped, so it stops soon after the crown does. */
        const val TURN_LEAD = 1.5f
        /** Top speed of one turn on its own, rad/s. */
        const val TURN_PEAK = 11f
        private const val TAU = 2f * PI.toFloat()

        private fun smooth(x: Float) = x * x * (3f - 2f * x)
    }
}
