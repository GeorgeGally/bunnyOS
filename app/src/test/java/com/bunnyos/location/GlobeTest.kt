package com.bunnyos.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sqrt

class GlobeTest {
    private val globe = Globe()

    private fun assertAt(x: Float, y: Float, z: Float) {
        assertEquals(x, globe.x, 1e-5f)
        assertEquals(y, globe.y, 1e-5f)
        assertEquals(z, globe.z, 1e-5f)
    }

    private fun GlobeMotion.run(seconds: Float) { repeat((seconds / 0.02f + 0.5f).toInt()) { step(0.02f) } }

    // projection

    @Test fun thePlaceItLooksAtIsInTheMiddleFacingUs() {
        for ((lat, lon) in listOf(0.0 to 0.0, 22.2783 to 114.1747, -33.87 to 151.2, 64.1 to -21.9, 10.0 to 180.0)) {
            globe.look(lat.toFloat(), lon.toFloat())
            globe.place(lat, lon)
            assertAt(0f, 0f, 1f)
        }
    }

    @Test fun eastIsRightAndNorthIsUp() {
        globe.look(0f, 0f)
        globe.place(0.0, 90.0); assertAt(1f, 0f, 0f)
        globe.place(0.0, -30.0); assertAt(-0.5f, 0f, sqrt(0.75f))
        globe.place(90.0, 0.0); assertAt(0f, 1f, 0f)
        globe.place(0.0, 180.0); assertAt(0f, 0f, -1f)
    }

    @Test fun tiltingNorthBringsThePoleTowardsUs() {
        globe.look(30f, 45f)
        globe.place(90.0, 0.0)
        assertAt(0f, sqrt(0.75f), 0.5f)
    }

    @Test fun landIsCutOffAtTheHorizonFromEverySide() {
        val trace = Trace()
        val disc = (PI * Outline.RIM * Outline.RIM).toFloat()
        var lat = -55f
        while (lat <= 55f) {
            for (lon in -180 until 180 step 3) {
                globe.look(lat, lon.toFloat())
                for (land in WorldShapes.lands + WorldShapes.ice) for (outline in land) {
                    outline.project(globe, trace)
                    val area = trace.area() + if (trace.inverted) disc else 0f
                    // never inside out: no landmass fills most of the view, or less than none of it
                    assertTrue("$lat $lon $area", area > -0.05f && area < 0.65f * disc)
                }
            }
            lat += 11f
        }
    }

    // zoom

    @Test fun neverZoomsByItself() {
        val m = GlobeMotion()
        m.run(1f)
        m.place(22.3, 114.2)
        m.run(60f)
        assertFalse(m.zoomedIn)
        assertEquals(0f, m.zoom, 0f)
    }

    @Test fun aTapBeforeThereIsAPositionDoesNothing() {
        val m = GlobeMotion()
        assertFalse(m.tap())
        m.run(1f)
        assertEquals(0f, m.zoom, 0f)
    }

    @Test fun aTapZoomsInOnThePositionAndTheNextComesBackOut() {
        val m = GlobeMotion()
        m.place(22.3, 114.2)
        m.grab(); m.drag(2f, 0.5f); m.release(0f, 0f)
        assertTrue(m.tap())
        m.run(0.2f)
        assertTrue(m.zoom in 0.4f..0.6f)
        m.run(0.24f)
        assertEquals(1f, m.zoom, 0f)
        assertEquals(22.3f, m.lat, 1e-3f)
        assertEquals(114.2f, m.lon, 1e-3f)
        m.run(30f)
        assertTrue(m.zoomedIn)
        assertTrue(m.tap())
        m.run(0.44f)
        assertEquals(0f, m.zoom, 0f)
        assertTrue(m.turnable)
    }

    @Test fun aSecondTapOnTheWayInTurnsBack() {
        val m = GlobeMotion()
        m.place(22.3, 114.2)
        m.tap(); m.run(0.2f); m.tap(); m.run(0.24f)
        assertEquals(0f, m.zoom, 0f)
    }

    @Test fun zoomingAcrossTheDateLineGoesTheShortWay() {
        val m = GlobeMotion()
        m.place(0.0, 170.0)
        m.grab(); m.drag(-0.5f, 0f); m.release(0f, 0f)
        assertTrue(m.lon < 0f)
        m.tap()
        repeat(30) { m.step(0.02f); assertTrue(abs(m.lon) > 150f) }
        assertEquals(170f, m.lon, 1e-3f)
    }

    // turning

    @Test fun opensOnAKnownPositionAndTurnsToALateOne() {
        val known = GlobeMotion()
        known.place(22.3, 114.2)
        assertEquals(114.2f, known.lon, 1e-3f)
        val late = GlobeMotion()
        late.run(3f)
        late.place(22.3, 114.2)
        assertTrue(abs(late.lon - 114.2f) > 20f)
        late.run(1.3f)
        assertEquals(114.2f, late.lon, 1e-3f)
        assertEquals(22.3f, late.lat, 1e-3f)
    }

    @Test fun aPositionThatJumpsFarAwayIsFacedAgainButASmallStepIsNot() {
        val m = GlobeMotion()
        m.place(22.3, 114.2)
        m.run(10f)
        val drifted = m.lon
        m.place(22.31, 114.21)
        m.step(0.02f)
        assertEquals(drifted, m.lon, 0.5f)
        m.place(49.3, -123.1)
        m.run(1.3f)
        assertEquals(-123.1f, m.lon, 1e-3f)
    }

    @Test fun aFingerIsNotOverruledByALatePosition() {
        val m = GlobeMotion()
        m.run(1f)
        m.grab(); m.drag(-1f, 0f)
        val lon = m.lon
        m.place(22.3, 114.2)
        m.run(1f)
        assertEquals(lon, m.lon, 0f)
    }

    @Test fun theGroundFollowsTheFingerAndTheTiltIsLimited() {
        val m = GlobeMotion()
        val lon = m.lon
        m.grab()
        m.drag(0.1f, 0f)
        assertTrue(m.lon < lon)
        m.drag(0f, 9f)
        assertEquals(GlobeMotion.MAX_TILT, m.lat, 0f)
        m.drag(0f, -9f)
        assertEquals(-GlobeMotion.MAX_TILT, m.lat, 0f)
    }

    @Test fun itCoastsBothWaysThenGoesBackToDrifting() {
        for (dir in listOf(1f, -1f)) {
            val m = GlobeMotion()
            m.grab(); m.release(dir * 2f, 0f)
            val a = m.lon
            m.run(0.1f)
            assertTrue(GlobeMotion.wrap(m.lon - a) * dir < -5f)
            m.run(10f)
            val b = m.lon
            m.run(1f)
            assertEquals(-GlobeMotion.DRIFT, GlobeMotion.wrap(m.lon - b), 0.1f)
        }
    }

    @Test fun calmKeepsItStillAndZoomsAtOnce() {
        val m = GlobeMotion()
        m.place(22.3, 114.2)
        repeat(500) { m.step(0.02f, calm = true) }
        assertEquals(114.2f, m.lon, 1e-3f)
        m.tap(); m.step(0.02f, calm = true)
        assertEquals(1f, m.zoom, 0f)
    }

    // words

    @Test fun cloudsLagBehindATurnThenCatchUpAndYouAreHereFades() {
        val m = GlobeMotion()
        m.grab(); m.drag(1f, 0f); m.step(0.02f)
        // turned about 57 degrees: the clouds hold back by part of it, never all of it
        assertTrue(m.cloudLon > 5f && m.cloudLon <= GlobeMotion.CLOUD_SLIP)
        m.release(0f, 0f); m.run(10f)
        // back to the small steady lag of the slow drift
        assertTrue(abs(m.cloudLon) < 3f)

        assertEquals(0f, m.here, 0f)
        m.place(10.0, 20.0); m.run(1f)
        assertEquals(1f, m.here, 0f)
        m.run(4f)
        assertEquals(0f, m.here, 0f)
    }

    @Test fun positionsInWords() {
        assertEquals("22.2783° N", GlobeWords.latitude(22.2783))
        assertEquals("33.8700° S", GlobeWords.latitude(-33.87))
        assertEquals("0.1276° W", GlobeWords.longitude(-0.1276))
        assertEquals("Your GPS", GlobeWords.SOURCE)
    }
}
