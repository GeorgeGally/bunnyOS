package com.bunnyos.pages

import org.junit.Assert.assertEquals
import org.junit.Test

class LoopTest {
    @Test fun distanceWrapsTheShortWay() {
        assertEquals(0f, Loop.distance(0, 0f, 4), 1e-5f)
        assertEquals(1f, Loop.distance(1, 0f, 4), 1e-5f)
        assertEquals(-1f, Loop.distance(3, 0f, 4), 1e-5f) // the last page sits just above the first
        // going forward from the last page (goal 3 -> 4), the first page comes up from below
        assertEquals(0.5f, Loop.distance(0, 3.5f, 4), 1e-5f)
        assertEquals(-0.5f, Loop.distance(3, 3.5f, 4), 1e-5f)
        // negative goals work the same
        assertEquals(0.5f, Loop.distance(2, -2.5f, 4), 1e-5f)
    }

    @Test fun twoPagesStillSlideBothWays() {
        assertEquals(-0.5f, Loop.distance(0, 0.5f, 2), 1e-5f)
        assertEquals(0.5f, Loop.distance(1, 0.5f, 2), 1e-5f)
        assertEquals(0.5f, Loop.distance(0, 1.5f, 2), 1e-5f)
    }

    @Test fun nearestGoalMovesTheShortWay() {
        assertEquals(3, Loop.nearest(4, 3, 4)) // goal 4 shows page 0; page 3 is one step back
        assertEquals(5, Loop.nearest(4, 1, 4))
        assertEquals(10, Loop.nearest(10, 1, 3))
        assertEquals(-1, Loop.nearest(0, 2, 3))
    }
}
