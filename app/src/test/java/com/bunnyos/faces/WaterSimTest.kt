package com.bunnyos.faces

import kotlin.math.abs
import kotlin.math.sin
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The water of the Water clock, stepped as the clock steps it. */
class WaterSimTest {
    private val n = WaterSim.N
    private fun WaterSim.seconds(s: Double, each: (Int) -> Unit = {}) = repeat((s / WaterSim.DT).toInt()) { each(it); step() }
    private fun WaterSim.held() = feel(0f, 6f, 7.75f)
    private fun WaterSim.flying() = drops.count { it.alive }
    /** A watch shaken from side to side, four times a second. */
    private fun WaterSim.shaken(s: Double) = seconds(s) { if (it % 5 == 0) feel(13f * sin(it * WaterSim.DT * 25f), 7f + 4f * sin(it * WaterSim.DT * 31f), 6f) }

    @Test fun `on a wrist held still the water lies flat and throws nothing`() {
        val water = WaterSim()
        water.held()
        water.seconds(5.0)
        assertTrue(water.height.all { it == 0f })
        assertEquals(0f, water.level, 0f)
        assertEquals(0, water.flying())
        // what is drawn is never dead flat: the swell
        assertTrue((0 until n).map { water.surface(it, 246f) }.let { it.max() - it.min() } in 1f..8f)
    }

    @Test fun `leaning the watch heaps the water on the low side, past its slope first, and then it rests on it`() {
        val water = WaterSim()
        water.feel(4f, 6f, 6.6f) // left side down
        var most = 0f
        water.seconds(8.0) { most = maxOf(most, water.height[0]) }
        val slope = 4f / 9f
        val left = slope * (n - 1) / 2f * WaterSim.DX
        assertEquals(left, water.height[0], left * 0.02f)
        assertEquals(-left, water.height[n - 1], left * 0.02f)
        for (i in 1 until n) assertEquals("a straight slope", slope * WaterSim.DX, water.height[i - 1] - water.height[i], 0.05f)
        assertTrue("it sloshed past: $most over $left", most > left * 1.3f)
    }

    @Test fun `a wave runs to the wall, turns round and runs back, smaller each time`() {
        val water = WaterSim()
        water.held()
        // a flick: the watch turned fast for a moment, with no change in where down is
        water.seconds(0.12) { water.turn(0f, 0f, 4f) }
        water.turn(0f, 0f, 0f)
        val left = ArrayList<Float>()
        water.seconds(5.0) { if (it % 12 == 0) left += water.height[1] }
        // the water at the wall goes up and down again and again: count the times it changes side
        val turns = left.zipWithNext().count { (a, b) -> a * b < 0 }
        assertTrue("turns $turns", turns >= 5)
        val first = left.take(left.size / 4).maxOf { abs(it) }
        val last = left.takeLast(left.size / 4).maxOf { abs(it) }
        assertTrue("$first", first > 12f)
        assertTrue("$last of $first", last < first * 0.15f)
    }

    @Test fun `no water is made or lost`() {
        val water = WaterSim()
        water.shaken(6.0)
        water.held()
        water.seconds(3.0)
        // the heights of all the columns are worth some 20 000 units of water while it sloshes
        assertEquals(0.0, water.volume(), 5.0)
    }

    @Test fun `left alone, all that moves dies away`() {
        val water = WaterSim()
        water.feel(-5f, 2f, 8f)
        water.seconds(0.4)
        water.feel(0f, -2f, 9.6f)
        var before = water.energy()
        val start = before
        repeat(16) {
            water.seconds(0.5)
            val now = water.energy()
            assertTrue("after ${(it + 1) * 0.5} s: $now from $before", now <= before * 1.001)
            before = now
        }
        assertTrue("$before of $start", before < start * 1e-4)
        assertEquals("the level has run up to where a tipped watch wants it", -56f, water.level, 0.05f)
    }

    @Test fun `rolling the wrist runs the level up, past its place and back`() {
        val water = WaterSim()
        water.held()
        water.seconds(1.0)
        water.feel(0f, -2f, 9.6f)
        var highest = 0f
        water.seconds(6.0) { highest = minOf(highest, water.level) }
        assertEquals(-56f, water.level, 0.05f)
        assertTrue("$highest", highest < -63f)
        assertTrue(water.height.all { abs(it) < 0.01f })
    }

    @Test fun `a shake throws drops, they fall back, and the water comes to rest`() {
        val water = WaterSim()
        var most = 0
        water.seconds(2.0) {
            if (it % 5 == 0) water.feel(13f * sin(it * WaterSim.DT * 25f), 7f + 4f * sin(it * WaterSim.DT * 31f), 6f)
            most = maxOf(most, water.flying())
        }
        assertTrue("drops $most", most >= 4)
        assertTrue(water.height.maxOf { abs(it) } > 40f)
        water.held()
        water.seconds(12.0)
        assertEquals("every drop is back in the water", 0, water.flying())
        assertTrue(water.height.maxOf { abs(it) } < 0.5f)
    }

    @Test fun `however the watch is thrown about, the water stays in bounds`() {
        val water = WaterSim().withDigits()
        var seed = 7L
        fun wild(): Float { seed = seed * 6364136223846793005L + 1442695040888963407L; return ((seed ushr 33) % 2000 - 1000) / 1000f }
        water.seconds(120.0) {
            if (it % 5 == 0) water.feel(40f * wild(), 40f * wild(), 40f * wild())
            if (it % 3 == 0) water.turn(20f * wild(), 20f * wild(), 20f * wild())
            if (it % 4000 == 0) water.run(5f) // a frame that came very late
        }
        assertTrue(water.height.all { it.isFinite() && abs(it) <= 420f })
        assertTrue(water.behind.all { it.isFinite() })
        assertTrue(water.level.isFinite() && abs(water.level) < 200f)
        assertTrue(water.drops.none { it.alive && it.age > 4f })
        assertTrue(water.drops.all { !it.alive || (it.x.isFinite() && it.y.isFinite()) })
        water.turn(0f, 0f, 0f)
        water.held()
        water.seconds(20.0)
        // what a digit shut in stays where it was; everything that can move has stopped
        assertTrue("it still comes to rest: ${water.stir()}", water.stir() < 50f)
        assertEquals(0, water.flying())
    }

    @Test fun `the same movement gives the same water, to the last drop`() {
        fun played() = WaterSim().withDigits().apply { shaken(3.0); feel(3f, 5f, 7f); turn(1f, -2f, 3f); seconds(0.7) }
        val a = played()
        val b = played()
        assertArrayEquals(a.height, b.height, 0f)
        assertArrayEquals(a.behind, b.behind, 0f)
        assertEquals(a.level, b.level, 0f)
        assertEquals(a.drops.map { listOf(it.alive, it.x, it.y, it.vx, it.vy, it.size) }, b.drops.map { listOf(it.alive, it.x, it.y, it.vx, it.vy, it.size) })
        assertTrue("and drops were thrown, each of its own size", a.drops.count { it.size > 0f } >= 4)
    }

    /** Four blocks where the digits of the time stand, with a gap between each pair, from over the still surface to under it. */
    private val blocks = listOf(70f..130f, 141f..215f, 245f..319f, 330f..404f)
    private val top = 170f - 246f
    private val foot = 268f - 246f
    private fun WaterSim.withDigits() = apply { stand(246f) { x, y -> y in 170f..268f && blocks.any { x in it } } }
    private fun WaterSim.shutColumns() = shut.count { it }
    /** A column of open water next to a digit, or one of the gap between two. */
    private fun WaterSim.besideDigit(x: Float) = blocks.any { x > it.start - 3 * WaterSim.DX && x < it.endInclusive + 3 * WaterSim.DX }

    @Test fun `still water stands round the digits and nothing happens`() {
        val water = WaterSim().withDigits()
        water.held()
        water.seconds(5.0)
        assertTrue(water.height.all { it == 0f })
        assertEquals(0, water.flying())
        // the waterline is inside every digit, so their columns are shut; the gaps between them and the sides are open
        val wide = blocks.sumOf { ((it.endInclusive - it.start) / WaterSim.DX).toDouble() }
        assertEquals(wide, water.shutColumns().toDouble(), 5.0)
        for (i in 0 until n) assertEquals("column $i", blocks.any { water.across(i) in it }, water.shut[i])
    }

    @Test fun `no water goes into a digit or comes out of one, however the rest is thrown about`() {
        val water = WaterSim().withDigits()
        water.held()
        water.seconds(0.5)
        val before = FloatArray(n)
        val wasShut = BooleanArray(n)
        var checked = 0
        // shaken from side to side, the wrist held at the same roll, so the level stays where the digits are
        water.seconds(6.0) {
            for (i in 0 until n) { before[i] = water.height[i]; wasShut[i] = water.shut[i] }
            if (it % 5 == 0) water.feel(11f * sin(it * WaterSim.DT * 25f), 6f, 7.75f)
            if (it > 0) Unit
            water.step()
            for (i in 0 until n) if (wasShut[i] && water.shut[i]) {
                assertEquals("column $i at step $it", before[i], water.height[i], 0f)
                checked++
            }
        }
        assertTrue("shut columns watched: $checked", checked > 10_000)
        assertTrue("and the open water was thrown about", water.height.maxOf { abs(it) } > 25f)
        assertEquals("all of it is still there", 0.0, water.volume(), 5.0)
    }

    @Test fun `a wave that meets the digits is thrown back, heaps up against them, and splashes off their sides`() {
        var off = 0
        fun flicked(water: WaterSim): Triple<Float, Float, Int> {
            water.held()
            water.seconds(0.12) { water.turn(0f, 0f, 1.5f) }
            water.turn(0f, 0f, 0f)
            // how high the water climbs the far wall when the wave first gets there, how high it stands just before
            // the first digit, and the drops thrown on the way
            var wall = 0f
            var heap = 0f
            var thrown = 0
            val upstream = (blocks[0].start / WaterSim.DX).toInt() - 1
            water.seconds(0.45) {
                wall = maxOf(wall, abs(water.height[n - 1]))
                heap = maxOf(heap, water.height[upstream])
                thrown = maxOf(thrown, water.flying())
                // the drops thrown from beside a digit, wherever they fly to afterwards
                for (drop in water.drops) if (drop.alive && drop.age < WaterSim.DT * 1.5f && water.besideDigit(drop.x)) off++
            }
            return Triple(wall, heap, thrown)
        }
        val (openWall, openHeap, _) = flicked(WaterSim())
        off = 0
        val water = WaterSim().withDigits()
        val (wall, heap, thrown) = flicked(water)
        assertTrue("far wall $wall of $openWall", wall < openWall * 0.75f)
        assertTrue("heap $heap over $openHeap", heap > openHeap + 1.5f)
        assertTrue("drops $thrown, $off of them off a digit's side", thrown >= 2 && off >= 2)
        assertEquals(0.0, water.volume(), 5.0)
    }

    @Test fun `water heaped on one side of the digits drains round them until both sides stand on the same slope`() {
        val water = WaterSim().withDigits()
        water.held()
        water.seconds(0.5)
        water.feel(-2f, 6f, 7.5f) // right side down, a little
        val slope = -2f / 9f
        water.seconds(0.5)
        val first = (blocks[0].start / WaterSim.DX).toInt() - 1
        val lastOpen = (blocks[3].endInclusive / WaterSim.DX).toInt() + 2
        fun apart() = water.height[first] - water.height[lastOpen]
        val wanted = slope * (lastOpen - first) * WaterSim.DX
        assertTrue("not at once: ${apart()} of $wanted", apart() < wanted * 0.6f)
        water.seconds(25.0)
        assertEquals(wanted, apart(), 3f)
        assertEquals(0, water.flying())
    }

    @Test fun `water rising past the time runs in over the digits, and falling again leaves them standing in it`() {
        val water = WaterSim().withDigits()
        water.held()
        water.seconds(1.0)
        assertTrue("round the digits: ${water.shutColumns()}", water.shutColumns() > 50)
        water.feel(0f, -9f, 3.9f) // 12 o'clock tipped right away
        water.seconds(8.0)
        assertTrue("the level is over their tops", water.level < top - 10f)
        assertEquals(0, water.shutColumns())
        assertTrue("and flat: ${water.height.maxOf { abs(it) }}", water.height.maxOf { abs(it) } < 1.5f)
        water.feel(0f, 9.8f, 0f) // stood upright: the level sinks clear of their feet
        water.seconds(8.0)
        assertTrue("level ${water.level}", water.level > foot + 5f)
        assertEquals(0, water.shutColumns())
        water.held()
        water.seconds(8.0)
        assertTrue("round the digits again: ${water.shutColumns()}", water.shutColumns() > 50)
        assertEquals(0.0, water.volume(), 5.0)
    }

    @Test fun `a drop that flies at a digit bounces off it and never gets inside`() {
        val water = WaterSim().withDigits()
        water.feel(0f, 9.8f, 0f) // the level under the digits, so they stand dry
        water.seconds(6.0)
        // one falls on the second digit, one flies at the first from the left, one at the last from the right
        val throws = listOf(Triple((blocks[1].start + blocks[1].endInclusive) / 2f + 6f, top - 120f, 0f), Triple(30f, top + 30f, 260f), Triple(430f, top + 40f, -240f))
        for ((n, thrown) in throws.withIndex()) {
            val drop = water.drops[n]
            drop.alive = true; drop.size = 12f; drop.age = 0f
            drop.x = thrown.first
            drop.y = thrown.second - water.level
            drop.vx = thrown.third; drop.vy = if (thrown.third == 0f) 0f else -60f
            var turned = false
            var steps = 0
            while (drop.alive && steps++ < 1200) {
                val vx = drop.vx; val vy = drop.vy
                water.step()
                if (vx * drop.vx < 0f || (vy > 0f && drop.vy < 0f)) turned = true
                val i = (drop.x / WaterSim.DX).toInt().coerceIn(0, this.n - 1)
                assertTrue("drop $n inside at step $steps", !drop.alive || !water.solidAt(i, water.level + drop.y))
            }
            assertTrue("drop $n bounced", turned)
            assertTrue("drop $n is gone", !drop.alive)
        }
    }

    @Test fun `a late frame is caught up in whole steps, and a very late one is not a storm of missed time`() {
        val water = WaterSim()
        water.run(0.01f)
        assertEquals(2 * WaterSim.DT.toDouble(), water.time, 1e-6)
        water.run(0.01f)
        assertEquals(4 * WaterSim.DT.toDouble(), water.time, 1e-6)
        water.run(60f)
        assertTrue(water.time < 0.13)
    }

    @Test fun `a second of water costs a few milliseconds to work out`() {
        val water = WaterSim()
        water.shaken(2.0) // warm
        val began = System.nanoTime()
        water.shaken(10.0)
        val perFrame = (System.nanoTime() - began) / 1e6 / (10 * 60)
        println("WaterSim: %.4f ms of sums for one frame at 60 a second (4 steps), on this machine".format(perFrame))
        assertTrue("$perFrame ms", perFrame < 2.0)
    }

    @Test fun `a hand in the water sends rings away, holds the water, and a slosh past it splashes`() {
        val water = WaterSim()
        water.held()
        // the second hand at twenty past: it reaches down through the surface on the right
        val hand = WaterSim.Hand(172f).apply { angle = 120f }
        water.hands += hand
        val volume = water.volume()
        water.seconds(3.0) { hand.angle += 6f * WaterSim.DT }
        assertTrue("it meets the surface", !hand.crossing.isNaN() && hand.crossing > 225f)
        val far = (hand.crossing / WaterSim.DX).toInt() - 20
        assertTrue("rings reach ${far}: ${water.height[far]}", (0 until 240).maxOf { water.step(); abs(water.height[far]) } > 0.2f)
        assertTrue(water.height.all { abs(it) < 30f })
        assertEquals(volume, water.volume(), 1.0)
        assertEquals("nothing thrown by a still wrist", 0, water.flying())
        // a lean the other way sends the water rushing past the hand
        var thrown = 0
        water.seconds(2.0) { water.feel(-5f, 6f, 6f); thrown = maxOf(thrown, water.flying()) }
        assertTrue("splashes $thrown", thrown > 0)
    }
}
