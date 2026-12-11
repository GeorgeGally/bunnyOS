package com.bunnyos.orbit

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class OrbitPhysicsTest {
    @Test fun `tilting right collects all five balls on the right`() {
        val orbit = OrbitPhysics()
        repeat(2400) { orbit.advance(1.0 / 120, 1.0, 0.0) }
        assertEquals(5, orbit.angles.size)
        orbit.angles.forEach { assertTrue("Ball should settle on the right", cos(it) > 0.75) }
    }

    @Test fun `tilting down collects balls at the bottom`() {
        val orbit = OrbitPhysics()
        repeat(2400) { orbit.advance(1.0 / 120, 0.0, 1.0) }
        orbit.angles.forEach { assertTrue("Ball should settle at the bottom", sin(it) > 0.75) }
    }

    @Test fun `balls never overlap even while rolling across the seam`() {
        val orbit = OrbitPhysics()
        repeat(6000) { frame ->
            val direction = frame / 100.0
            orbit.advance(1.0 / 60, cos(direction), sin(direction))
            val angles = orbit.angles
            for (i in angles.indices) {
                val next = if (i == angles.lastIndex) angles[0] + 2 * PI else angles[i + 1]
                assertTrue("Balls $i and next overlap", next - angles[i] >= OrbitPhysics.BALL_GAP - 0.0001)
            }
        }
    }

    @Test fun `frame rates produce the same trajectory`() {
        val slow = OrbitPhysics()
        val fast = OrbitPhysics()
        repeat(120) { slow.advance(1.0 / 30, 0.6, 0.3) }
        repeat(480) { fast.advance(1.0 / 120, 0.6, 0.3) }
        slow.angles.zip(fast.angles).forEach { (a, b) -> assertEquals(a, b, 0.00001) }
    }

    @Test fun `screen gravity follows display rotation`() {
        assertEquals(ScreenGravity(-2f, -3f), screenGravity(2f, -3f, 0))
        assertEquals(ScreenGravity(3f, -2f), screenGravity(2f, -3f, 1))
        assertEquals(ScreenGravity(2f, 3f), screenGravity(2f, -3f, 2))
        assertEquals(ScreenGravity(-3f, 2f), screenGravity(2f, -3f, 3))
    }
}
