package com.bunnyos.heart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PulseTest {
    // SensorManager.SENSOR_STATUS_*: the unit-test android.jar inlines these constants
    private val noContact = -1
    private val high = 3

    @Test fun offTheWristSaysSoThenReadsOncePutOn() {
        // what a Pixel Watch 2 on its cable sends: off-body 0, then one no-contact heart event and silence
        var p = Pulse().wrist(0f).heart(0f, noContact)
        assertTrue(p.offWrist)
        assertNull(p.beats)

        p = p.wrist(1f)
        assertFalse(p.offWrist)
        p = p.heart(72.4f, high)
        assertEquals(72, p.beats)

        // with no off-body sensor, no contact alone tells it
        assertTrue(Pulse().heart(0f, noContact).offWrist)
        assertFalse(Pulse().heart(0f, noContact).heart(70f, high).offWrist)
    }
}
