package com.bunnyos.zoo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class PetTest {
    @Test
    fun feedingFillsAndAddsWeight() {
        val pet = Pet(Animal.LION, calories = 50.0)
        val seen = pet.act(Act.FEED, Random(1))
        assertTrue(Seen.EAT in seen)
        assertEquals(55.0, pet.calories, 0.001)
        assertTrue(pet.weight > Animal.LION.startWeight)
    }

    @Test
    fun eachTapPicksUpOnlyTheMessItLandsOn() {
        val pet = Pet(Animal.RHINO, mess = firstSpots(4))
        assertTrue(Seen.SCOOP in pet.scoop(1, Random(1)))
        assertEquals(3, pet.poo)
        assertEquals(listOf(true, false, true, true), List(SPOTS) { pet.messAt(it) })
        assertTrue(pet.scoop(1, Random(1)).isEmpty())
        assertEquals(3, pet.poo)
        for ((left, spot) in listOf(2 to 0, 1 to 3, 0 to 2)) {
            pet.scoop(spot, Random(1))
            assertEquals(left, pet.poo)
        }
    }

    @Test
    fun aNewMessFillsTheFirstEmptySpotAndNeverPassesFour() {
        val pet = Pet(Animal.RHINO, mess = 0b1101, pooWait = 5000.0)
        assertTrue(Seen.POO in pet.tick(false, Random(1)))
        assertEquals(0b1111, pet.mess)
        pet.pooWait = 5000.0
        pet.tick(false, Random(1))
        assertEquals(0b1111, pet.mess)
    }

    @Test
    fun messesSurviveSavingAndOlderSavesKeepTheirCount() {
        val saved = Pet(Animal.LION, mess = 0b1010).toJson()
        assertEquals(0b1010, petFrom(Animal.LION, saved).mess)
        saved.remove("mess")
        assertEquals(2, petFrom(Animal.LION, saved).poo)
    }

    @Test
    fun aStarvedPetDies() {
        val pet = Pet(Animal.BUFFALO, calories = 0.001)
        assertTrue(Seen.DEAD in pet.tick(false, Random(1)))
        assertFalse(pet.alive)
    }

    @Test
    fun aDayAwayIsSurvivableForAHealthyPet() {
        val pet = Pet(Animal.ELEPHANT, health = 80.0)
        pet.catchUp(0, 86_400_000, { 12 }, Random(1))
        assertTrue(pet.alive)
    }
}
