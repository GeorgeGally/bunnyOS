package com.bunnyos.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlobeTimelineTest {
    @Test fun spinsForeverWithoutAFix() {
        assertEquals(0f, GlobeTimeline.zoom(100f, -1f), 0f)
        assertFalse(GlobeTimeline.finished(100f, -1f))
    }

    @Test fun aKnownFixStillSpinsFirstThenTakesAboutFourSeconds() {
        val end = GlobeTimeline.zoomStart(0f) + GlobeTimeline.ZOOM + GlobeTimeline.HOLD + GlobeTimeline.FADE
        assertTrue(end in 3.5f..4.2f)
        assertEquals(0f, GlobeTimeline.zoom(GlobeTimeline.MIN_SPIN, 0f), 0f)
        assertEquals(1f, GlobeTimeline.opacity(end - GlobeTimeline.FADE - 0.01f, 0f), 0f)
        assertTrue(GlobeTimeline.finished(end, 0f))
    }

    @Test fun aLateFixZoomsFromWhenItArrives() {
        assertEquals(7f, GlobeTimeline.zoomStart(7f), 0f)
        assertEquals(0.5f, GlobeTimeline.zoom(7f + GlobeTimeline.ZOOM / 2f, 7f), 1e-5f)
    }

    @Test fun turnStartsAtTheIdleRateAndStopsOnTheTarget() {
        val total = GlobeTimeline.sweep(10f, 139.7f)
        assertTrue(total in 150f..510f)
        assertEquals(0f, GlobeTimeline.turned(0f, total), 1e-4f)
        assertEquals(total, GlobeTimeline.turned(1f, total), 1e-3f)
        val eps = 1e-3f
        val rate = (GlobeTimeline.turned(eps, total) - GlobeTimeline.turned(0f, total)) / (eps * GlobeTimeline.ZOOM)
        assertEquals(GlobeTimeline.SPIN, rate, 0.5f)
        var last = 0f
        for (i in 1..100) { val v = GlobeTimeline.turned(i / 100f, total); assertTrue(v >= last); last = v }
        // after the turn the camera faces the target longitude
        assertEquals(139.7f, GlobeTimeline.wrap(10f - total), 1e-3f)
    }
}
