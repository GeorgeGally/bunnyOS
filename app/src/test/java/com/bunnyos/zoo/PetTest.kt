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
    fun cleaningRemovesTheMessAndDoesNothingWithoutOne() {
        val pet = Pet(Animal.RHINO, poo = 2)
        assertTrue(Seen.SCOOP in pet.act(Act.SCOOP, Random(1)))
        assertEquals(0, pet.poo)
        assertTrue(pet.act(Act.SCOOP, Random(1)).isEmpty())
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
