package com.bunnyos.faces

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class FishRideTest {
    @Test fun `leaned the fish goes with the water and stays in it, and levelled it all comes to rest at home`() {
        val sim = WaterSim()
        val fish = FishRide(sim)
        val water = sim.volume()
        fun run(seconds: Float, x: Float, y: Float, z: Float) {
            repeat((seconds * 60).toInt()) {
                sim.feel(x, y, z)
                sim.run(1f / 60f)
                fish.step(1f / 60f)
                // the top of the fish, fin and all, is never out of the water over it
                assertTrue("${fish.y} under ${fish.surfaceOver()}", 252f + fish.y > fish.surfaceOver())
            }
        }
        // the left side of the watch down (+x): the water runs to the left and so does the fish
        run(4f, 5f, 6f, 6f)
        assertTrue("${fish.x}", fish.x < -10f)
        assertTrue("tilted with the surface: ${fish.angle}", abs(fish.angle) > 3f)
        // and the right side down sends it the other way
        run(4f, -5f, 6f, 6f)
        assertTrue("${fish.x}", fish.x > 10f)
        // held level, as a wrist is to read it
        run(30f, 0f, 6f, 7.75f)
        assertEquals(0f, fish.x, 3f)
        assertEquals(0f, fish.speed, 1f)
        assertEquals(0f, fish.angle, 1f)
        assertEquals("no water made or lost", water, sim.volume(), 1e-3 * 450 * 10)
    }
}
