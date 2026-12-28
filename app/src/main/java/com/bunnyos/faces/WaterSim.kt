package com.bunnyos.faces

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The water of the Water clock: a real, small simulation, stepped in fixed steps of [DT].
 *
 * The glass is seen from the front and cut into [N] columns. Each column has a height, and between two columns the
 * water flows at some rate: the linear shallow-water equations on a staggered grid. Water is pushed from a high column
 * to a low one, and along the glass by whatever pulls sideways; no water passes the two walls, so a wave that reaches
 * one turns round and runs back, and the amount of water never changes. Friction takes a little of the flow away all
 * the time, so everything comes to rest.
 *
 * The accelerometer says where down is: leaning the watch sideways gives the surface a slope to settle on, and rolling
 * the wrist moves the level it settles at, on a spring of its own. A shake is just these pulls changing fast. The
 * gyroscope feels a turn before gravity has moved, and pushes the water the way it would be left behind. Where the
 * surface leaps fast enough, or the watch is jolted, drops fly off, fall under the same pull and make a ring where they
 * land.
 *
 * The digits of the time stand in the glass as solid things: [stand] cuts their shapes into cells as wide as a column,
 * and a cell of digit is a wall. A column whose waterline is inside a digit is shut: its water does not move, and none
 * comes in or goes out. The water on its two sides still feels each other, the way water does round a post: it gets past
 * slowly, as through a narrow gap, so a wave that meets a digit is mostly thrown back, heaps up against it, and drains
 * round to the other side. What hits a digit's side hard splashes off it, and a drop that flies into a digit bounces off.
 * When the water outside stands over a digit's top it runs in over it; when it falls under its foot the digit is clear.
 *
 * Lengths are in the units of the watch face, 450 across; x runs right and y runs down, as on the screen.
 */
internal class WaterSim {
    /** How far each column stands over the level, upwards. */
    val height = FloatArray(N)
    /** The water behind: the same surface a moment later, which is what gives the glass its depth. */
    val behind = FloatArray(N)
    private val flow = FloatArray(N + 1)
    private val rise = FloatArray(N)
    private val quiet = FloatArray(N)
    private val solid = BooleanArray(N * ROWS)
    private var resting = 0f
    /** The columns whose waterline is inside a digit, and where the water outside each of them stands. */
    val shut = BooleanArray(N)
    private val outside = FloatArray(N)
    private val last = FloatArray(N + 1)

    /** How far under its resting place the whole level is, and how fast it is going there. */
    var level = 0f; private set
    private var levelSpeed = 0f

    val drops = Array(DROPS) { Drop() }
    /** Seconds simulated so far. */
    var time = 0.0; private set

    private var slope = 0f
    private var levelWish = 0f
    private var pullX = 0f
    private var pullY = PULL * HELD_Y / GRAVITY
    private var jolt = 0f
    private var turnX = 0f
    private var turnY = 0f
    private var turnZ = 0f
    private var seed = 0x2545F491
    private var sprayed = -1.0

    /**
     * A hand of the clock reaching into the water from the middle of the face: its [angle] in degrees clockwise from 12
     * and how far it reaches. Where it crosses the surface it is a post in the water: water running past it is held
     * back and heaps against it, it carries water along as it moves (its wake), it bobs a little so rings run away from
     * it, and water rushing past it hard splashes. [crossing] is where it meets the surface, across the face, or NaN.
     */
    class Hand(val length: Float) {
        var angle = 0f
        var crossing = Float.NaN; internal set
        internal var speed = 0f
    }

    /** The hands in the water, and where the surface rests on the face for them; set by the clock. */
    val hands = ArrayList<Hand>()
    var handsResting = 246f

    class Drop {
        var x = 0f; var y = 0f; var vx = 0f; var vy = 0f; var size = 0f; var age = 0f
        var alive = false
    }

    /** A reading of the accelerometer, in m/s²: x to the right of the face, y to 12 o'clock, z out of it. */
    fun feel(x: Float, y: Float, z: Float) {
        val force = sqrt(x * x + y * y + z * z)
        if (force < 1f) return // a sensor that has not spoken yet, not a fall
        // left side down reads +x, and there the water runs: the surface climbs to the left
        slope = (-x / (y.coerceIn(0f, 10f) + 3f)).coerceIn(-MAX_SLOPE, MAX_SLOPE)
        // none on a wrist held up to be read, a little down on a watch stood up, far up when 12 o'clock tips away
        levelWish = ((y - HELD_Y) * (if (y > HELD_Y) 10f else 7f)).coerceIn(-RISE, SINK)
        pullX = -x / GRAVITY * PULL
        pullY = max(y, 3.5f) / GRAVITY * PULL
        jolt = max(jolt, abs(force - GRAVITY))
    }

    /** A reading of the gyroscope, in radians a second about the same three axes. */
    fun turn(x: Float, y: Float, z: Float) { turnX = x; turnY = y; turnZ = z }

    /** Lets [seconds] pass, in whole steps; what is left over waits in [spare] for the next call. */
    fun run(seconds: Float) {
        spare += min(seconds, 0.1f)
        while (spare >= DT) { step(); spare -= DT }
    }
    private var spare = 0f

    /** One step of [DT] seconds. */
    fun step() {
        // the flow between two columns: downhill, along the pull, and the way a turn leaves the water behind
        val push = SPEED * SPEED * slope + TURN * (turnZ - 0.5f * turnY)
        val keep = exp(-FRICTION * DT)
        for (j in 1 until N) {
            last[j] = flow[j]
            flow[j] = (flow[j] + DT * (-SPEED * SPEED * (height[j] - height[j - 1]) / DX + push)) * keep
        }
        val keepRound = keep * ROUND_KEEP
        shutColumns()
        // a little of each flow goes to its neighbours: the smallest ripples die first
        var before = 0f
        for (j in 1 until N) {
            val here = flow[j]
            val after = if (j + 1 < N) flow[j + 1] else 0f
            flow[j] = here + STICKY * (before - 2f * here + after)
            before = here
        }
        roundDigits(push, keepRound)
        for (hand in hands) wade(hand)
        var all = 0f
        for (i in 0 until N) {
            rise[i] = -(flow[i + 1] - flow[i]) / DX
            height[i] = (height[i] + DT * rise[i]).coerceIn(-LIMIT, LIMIT)
            all += height[i]
            behind[i] += (height[i] - behind[i]) * (FOLLOW * DT)
            if (quiet[i] > 0f) quiet[i] -= DT
        }
        // a column held at the limit, in a throw no glass would survive, has lost or made water: it is put right over a second
        val wrong = all / N * min(1f, 3f * DT)
        if (abs(wrong) > 1e-6f) for (i in 0 until N) height[i] -= wrong
        // the level, on its spring; rolling the wrist fast throws it
        levelSpeed += DT * (STIFF * (levelWish - level) - DAMP * levelSpeed) + ROLL * turnX * DT
        level = (level + DT * levelSpeed).coerceIn(-RISE * 1.6f, SINK * 3f)
        spray()
        fall()
        jolt *= exp(-8f * DT)
        time += DT
    }

    /** Where the surface is at column [i], down the face; [resting] is the level's place on a still, held wrist. */
    fun surface(i: Int, resting: Float) = resting + level - smooth(i) - ripple(i, 1f)

    /** A column with a little of its two neighbours: what is drawn has no teeth where a digit holds one column back. */
    private fun smooth(i: Int) = 0.5f * height[i] + 0.25f * (height[max(i - 1, 0)] + height[min(i + 1, N - 1)])
    fun surfaceBehind(i: Int, resting: Float) = resting + level - BEHIND_UP - behind[i] * 1.15f - ripple(N - 1 - i, 1.4f)

    /** The middle of column [i], across the face. */
    fun across(i: Int) = (i + 0.5f) * DX

    /** Still water is never dead flat: a small swell runs along it. It is drawn, not simulated, and moves no water. */
    private fun ripple(i: Int, size: Float): Float {
        val x = across(i)
        return size * (2.2f * sin((x * 0.021f + time * 2.1).toFloat()) + 1.3f * sin((x * 0.047f - time * 3.3).toFloat()))
    }

    /** All that moves: what the water has stored in its slopes, in its flow and in the level's spring. It only falls while nothing new pushes. */
    fun energy(): Double {
        var sum = 0.0
        val middle = (N - 1) / 2f
        for (i in 0 until N) {
            val off = height[i] - slope * (i - middle) * DX
            sum += 0.5 * SPEED * SPEED * off * off * DX
        }
        for (j in 1 until N) sum += 0.5 * flow[j] * flow[j] * DX
        val away = level - levelWish
        return sum + 0.5 * LEVEL_MASS * (STIFF * away * away + levelSpeed * levelSpeed)
    }

    /** The fastest flow between two columns: nothing, when the water has come to rest. */
    fun stir(): Float = flow.maxOf { abs(it) }

    /** The water in the glass over its level; it never changes. */
    fun volume(): Double = height.sumOf { it.toDouble() } * DX

    private fun spray() {
        // a jolt throws a handful from wherever the water stands highest; a leaping crest throws its own
        if (jolt > JOLT && time - sprayed > 0.18) {
            sprayed = time
            repeat(min(5, 2 + (jolt / 3f).toInt())) {
                val i = (chance() * (N - 8)).toInt() + 4
                launch(i, -(180f + 40f * min(jolt, 9f)) * (0.6f + 0.5f * chance()), (chance() - 0.5f) * 220f + pullX * 0.15f)
            }
            jolt = 0f
        }
        for (i in 2 until N - 2) {
            if (rise[i] < LEAP || quiet[i] > 0f || height[i] < height[i - 1] || height[i] < height[i + 1]) continue
            quiet[i] = 0.35f; quiet[i - 1] = 0.35f; quiet[i + 1] = 0.35f
            launch(i, -rise[i] * (0.9f + 0.5f * chance()), (flow[i] + flow[i + 1]) * 0.02f + (chance() - 0.5f) * 120f)
        }
    }

    /**
     * Stands solid things in the glass: [isSolid] says whether a point of the face, in face units, is inside one, and
     * [restingY] is how far down the face the level rests. Asked once for the middle of every cell.
     */
    fun stand(restingY: Float, isSolid: (x: Float, y: Float) -> Boolean) {
        resting = restingY
        for (i in 0 until N) for (r in 0 until ROWS) solid[i * ROWS + r] = isSolid(across(i), (r + 0.5f) * DX)
        shut.fill(false)
    }

    /** Whether column [i] is digit at [y], counted down from the level's resting place. */
    fun solidAt(i: Int, y: Float): Boolean {
        val r = ((resting + y) / DX).toInt()
        return r in 0 until ROWS && solid[i * ROWS + r]
    }

    /** Which columns have their waterline inside a digit, going by the water outside as well as their own. */
    private fun shutColumns() {
        for (i in 0 until N) {
            val outsideY = level - outside[i]
            // a shut column opens when the water outside is clear of the digit; an open one shuts when both are in it
            shut[i] = solidAt(i, outsideY) && (shut[i] || solidAt(i, level - height[i]))
        }
        // the water outside a run of shut columns: from the open column on its left to the one on its right
        var i = 0
        while (i < N) {
            if (!shut[i]) { outside[i] = height[i]; i++; continue }
            var end = i
            while (end + 1 < N && shut[end + 1]) end++
            val left = if (i > 0) height[i - 1] else if (end < N - 1) height[end + 1] else height[i]
            val right = if (end < N - 1) height[end + 1] else left
            for (k in i..end) outside[k] = left + (right - left) * (k - i + 1f) / (end - i + 2f)
            i = end + 1
        }
    }

    /**
     * The flow past each run of shut columns: one flow for the whole run, from the open water on one side to the open
     * water on the other, so nothing is left in the digit. It is pushed by the difference between the two sides, but
     * only as much as the narrow way round lets through.
     */
    private fun roundDigits(push: Float, keep: Float) {
        var i = 0
        while (i < N) {
            if (!shut[i]) { i++; continue }
            var end = i
            while (end + 1 < N && shut[end + 1]) end++
            // the flows of the run are those between columns i - 1 and i up to end and end + 1
            var round = 0f
            if (i > 0 && end < N - 1) {
                // what it was before this step pushed every flow as open water
                for (j in i..end + 1) round += last[j]
                round /= end - i + 2
                round = (round + DT * WAY_ROUND * (-SPEED * SPEED * (height[end + 1] - height[i - 1]) / ((end - i + 2) * DX) + push)) * keep
                splash(i - 1, flow[i - 1] - round, -1f)
                splash(end + 1, round - flow[end + 2], 1f)
            }
            for (j in i..end + 1) flow[j] = round
            i = end + 1
        }
    }

    private fun wade(hand: Hand) {
        val dx = sin(Math.toRadians(hand.angle.toDouble())).toFloat()
        val dy = -kotlin.math.cos(Math.toRadians(hand.angle.toDouble())).toFloat()
        var was: Boolean? = null
        var at = Float.NaN
        var t = HAND_FROM
        while (t <= hand.length) {
            val x = MIDDLE + t * dx
            val y = MIDDLE + t * dy
            val i = (x / DX).toInt()
            if (i in 0 until N) {
                val under = y > handsResting + level - height[i]
                if (was != null && under != was) { at = x; break }
                was = under
            }
            t += DX / 2f
        }
        val j = (at / DX).toInt()
        if (at.isNaN() || j !in 2 until N - 2) { hand.crossing = Float.NaN; hand.speed = 0f; return }
        val entering = hand.crossing.isNaN()
        if (!entering) hand.speed += ((at - hand.crossing) / DT - hand.speed) * min(1f, 20f * DT)
        hand.crossing = at
        // water rushing past the hand, as fast as it goes along the glass, throws a drop off it
        val rush = flow[j] / DEPTH - hand.speed
        if (abs(rush) > HAND_SPLASH && quiet[j] <= 0f) {
            quiet[j] = 0.25f
            launch(j, -abs(rush) * 0.9f, -rush * 0.35f)
        }
        // the hand holds the water by it to its own pace: a still hand is a post, a moving one pulls a wake behind it
        val keep = min(1f, HAND_HOLD * DT)
        for (k in j..j + 1) flow[k] += (DEPTH * hand.speed - flow[k]) * keep
        // it bobs, the same water up by it and down either side, so rings run away from it
        val bob = HAND_BOB * HAND_BOB_W * kotlin.math.cos(HAND_BOB_W * time).toFloat() * DT
        height[j] += bob; height[j - 2] -= bob / 2f; height[j + 2] -= bob / 2f
        if (entering) { height[j] -= HAND_DENT; height[j - 2] += HAND_DENT / 2f; height[j + 2] += HAND_DENT / 2f }
    }

    /** Water running into a digit's side faster than it gets round throws a drop back off it. */
    private fun splash(column: Int, hit: Float, away: Float) {
        if (hit < SPLASH || quiet[column] > 0f) return
        quiet[column] = 0.3f
        launch(column, -hit * 0.011f * (0.8f + 0.5f * chance()), away * (50f + 130f * chance()))
    }

    private fun launch(i: Int, up: Float, sideways: Float) {
        val drop = drops.firstOrNull { !it.alive } ?: return
        drop.alive = true
        drop.x = across(i)
        drop.y = -height[i] - 4f
        drop.vx = sideways
        drop.vy = up.coerceIn(-620f, -120f)
        drop.size = 9f + 11f * chance()
        drop.age = 0f
    }

    private fun fall() {
        for (drop in drops) {
            if (!drop.alive) continue
            drop.vx += pullX * DT
            drop.vy += pullY * DT
            drop.x += drop.vx * DT
            drop.y += drop.vy * DT
            drop.age += DT
            if (drop.x < 0f || drop.x > WIDTH || drop.y < -WIDTH || drop.age > 4f) { drop.alive = false; continue }
            bounce(drop)
            val i = (drop.x / DX).toInt().coerceIn(2, N - 3)
            if (drop.vy > 0f && drop.y > -height[i]) {
                // it lands: a small dent under it and the same water heaped a little way off, which spreads as a ring.
                // The ring is too low to throw drops of its own, and the place is left alone for a moment to be sure.
                // Beside a digit it just lands: no water goes into a shut column.
                drop.alive = false
                if ((i - 2..i + 2).any { shut[it] }) continue
                val dent = drop.size * 0.15f
                height[i] -= dent; height[i - 2] += dent / 2f; height[i + 2] += dent / 2f
                for (k in i - 2..i + 2) quiet[k] = 0.5f
            }
        }
    }

    /** A drop that has flown into a digit is put back where it was and leaves the way a thing bounces. */
    private fun bounce(drop: Drop) {
        val i = (drop.x / DX).toInt().coerceIn(0, N - 1)
        val y = level + drop.y
        if (!solidAt(i, y)) return
        val fromX = drop.x - drop.vx * DT
        val fromY = y - drop.vy * DT
        val before = (fromX / DX).toInt().coerceIn(0, N - 1)
        // which way in was shut: sideways, up and down, or both
        val side = solidAt(i, fromY)
        val upDown = solidAt(before, y)
        drop.x = fromX
        drop.y -= drop.vy * DT
        if (side || !upDown) drop.vx = -drop.vx * BOUNCE
        if (upDown || !side) {
            val landed = drop.vy > 0f
            drop.vy = -drop.vy * BOUNCE
            // it does not stay on top of a digit: off to one side
            if (landed && abs(drop.vx) < 60f) drop.vx = if (drop.vx < 0f || (drop.vx == 0f && chance() < 0.5f)) -70f else 70f
        }
    }

    /** Where drop heights are counted from: they are kept over the level, like the columns. */
    fun dropY(drop: Drop, resting: Float) = resting + level + drop.y

    private fun chance(): Float {
        seed = seed * 1103515245 + 12345
        return (seed ushr 8 and 0xFFFF) / 65536f
    }

    companion object {
        const val N = 96
        const val WIDTH = 450f
        const val DX = WIDTH / N
        /** 240 steps a second: a wave crosses less than half a column in one, so the sum cannot run away. */
        const val DT = 1f / 240f
        const val DROPS = 18
        /** How fast a wave runs, in face units a second: the glass sloshes from side to side and back in a second. */
        const val SPEED = 900f
        private const val FRICTION = 1.5f
        private const val STICKY = 0.02f
        private const val FOLLOW = 7f
        private const val BEHIND_UP = 10f
        private const val MAX_SLOPE = 1.3f
        private const val LIMIT = 420f
        /** How far the level can run up the face and down it: over the top of the digits, and clear of their feet. */
        private const val RISE = 105f
        private const val SINK = 36f
        /** The level's spring swings once in 0.9 s and loses most of a swing each time. */
        private const val STIFF = 49f
        private const val DAMP = 3.6f
        private const val LEVEL_MASS = WIDTH * SPEED * SPEED / STIFF * 0.02f
        private const val TURN = 260_000f
        private const val ROLL = 900f
        private const val GRAVITY = 9.8f
        private const val HELD_Y = 6f
        /** What pulls a drop back, in face units a second squared, on a watch stood upright. */
        private const val PULL = 1500f
        private const val JOLT = 4f
        private const val LEAP = 330f
        /** The cells of the digits are square, as wide as a column, from the top of the face to its foot. */
        const val ROWS = N
        /** The way round a digit is a fifth as easy as open water, and loses its flow faster. */
        private const val WAY_ROUND = 0.2f
        private val ROUND_KEEP = exp(-3f * DT)
        private const val SPLASH = 12_000f
        private const val BOUNCE = 0.4f
        private const val MIDDLE = WIDTH / 2f
        /** A hand starts this far out, past the cap it turns on. */
        private const val HAND_FROM = 14f
        /** How deep the water counts as, for what a hand carries: flow is depth times speed. */
        private const val DEPTH = 60f
        /** How quickly a hand brings the water by it to its own pace, a second. */
        private const val HAND_HOLD = 14f
        /** How high it bobs, in face units, and how fast. */
        private const val HAND_BOB = 1.6f
        private const val HAND_BOB_W = 2f * Math.PI.toFloat() * 1.6f
        private const val HAND_DENT = 6f
        /** Water passing a hand faster than this, in face units a second, splashes. */
        private const val HAND_SPLASH = 260f
    }
}
