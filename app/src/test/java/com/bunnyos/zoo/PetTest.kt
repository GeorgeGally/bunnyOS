package com.bunnyos.zoo

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class PetTest {
    private val hour = 3_600_000L
    private val noon = { _: Long -> 12 }

    /** A day at noon, any number of days on. */
    private fun day(n: Int) = 1_000_000_000_000L + n * 24 * hour

    @Test fun needsFallWithRealTimeEvenWhileTheZooIsShut() {
        val pet = Pet(Animal.LION, food = 1.0, play = 1.0, clean = 1.0, rest = 1.0)
        pet.catchUp(0, 3 * hour, noon)
        assertTrue(pet.food < 0.8)
        assertTrue(pet.play < 0.7)
        assertTrue(pet.clean < 1.0)
        assertFalse(pet.sleeping)
    }

    @Test fun aLongTimeAwayLeavesItWantingCareButNothingWorse() {
        val pet = Pet(Animal.ELEPHANT)
        pet.catchUp(0, 30 * 24 * hour, noon)
        for (need in Need.entries) assertTrue(pet.level(need) in 0.0..1.0)
        assertEquals(SPOTS, pet.poo)
        // it is still there, still the same animal, and one meal cheers it straight up
        assertEquals(Animal.ELEPHANT, pet.kind)
        assertTrue(Seen.EAT in pet.act(Act.FEED, 0))
    }

    @Test fun lowNeedsShowAsTheOneItWantsMost() {
        val pet = Pet(Animal.RHINO, food = 0.3, play = 0.1, clean = 0.9, rest = 0.9)
        assertEquals(Need.PLAY, pet.wants)
        assertTrue(pet.low)
        pet.act(Act.PLAY, 0)
        assertEquals(Need.FOOD, pet.wants)
        assertNull(Pet(Animal.RHINO, food = 0.9, play = 0.9, clean = 0.9, rest = 0.9).wants)
    }

    @Test fun feedingFillsUpAndAFullAnimalSaysSoWithoutHarm() {
        val pet = Pet(Animal.LION, food = 0.5)
        assertEquals(listOf(Seen.EAT), pet.act(Act.FEED, 0))
        assertEquals(0.85, pet.food, 1e-9)
        pet.food = 0.97
        assertEquals(listOf(Seen.FULL), pet.act(Act.FEED, 0))
        assertEquals(0.97, pet.food, 1e-9)
    }

    @Test fun aWashCleansEveryMessAndATapPicksUpOne() {
        val pet = Pet(Animal.BUFFALO, clean = 0.2, mess = firstSpots(2))
        assertTrue(Seen.SCOOP in pet.scoop(1, 0))
        assertEquals(listOf(true, false), List(SPOTS) { pet.messAt(it) })
        assertTrue(pet.scoop(1, 0).isEmpty())
        pet.act(Act.WASH, 0)
        assertEquals(0, pet.poo)
        assertEquals(1.0, pet.clean, 1e-9)
    }

    @Test fun messesComeAsTimeGoesByAndStopAtTwo() {
        val pet = Pet(Animal.LION)
        pet.catchUp(0, (MESS_HOURS * hour).toLong() + 60_000, noon)
        assertEquals(1, pet.poo)
        pet.catchUp(0, 10 * hour, noon)
        assertEquals(SPOTS, pet.poo)
    }

    @Test fun itSleepsAtNightAndWakesRestedInTheMorning() {
        val pet = Pet(Animal.LEOPARD, rest = 0.3)
        // 19:00 to 09:00 the next day
        val hourAt = { t: Long -> ((19 + t / hour) % 24).toInt() }
        pet.catchUp(0, 2 * hour, hourAt)
        assertTrue(pet.sleeping)
        assertNull(pet.wants)
        pet.catchUp(2 * hour, 14 * hour, hourAt)
        assertFalse(pet.sleeping)
        // up at seven, fully rested, and two hours into the morning
        assertTrue(pet.rest > 0.85)
    }

    @Test fun aChildCanWakeItAndItIsNotSentStraightBackToSleep() {
        val pet = Pet(Animal.LEOPARD, sleeping = true)
        assertEquals(listOf(Seen.WAKE), pet.act(Act.SLEEP, 0))
        assertFalse(pet.sleeping)
        pet.live(0.1, night = true, now = 10 * 60_000L)
        assertFalse(pet.sleeping)
        pet.live(0.1, night = true, now = 40 * 60_000L)
        assertTrue(pet.sleeping)
    }

    @Test fun aCuddleLetsASleepingAnimalSleepOn() {
        val pet = Pet(Animal.LION, sleeping = true)
        assertEquals(listOf(Seen.LOVE), pet.act(Act.CUDDLE, 0))
        assertTrue(pet.sleeping)
    }

    @Test fun aTiredAnimalWouldRatherSleepThanPlay() {
        val pet = Pet(Animal.LION, rest = 0.1, play = 0.2)
        assertEquals(listOf(Seen.SLEEPY), pet.act(Act.PLAY, 0))
        assertEquals(0.2, pet.play, 1e-9)
    }

    @Test fun threeKindsOfCareInADayMakeADayOfCareAndOnlyOne() {
        val pet = Pet(Animal.LION)
        pet.act(Act.FEED, day(0))
        pet.act(Act.FEED, day(0))
        pet.act(Act.CUDDLE, day(0))
        assertEquals(0, pet.careDays)
        pet.act(Act.WASH, day(0))
        assertEquals(1, pet.careDays)
        pet.act(Act.PLAY, day(0))
        assertEquals(1, pet.careDays)
    }

    @Test fun daysOfCareGrowItAndMissedDaysNeverShrinkIt() {
        val pet = Pet(Animal.RHINO)
        assertEquals(Stage.BABY, pet.stage)
        val grew = mutableListOf<Int>()
        for (n in 0 until 9) {
            val seen = listOf(Act.FEED, Act.WASH, Act.CUDDLE).flatMap { pet.act(it, day(n * 3)) }
            if (Seen.GROW in seen) grew += n + 1
            pet.catchUp(day(n * 3), day(n * 3 + 2), noon)
        }
        assertEquals(listOf(Stage.LITTLE.from, Stage.BIG.from, Stage.GROWN.from), grew)
        assertEquals(Stage.GROWN, pet.stage)
        assertTrue(Stage.entries.zipWithNext().all { (a, b) -> a.size < b.size })
    }

    @Test fun aPetComesBackFromItsSaveAsItWas() {
        val pet = Pet(Animal.LION, 0.2, 0.4, 0.6, 0.8, true, 0b10, 1.5, 4, 77, 0b101, 99)
        assertEquals(pet, petFrom(Animal.LION, JSONObject(pet.toJson().toString())))
    }

    @Test fun anOlderSaveKeepsItsAnimalsMessesAndGrowthAndALostOneComesBackWell() {
        val old = JSONObject("""{"alive":false,"sleeping":true,"health":0,"healthRate":-20,"happy":3,"calories":0,
            "poo":3,"mess":7,"pooWait":10,"sleep":2,"piggy":0,"age":6.4,"weight":400}""")
        val pet = petFrom(Animal.RHINO, old)
        assertEquals(Animal.RHINO, pet.kind)
        assertEquals(SPOTS, pet.poo)
        assertEquals(6, pet.careDays)
        assertEquals(Stage.BIG, pet.stage)
        assertFalse(pet.sleeping)
        for (need in Need.entries) assertTrue(pet.level(need) >= 0.4)
        assertEquals(1, petFrom(Animal.LION, JSONObject("""{"poo":1,"calories":70,"happy":50,"age":0.1}""")).poo)
    }

    @Test fun theCareButtonsAndMessesStandClearOfEachOtherOnTheRoundScreen() {
        val screen = 192f
        val points = ZooLayout.CARE.map { it.second to ZooLayout.HIT.value } + ZooLayout.MESS.map { it to ZooLayout.MESS_HIT.value }
        for ((at, hit) in points) {
            val far = hypot((at.first - 0.5f) * screen, (at.second - 0.5f) * screen)
            assertTrue("$at keeps its drawn button on the screen", far + ZooLayout.BUTTON.value / 2 <= screen / 2)
        }
        for (i in points.indices) for (j in i + 1 until points.size) {
            val (a, ha) = points[i]
            val (b, hb) = points[j]
            val apart = hypot((a.first - b.first) * screen, (a.second - b.second) * screen)
            assertTrue("$a and $b are a whole finger apart", apart >= (ha + hb) / 2)
        }
        assertEquals(listOf(Act.FEED, Act.PLAY, Act.WASH, Act.SLEEP), ZooLayout.CARE.map { it.first })
    }
}
