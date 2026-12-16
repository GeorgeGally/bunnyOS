package com.bunnyos

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShuffleBagTest {
    private fun round(bag: ShuffleBag, size: Int): List<Int> =
        List(size) { bag.current.also { bag.next() } }

    @Test fun everyItemOncePerRoundWithNoRepeat() {
        val bag = ShuffleBag.create(20, Random(1))
        repeat(5) { assertEquals((0 until 20).toList(), round(bag, 20).sorted()) }
    }

    @Test fun newRoundNeverStartsWithThePreviousLast() {
        repeat(200) { seed ->
            val bag = ShuffleBag.create(6, Random(seed))
            var last = round(bag, 6).last()
            repeat(10) {
                val r = round(bag, 6)
                assertNotEquals(last, r.first())
                last = r.last()
            }
        }
    }

    @Test fun orderDiffersBetweenSeeds() {
        val orders = (0 until 10).map { round(ShuffleBag.create(30, Random(it)), 30) }.toSet()
        assertTrue(orders.size > 1)
        assertNotEquals((0 until 30).toList(), orders.first())
    }

    @Test fun stableAcrossReReadsAndRestores() {
        val bag = ShuffleBag.create(10, Random(3))
        bag.next(); bag.next()
        val seen = bag.current
        assertEquals(seen, bag.current)
        assertEquals(seen, ShuffleBag.decode(bag.encode(), 10, Random(9)).current)
    }

    @Test fun badSavedTextStartsAFreshBag() {
        listOf(null, "", "1,2|0", "0,0,1|0", "0,1,2|7").forEach {
            assertEquals((0 until 3).toList(), round(ShuffleBag.decode(it, 3, Random(1)), 3).sorted())
        }
    }
}
