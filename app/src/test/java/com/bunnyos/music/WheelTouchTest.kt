package com.bunnyos.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WheelTouchTest {
    private val last = 168
    private fun WheelTouch.run(seconds: Float = 10f) { repeat((seconds * 60).toInt()) { update(1 / 60f, last) } }

    @Test fun `the wheel goes with the finger and a slow let-go does not push it`() {
        val w = WheelTouch().apply { grab(20f) }
        repeat(10) { w.drag(0.3f, last) }
        assertEquals(23f, w.x, 1e-3f)
        assertFalse(w.release(0.5f, last))
        assertFalse(w.moving)
    }

    @Test fun `a flick runs on at the finger's speed, slows down and stops on a song`() {
        val w = WheelTouch().apply { grab(20f); release(20f, last) }
        val start = w.x
        w.update(1 / 60f, last)
        assertEquals("starts at the speed of the finger", 20f, (w.x - start) * 60, 1.5f)
        w.run()
        assertFalse(w.moving)
        assertEquals(32f, w.x, 0.011f)
    }

    @Test fun `a flick stops at the ends without leaving the songs`() {
        val w = WheelTouch().apply { grab(3f) }
        assertFalse(w.release(-40f, last))
        w.run()
        assertEquals(0f, w.x, 0f)
        w.grab(last - 2f); w.release(40f, last); w.run()
        assertEquals(last.toFloat(), w.x, 0f)
    }

    @Test fun `only a pull that begins at an end and goes well past it leaves the songs`() {
        val w = WheelTouch().apply { grab(0f) }
        repeat(12) { w.drag(-0.1f, last) }
        assertTrue("it gives less past the end", w.x > -0.6f)
        assertTrue(w.release(0f, last))
        w.grab(4f); repeat(60) { w.drag(-0.1f, last) }
        assertTrue(w.x < 0f)
        assertFalse(w.release(0f, last))
    }

    @Test fun `a touch catches a running wheel`() {
        val w = WheelTouch().apply { grab(20f); release(30f, last); run(0.2f) }
        assertTrue(w.moving)
        val at = w.x
        w.grab(at); w.run(1f)
        assertEquals(at, w.x, 0f)
    }
}
