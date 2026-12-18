package com.bunnyos.volume

import com.bunnyos.friends.LoudPose
import com.bunnyos.friends.face.Mouth
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

class VolumeLookTest {
    @Test fun bubblesGrowAndNothingLeavesTheRoundDial() {
        val bubbles = (0 until VolumeLogic.STEPS).map { VolumeLayout.bubble(it) }
        bubbles.zipWithNext { a, b -> assertTrue(b[2] > a[2] && b[0] > a[0]) }
        for ((x, y, r) in bubbles) assertTrue(hypot(x - .5f, y - .5f) + r < .46f)
        for (x in listOf(VolumeLayout.QUIETER_X, VolumeLayout.LOUDER_X)) {
            assertTrue(hypot(x - .5f, VolumeLayout.BUTTON_Y - .5f) + VolumeLayout.BUTTON_R < .46f)
        }
    }

    @Test fun theFriendGetsLouderWithEveryStep() {
        (1..LoudPose.STEPS).zipWithNext { a, b ->
            assertTrue(LoudPose.arm(b) > LoudPose.arm(a))
            assertTrue(LoudPose.mouth(b)[Mouth.WIDTH] >= LoudPose.mouth(a)[Mouth.WIDTH])
        }
        assertTrue(LoudPose.mouth(5)[Mouth.OPEN] > LoudPose.mouth(2)[Mouth.OPEN])
    }

    @Test fun eachStepSoundsLouderAndStaysShort() {
        val peaks = (1..VolumeLogic.STEPS).map { l -> VolumeSounds.Tunes.level(l).maxOf { abs(it.toInt()) } }
        peaks.zipWithNext { a, b -> assertTrue(b > a) }
        for (l in 1..VolumeLogic.STEPS) assertTrue(VolumeSounds.Tunes.level(l).size <= VolumeSounds.Tunes.RATE * 4 / 10)
    }
}
