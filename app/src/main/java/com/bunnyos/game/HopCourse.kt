package com.bunnyos.game

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.random.Random

/**
 * Everything the Friend meets on the way, in the order the kinds join the run. A kind joins once
 * the run has [from] hearts. A [solid] one stands on the grass; the others are something to land in.
 */
internal enum class HopKind(val from: Int, val solid: Boolean = false) {
    PUDDLE(0),
    HEDGEHOG(3, solid = true),
    MUD(6),
    BALL(9, solid = true),
    FROG(12, solid = true),
    /** The widest water: a tap's hop just clears it, a held press's leap clears it easily. */
    POND(15),
    /** A pond crossed on stepping stones, with stones missing. */
    STONES(19),
    /** A low bough to run under: the only thing a hop bumps into. */
    BRANCH(23),
    /** Nothing in the way, only a star in the air. Comes now and then between the others. */
    STAR(4),
}

/** Something [half] wide either side of [d], with a heart (or the star itself) at its middle. */
internal class Obstacle(val kind: HopKind, val d: Float, val half: Float, val duck: Boolean = false, val pond: StonePond? = null) {
    /** The game time the heart was caught, or negative while it still floats. */
    var heartAt = -1f
    val near get() = d - half
    val far get() = d + half

    /** Where it is while the Friend is at [distance]: a ball and a frog come to meet the Friend, and are at [d] together with it. */
    fun place(distance: Float) = d + (d - distance) * when (kind) {
        HopKind.BALL -> 0.5f
        HopKind.FROG -> 0.28f
        else -> 0f
    }
}

/** The whole water under one row of stepping stones, between the outer edges of its first and last gaps. */
internal class StonePond(val near: Float, val far: Float)

/**
 * Lays the meadow out ahead of the Friend. However a hop was timed and however long it was held,
 * its landing leaves at least [BREATH] seconds of grass before the next thing has to be answered.
 */
internal class HopCourse(private val random: Random) {
    private var last: Obstacle? = null
    private var lastKind = HopKind.PUDDLE
    /** How many of [ORDER] have joined the run. */
    private var known = 1
    private var sinceNew = 0

    /** The next thing on the way, which is several obstacles for a row of stepping stones. */
    fun next(hearts: Int): List<Obstacle> {
        val fresh = known < ORDER.size && hearts >= ORDER[known].from && sinceNew >= 2
        val kind = if (fresh) ORDER[known++] else pick(hearts)
        sinceNew = if (fresh) 0 else sinceNew + 1
        val near = last?.let { after(it, if (fresh) 0.3f else 0f) } ?: FIRST
        lastKind = kind
        val placed = if (kind == HopKind.STONES) stones(near) else {
            val half = halfWidth(kind, near)
            listOf(Obstacle(kind, near + half, half, duck = random.nextFloat() < 0.3f))
        }
        last = placed.last()
        return placed
    }

    /** Never the same twice running once there is a choice, and the newest kinds a little more often. */
    private fun pick(hearts: Int): HopKind {
        if (hearts >= HopKind.STAR.from && lastKind != HopKind.STAR && random.nextFloat() < 0.16f) return HopKind.STAR
        val choices = ORDER.take(known).filter { known == 1 || it != lastKind }
        val weights = choices.map { if (ORDER.indexOf(it) >= known - 3) 1.5f else 1f }
        var at = random.nextFloat() * weights.sum()
        for ((i, kind) in choices.withIndex()) {
            at -= weights[i]
            if (at < 0f) return kind
        }
        return choices.last()
    }

    /** The near edge of whatever follows [before]. */
    private fun after(before: Obstacle, extra: Float): Float {
        val grown = before.d / (before.d + 14f)
        val beat = CLOSEST + 0.22f * (1f - grown) + 0.32f * random.nextFloat() + extra
        // the pace only rises, so the pace further on covers every step until then
        return before.near + cruise(before.near + 1.6f) * beat
    }

    private fun stones(near: Float): List<Obstacle> {
        val gaps = ArrayList<Pair<Float, Float>>()
        var at = near
        repeat(if (known == ORDER.size && random.nextFloat() < 0.4f) 3 else 2) {
            val half = halfWidth(HopKind.STONES, at)
            gaps += at + half to half
            at += cruise(at + 1.6f) * CLOSEST
        }
        val pond = StonePond(near, gaps.last().let { (d, half) -> d + half })
        return gaps.map { (d, half) -> Obstacle(HopKind.STONES, d, half, pond = pond) }
    }

    private fun halfWidth(kind: HopKind, at: Float): Float {
        val grown = at / (at + 20f)
        val wanted = when (kind) {
            HopKind.PUDDLE -> 0.09f + 0.025f * grown * random.nextFloat()
            HopKind.MUD -> 0.1f + 0.02f * grown * random.nextFloat()
            HopKind.HEDGEHOG -> 0.085f
            HopKind.BALL -> 0.07f
            HopKind.FROG -> 0.075f
            HopKind.POND -> pace(at) * POND_SECONDS / 2f
            HopKind.STONES -> 0.085f
            HopKind.BRANCH -> 0.13f
            HopKind.STAR -> 0.02f
        }
        // run under, not jumped
        if (kind == HopKind.BRANCH || kind == HopKind.STAR) return wanted
        return minOf(wanted, reachHalf(at))
    }

    companion object {
        /** The kinds that join one at a time. */
        val ORDER = HopKind.entries - HopKind.STAR
        /** Where the first puddle begins. */
        const val FIRST = 0.86f
        /** The least time on the grass between the longest leap's landing and the next take-off. */
        const val BREATH = 0.32f
        /** Seconds between the near edges of two neighbours, at the very least. */
        const val CLOSEST = HopTrack.LEAP_SECONDS + BREATH
        /** How long the Friend runs past a wide pond: more than a quick hop lasts, well under a leap. */
        const val POND_SECONDS = 0.78f

        /**
         * The least time a plain tap's hop leaves to take off over anything that has to be jumped: a child who never
         * holds the press, at any speed of the run, has at least this long between the earliest and the latest take-off.
         */
        const val TAKE_OFF_WINDOW = 0.3f
        /** How long, in seconds of running, the widest thing to jump may take to cross. */
        const val WIDEST_SECONDS = HopTrack.JUMP_SECONDS - TAKE_OFF_WINDOW

        /** Half the widest thing that can start at [near]: crossed at the slowest pace over it, it takes [WIDEST_SECONDS]. */
        fun reachHalf(near: Float): Float {
            var slowest = Float.MAX_VALUE
            // pace rises but for its easy stretches; what is jumped is never longer than this
            for (i in 0..8) slowest = minOf(slowest, pace(near + i * 0.05f))
            return slowest * WIDEST_SECONDS / 2f
        }

        /** The run's speed at [d]: rising gently, with slow easy stretches in between. */
        fun pace(d: Float) = cruise(d) * (1f - 0.035f * (1f - cos(d * 2f * PI.toFloat() / 14f)))

        /** The speed without the easy stretches, which [pace] never passes. */
        fun cruise(d: Float) =
            HopTrack.START_SPEED + (HopTrack.TOP_SPEED - HopTrack.START_SPEED) * (1f - exp(-d / 16f))
    }
}
