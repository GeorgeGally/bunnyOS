package com.bunnyos.steps

import com.bunnyos.friends.Accessory
import com.bunnyos.friends.Animal
import com.bunnyos.friends.Hat
import com.bunnyos.friends.Look
import com.bunnyos.friends.clearForMedal
import com.bunnyos.friends.walkMedalSpots
import java.time.LocalDate
import java.util.Locale
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StepsViewTest {
    private val today = LocalDate.parse("2026-12-19")

    @Test fun theMedalsComeRightAfterTodayAndTheStackWrapsRound() {
        assertEquals(listOf(StepsView.TODAY, StepsView.MEDALS, StepsView.WEEK, StepsView.MONTH, StepsView.TODAY), (4000..4004).map(StepsView::of))
        assertEquals(StepsView.MONTH, StepsView.of(-1))
    }

    @Test fun eachDayCarriesItsOwnSteps() {
        val history = mapOf(today to DailySteps(1, 6200), today.minusDays(2) to DailySteps(1, 12340))
        val days = prizeRow(emptyMap<LocalDate, Badge>().withSteps(history, StepGoals.DEFAULT), history, StepGoals.DEFAULT, today)
        assertEquals(listOf(null, null, null, null, 12340L, null, 6200L), days.map { it.steps })
        assertEquals("Today, silver badge, 6,200 steps", days[6].spoken(Locale.UK))
        assertEquals("Thursday, gold badge, 12,340 steps", days[4].spoken(Locale.UK))
        assertEquals("Friday, no badge, no steps recorded", days[5].spoken(Locale.UK))
    }

    @Test fun theMedalsStayInsideTheRoundDialAndClearOfEachOther() {
        val at = List(7) { MedalRing.at(it, 1f) }
        assertEquals(.5f, at[6].x, 1e-5f)
        assertTrue(at[6].y < .5f)
        for (i in 0 until 7) {
            assertTrue(hypot(at[i].x - .5f, at[i].y - .5f) + MedalRing.TODAY_RING + .008f < .48f)
            val next = at[(i + 1) % 7]
            assertTrue(hypot(at[i].x - next.x, at[i].y - next.y) > MedalRing.TODAY_RING * 2f)
        }
    }

    @Test fun aMedalTakesTheTummyAndLeavesTheRestOfTheOutfit() {
        val look = Look(Animal.BUNNY, 0xf26a2e, Accessory.STAR_MEDAL, Hat.CROWN)
        assertEquals(look.copy(accessory = Accessory.NONE), look.clearForMedal())
        assertEquals(Accessory.HERO_CAPE, look.copy(accessory = Accessory.HERO_CAPE).clearForMedal().accessory)
    }

    @Test fun theMedalHangsBelowTheNeckInEveryPictureOfTheWalk() {
        for (animal in Animal.entries) for (spot in walkMedalSpots(animal)) {
            assertTrue(spot.left.x < spot.right.x)
            assertTrue(spot.tummy.y > maxOf(spot.left.y, spot.right.y))
            assertTrue(spot.tummy.x in .3f.rangeTo(.7f) && spot.tummy.y in .5f.rangeTo(.8f))
        }
    }

    @Test fun theCelebrationEndsAtRestAndAFreshMedalStartsFromNothing() {
        assertEquals(0f, MedalCheer.at(0f, fresh = true).scale, 1e-5f)
        assertEquals(1f, MedalCheer.at(0f, fresh = false).scale, 1e-5f)
        for (fresh in listOf(true, false)) {
            val end = MedalCheer.at(1f, fresh)
            assertEquals(listOf(0f, 0f, 1f, 0f), listOf(end.hop, end.swing, end.scale, end.sparks))
        }
    }

    @Test fun everyPawPrintIsOnTheDialAndDownBeforeTheSplashGoes() {
        val end = com.bunnyos.alarms.SPLASH_MS / 1000f
        PawTrail.prints.forEachIndexed { i, print ->
            assertTrue(hypot(print.x - .5f, print.y - .5f) + PawTrail.LENGTH / 2f < .5f)
            assertEquals(0f, PawTrail.landed(i, i * PawTrail.BEAT), 0f)
            assertEquals(1f, PawTrail.landed(i, end), .02f)
        }
        assertEquals(listOf(true, false, true, false, true, false), PawTrail.prints.map { it.left })
    }

    @Test fun pawPrintsAndWordsShowOnTheSystemColourInEveryChoice() {
        for (colour in com.bunnyos.Accent.choices) {
            val ground = colour
            // WCAG 2: 3:1 for a shape this size and for the page's words, which are all large, bold type
            // the paw keeps the Friend's own light candy; its sticker edge is what stands out
            assertTrue(com.bunnyos.Candy.light(com.bunnyos.Candy.behind(colour)))
            assertTrue(com.bunnyos.faces.FaceContrast.contrast(pawEdge(ground), ground) >= 3.0)
            assertTrue(com.bunnyos.faces.FaceContrast.contrast(com.bunnyos.Candy.ink(ground), ground) >= 3.0)
        }
    }

    // the captain: "for steps splash screen add Steps text also, with a white border", then "steps text for steps
    // splash screen should be in the middle of the screen". The capitals stand centred on the dial, and the trail passes
    // behind them: no paw, even at its full size, reaches into the capitals or their border, and every paw stays on the dial.
    @Test fun theTitleIsInTheMiddleAndThePawsKeepClearOfIt() {
        val top = StepsTitle.BASELINE - StepsTitle.SIZE * StepsTitle.CAP - StepsTitle.BORDER
        val bottom = StepsTitle.BASELINE + StepsTitle.BORDER
        assertEquals(.5f, StepsTitle.BASELINE - StepsTitle.SIZE * StepsTitle.CAP / 2f, .005f)
        val reach = PawTrail.LENGTH * .55f
        for (print in PawTrail.prints) {
            assertTrue("paw at ${print.y}", print.y + reach < top || print.y - reach > bottom)
            assertTrue("paw on the dial at ${print.x},${print.y}", hypot(print.x - .5f, print.y - .5f) + reach < .5f)
        }
        assertEquals(3, PawTrail.prints.count { it.y > bottom })
    }
}
