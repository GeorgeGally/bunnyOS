package com.bunnyos.voice

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WarmGateTest {
    @Test fun oneWarmUpPerWindow() {
        val g = WarmGate(30_000)
        assertTrue(g.allow(0))
        assertFalse(g.allow(29_999))
        assertTrue(g.allow(30_000))
        assertFalse(g.allow(31_000))
    }
}
