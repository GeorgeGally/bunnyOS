package com.bunnyos.talk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TalkGrilleTest {
    @Test fun recipientFollowsTheTwoFlags() {
        assertEquals(Recipient.MUM, Recipient.of(true, false))
        assertEquals(Recipient.DAD, Recipient.of(false, true))
        assertEquals(Recipient.BOTH, Recipient.of(true, true))
    }
    @Test fun positionsRunTopToBottomAlongTheArc() {
        assertTrue(Recipient.MUM.angle < Recipient.BOTH.angle && Recipient.BOTH.angle < Recipient.DAD.angle)
        assertTrue(Recipient.values().all { Math.abs(it.angle) <= Recipient.ARC_SPAN })
    }
    @Test fun detentsStepDownAndUpAndStopAtTheEnds() {
        assertEquals(Recipient.BOTH, Recipient.step(Recipient.MUM, 1))
        assertEquals(Recipient.DAD, Recipient.step(Recipient.BOTH, 1))
        assertEquals(Recipient.DAD, Recipient.step(Recipient.DAD, 1))
        assertEquals(Recipient.MUM, Recipient.step(Recipient.MUM, -1))
        assertEquals(Recipient.BOTH, Recipient.step(Recipient.DAD, -1))
        assertEquals(Recipient.BOTH, Recipient.step(Recipient.MUM, 5))
    }
    @Test fun touchOnTheArcPicksTheClosestPosition() {
        assertEquals(Recipient.MUM, Recipient.atHeight(-.6f))
        assertEquals(Recipient.BOTH, Recipient.atHeight(0f))
        assertEquals(Recipient.BOTH, Recipient.atHeight(.05f))
        assertEquals(Recipient.DAD, Recipient.atHeight(.7f))
        assertEquals(Recipient.DAD, Recipient.atHeight(9f))
    }
    @Test fun grilleHasRingsOfGrowingSizeAllInsideTheUnitCircle() {
        assertEquals(1, Grille.ringCount(0))
        assertEquals(6, Grille.ringCount(1))
        assertEquals(127, Grille.total)
        for (i in 0 until Grille.total) assertTrue(Grille.x[i] * Grille.x[i] + Grille.y[i] * Grille.y[i] <= 1.1f)
        assertEquals(0f, Grille.ring[0], 0f)
        assertEquals(1f, Grille.ring[Grille.total - 1], 1e-6f)
    }
    @Test fun silenceLeavesDotsAloneAndLoudGrowsThem() {
        assertEquals(1f, Grille.rippleScale(0f), 0f)
        assertTrue(Grille.rippleScale(1f) > 1.5f)
        assertEquals(Grille.rippleScale(1f), Grille.rippleScale(7f), 0f)
        assertEquals(1f, Grille.rippleScale(-3f), 0f)
    }
    @Test fun newestSampleDrivesTheCentreAndOldestTheEdge() {
        val levels = listOf(.1f, .2f, .3f, .9f)
        assertEquals(.9f, Grille.levelAt(levels, 0f), 0f)
        assertEquals(.1f, Grille.levelAt(levels, 1f), 0f)
        assertEquals(0f, Grille.levelAt(emptyList(), .5f), 0f)
    }
    @Test fun pulseIsOneOutsideItsRunAndSwellsAtTheFront() {
        assertEquals(1f, Grille.pulseScale(.5f, 0f), 0f)
        assertEquals(1f, Grille.pulseScale(.5f, 1f), 0f)
        assertTrue(Grille.pulseScale(.4f, .32f) > 1.3f)
        assertTrue(Grille.pulseScale(1f, .1f) < 1.01f)
    }
    @Test fun sentDotBlinksOnlyInsideTheFirstSecond() {
        assertEquals(1f, Grille.blink(-1f), 0f)
        assertEquals(0f, Grille.blink(.1f), 0f)
        assertEquals(1f, Grille.blink(.4f), 0f)
        assertEquals(1f, Grille.blink(2f), 0f)
    }
    @Test fun middleStaysClearForTheMicrophone() {
        assertFalse(Grille.clearOf(0, .45f))
        assertTrue(Grille.clearOf(Grille.total - 1, .45f))
    }
    @Test fun playbackStandInStaysInRange() {
        for (i in 0..200) assertTrue(Grille.playbackLevel(i * .13f) in 0f..1f)
        assertEquals(0f, Grille.levelOfWave(0), 0f)
        assertEquals(1f, Grille.levelOfWave(255), 1e-6f)
    }
}
