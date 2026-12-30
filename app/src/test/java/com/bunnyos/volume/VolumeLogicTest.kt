package com.bunnyos.volume

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VolumeLogicTest {
    @Test fun levelsStayInsideOneToFive() {
        assertEquals(1, VolumeLogic.clamp(-3)); assertEquals(1, VolumeLogic.clamp(0))
        assertEquals(5, VolumeLogic.clamp(9)); assertEquals(3, VolumeLogic.clamp(3))
    }

    @Test fun stepsStopAtTheEnds() {
        assertEquals(1, VolumeLogic.step(1, -1)); assertEquals(5, VolumeLogic.step(5, 1))
        assertEquals(4, VolumeLogic.step(3, 1)); assertEquals(2, VolumeLogic.step(3, -1))
        assertEquals(4, VolumeLogic.step(3, 9))
    }

    @Test fun loudestStepIsEightyPercentOfTheDevice() {
        assertEquals(12, VolumeLogic.indexFor(5, 15))
        assertEquals(8, VolumeLogic.indexFor(5, 10))
        assertEquals(40, VolumeLogic.indexFor(5, 50))
        assertEquals(12, VolumeLogic.indexFor(99, 15))
    }

    @Test fun stepsAreEvenAndNeverSilent() {
        assertEquals(listOf(2, 5, 7, 10, 12), (1..5).map { VolumeLogic.indexFor(it, 15) })
        (1..5).forEach { assertTrue(VolumeLogic.indexFor(it, 3) >= 1) }
        assertEquals(1, VolumeLogic.indexFor(1, 1))
    }

    @Test fun aDeviceVolumeSetElsewhereShowsAsTheNearestStep() {
        assertEquals(5, VolumeLogic.levelFor(15, 15))
        assertEquals(1, VolumeLogic.levelFor(0, 15))
        assertEquals(3, VolumeLogic.levelFor(7, 15))
    }

    @Test fun alarmsFollowTheOneVolumeButStayLoudEnoughToWake() {
        assertEquals(listOf(5, 5, 5, 6, 7), (1..5).map { VolumeLogic.alarmIndexFor(it, 7) })
        for (max in 1..25) for (level in 1..5) assertTrue(VolumeLogic.alarmIndexFor(level, max) in 1..max && VolumeLogic.alarmIndexFor(level, max) >= max * .6f)
    }

    @Test fun overCapIsDetected() {
        assertTrue(VolumeLogic.overCap(13, 15)); assertFalse(VolumeLogic.overCap(12, 15))
    }

    private class Mem(var v: Int? = null) : VolumeKeep {
        override fun get() = v
        override fun put(level: Int) { v = level }
    }

    @Test fun theLevelIsRememberedAndNothingIsSavedYet() {
        val mem = Mem()
        assertNull(VolumeStore(mem).saved())
        VolumeStore(mem).save(4)
        assertEquals(4, VolumeStore(mem).saved())
    }

    @Test fun savedValuesAreClampedBothWays() {
        val mem = Mem()
        assertEquals(5, VolumeStore(mem).save(40)); assertEquals(5, mem.v)
        mem.v = -2
        assertEquals(1, VolumeStore(mem).saved())
    }

    @Test fun aFreshWatchStartsOnTheFourthStep() {
        assertEquals(4, VolumeLogic.DEFAULT_LEVEL)
        assertEquals(4, VolumeLogic.firstLevel(7, 15)); assertEquals(4, VolumeLogic.firstLevel(0, 15))
        assertEquals(5, VolumeLogic.firstLevel(15, 15))
    }

    @Test fun theVoiceRaisesAQuietStreamToTheChosenStepAndNeverLowers() {
        assertEquals(10, VolumeLogic.raiseTo(7, 4, 15))
        assertEquals(12, VolumeLogic.raiseTo(0, 5, 15))
        assertNull(VolumeLogic.raiseTo(8, 5, 15)) // 60 % of the cap is loud enough
        assertNull(VolumeLogic.raiseTo(5, 2, 15)) // a quiet step chosen by the child stays
        assertNull(VolumeLogic.raiseTo(6, 1, 15))
    }

    // the captain's report: with a song on, turning the crown changed the volume and nothing else worked
    @Test fun aSongLeavesTheCrownToThePageAShortSoundTakesIt() {
        val long = 60_000L
        assertFalse(VolumeLogic.crownIsVolume(soundPlaying = true, songGoing = true, sinceChangeMs = long))
        assertFalse(VolumeLogic.crownIsVolume(soundPlaying = true, songGoing = true, sinceChangeMs = 100))
        assertTrue(VolumeLogic.crownIsVolume(soundPlaying = true, songGoing = false, sinceChangeMs = long)) // a Friend reply
        assertTrue(VolumeLogic.crownIsVolume(soundPlaying = false, songGoing = false, sinceChangeMs = 1_000)) // just after one
        assertFalse(VolumeLogic.crownIsVolume(soundPlaying = false, songGoing = false, sinceChangeMs = 3_000))
    }
}
