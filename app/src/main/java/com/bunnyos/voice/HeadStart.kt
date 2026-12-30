package com.bunnyos.voice

/**
 * When a sentence that is still arriving may begin to play. Starting too early on a slow network or a busy watch leaves
 * gaps, heard as crackle; waiting for all of it makes the Friend slow. So it starts with a cushion in hand, once what is
 * left, coming at the pace seen so far, will be there before it is needed.
 */
internal class HeadStart(characters: Int, speechRate: Float, private val cushionMs: Long = CUSHION_MS) {
    private val lengthMs = characters * MS_PER_CHAR / speechRate.coerceIn(.25f, 4f)
    private var firstAt = -1L
    private var firstMs = 0L

    /** [madeMs] of speech is here at [now]. Call it for every piece: the pace is measured from the first one. */
    fun ready(madeMs: Long, now: Long): Boolean {
        if (firstAt < 0) { firstAt = now; firstMs = madeMs }
        if (madeMs < cushionMs) return false
        val leftMs = (lengthMs - madeMs).coerceAtLeast(0f)
        if (leftMs == 0f) return true
        val came = madeMs - firstMs
        return came > 0 && leftMs * (now - firstAt) / came <= lengthMs * SAFE
    }

    companion object {
        /** About 12 characters a second at normal rate. */
        private const val MS_PER_CHAR = 80f
        const val CUSHION_MS = 400L
        private const val SAFE = .8f
    }
}

/**
 * While a sentence plays and is still arriving: stops the player just before it would run dry and lets it go on once there
 * is a cushion again. One soft pause between two words, instead of many tiny holes in the sound.
 */
internal class Refill {
    enum class Do { NOTHING, PAUSE, RESUME }

    var pauses = 0
        private set
    private var paused = false

    /** [aheadMs] of sound is waiting to be heard; [done] when no more is coming. */
    fun look(aheadMs: Long, done: Boolean): Do = when {
        !paused && !done && aheadMs < LOW_MS -> { paused = true; pauses++; Do.PAUSE }
        // each pause asks for more than the last: the network has shown it is slower than hoped
        paused && (done || aheadMs >= (ENOUGH_MS * pauses).coerceAtMost(MOST_MS)) -> { paused = false; Do.RESUME }
        else -> Do.NOTHING
    }

    private companion object {
        const val LOW_MS = 200L
        const val ENOUGH_MS = 600L
        const val MOST_MS = 1_800L
    }
}

/** Turns bytes into 16-bit samples, however the network cut them: half a sample waits for its other half. */
internal class PcmJoin {
    private var half = -1

    fun samples(bytes: ByteArray): ShortArray {
        val lead = if (half >= 0) 1 else 0
        fun at(i: Int) = if (i < lead) half else bytes[i - lead].toInt() and 0xff
        val total = bytes.size + lead
        val out = ShortArray(total / 2) { (at(it * 2) or (at(it * 2 + 1) shl 8)).toShort() }
        half = if (total % 2 == 1) at(total - 1) else -1
        return out
    }
}
