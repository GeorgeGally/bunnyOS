package com.bunnyos

import org.junit.Assert.assertEquals
import org.junit.Test

class ShakeToNextTest {
    private val g = 9.81f

    /** Feeds [seconds] of 50 Hz samples; [jolt] makes every [period]th sample a hard jolt. Counts changes. */
    private fun run(shake: ShakeToNext, seconds: Float, jolt: Float, period: Int): Int {
        var changes = 0
        var i = 0
        var t = 0f
        while (t < seconds) {
            val kick = if (period > 0 && i % period == 0 && i > 0) jolt else 0f
            if (shake.sample(kick, 0f, g + kick, 0.02f)) changes++
            i++; t += 0.02f
        }
        return changes
    }

    @Test fun aFirmShakeChangesTheNoteOnce() {
        val shake = ShakeToNext()
        run(shake, 0.5f, 0f, 0)
        assertEquals(1, run(shake, 1.0f, 20f, 8))
    }

    @Test fun keepingOnShakingStillOnlyChangesOncePerSecond() {
        val shake = ShakeToNext()
        run(shake, 0.5f, 0f, 0)
        val changes = run(shake, 5f, 20f, 8)
        assert(changes in 1..5) { "changes $changes" }
    }

    @Test fun tinyWristMovementsAndSteadyHoldDoNothing() {
        val shake = ShakeToNext()
        assertEquals(0, run(shake, 3f, 0f, 0))
        assertEquals(0, run(shake, 3f, 2f, 5))
    }
}
