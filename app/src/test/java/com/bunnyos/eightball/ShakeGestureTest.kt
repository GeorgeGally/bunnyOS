package com.bunnyos.eightball

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShakeGestureTest {
    @Test fun oneAnswerPerShakeUntilTheWatchSettles() {
        val shake = ShakeGesture()
        fun sample(ms: Int, x: Float, z: Float) = shake.sample(ms * 1_000_000L, x, 0f, z)

        assertFalse(sample(0, 0f, 9.8f))
        assertFalse(sample(400, 9.8f, 0f))
        assertFalse(sample(450, 14f, 0f))
        assertTrue(sample(500, 19f, 0f))
        assertFalse(sample(520, -24f, 0f))
        assertFalse(sample(600, 0f, 9.8f))
        assertFalse(sample(770, -24f, 0f))
        assertFalse(sample(900, 0f, 9.8f))
        assertFalse(sample(1300, 0f, 9.8f))
        assertTrue(sample(1400, 0f, -19f))
    }
}
