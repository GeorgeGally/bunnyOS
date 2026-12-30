package com.bunnyos.location

import com.bunnyos.face.ClockDial
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

class WalkTest {
    private val lat0 = -8.62
    private val lon0 = 115.11
    private fun WalkTrack.walk(x: Double, y: Double, at: Long, acc: Float = 5f, now: Long = at) = onFix(
        lat0 + y / WalkTrack.METRES_PER_DEGREE,
        lon0 + x / (WalkTrack.METRES_PER_DEGREE * cos(Math.toRadians(lat0))), acc, at, now)

    @Test fun vagueAndOldFixesNeverStartALine() {
        val t = WalkTrack()
        assertFalse(t.walk(0.0, 0.0, 1_000, acc = 60f)) // Wi-Fi indoors, as the real watch reports it
        assertFalse(t.walk(0.0, 0.0, 1_000, now = 60_000)) // yesterday's remembered position
        assertNull(t.here)
        assertNull(t.heardAt)
        assertTrue(t.walk(0.0, 0.0, 61_000, acc = 30f)) // GPS under trees
        assertEquals(1, t.points.size)
    }

    @Test fun aStraightWalkMeasuresItsLength() {
        val t = WalkTrack()
        for (s in 0..400) t.walk(s * 1.25, 0.0, s * 1000L)
        assertEquals(500f, t.metres, 10f)
        assertEquals(500f, t.here!![0], 6f)
    }

    @Test fun standingStillDoesNotScribble() {
        val t = WalkTrack(); val r = Random(4)
        for (s in 0..600) t.walk(r.nextGaussian() * 2, r.nextGaussian() * 2, s * 1000L, acc = 8f)
        assertTrue("walked ${t.metres}", t.metres < 25f)
    }

    @Test fun theSameMomentFromTwoProvidersCountsOnce() {
        val t = WalkTrack()
        t.walk(0.0, 0.0, 1_000)
        assertTrue(t.walk(2.0, 0.0, 2_000))
        assertFalse(t.walk(2.0, 0.0, 2_000))
        assertFalse(t.walk(1.0, 0.0, 1_500))
    }

    @Test fun oneWildFixIsIgnoredButARealMoveIsFollowed() {
        val t = WalkTrack()
        for (s in 0..5) t.walk(s.toDouble(), 0.0, s * 1000L)
        assertFalse(t.walk(900.0, 0.0, 6_000))
        assertTrue(t.walk(7.0, 0.0, 7_000))
        assertTrue(t.metres < 10f)
        assertFalse(t.walk(900.0, 0.0, 8_000))
        assertTrue(t.walk(901.0, 0.0, 9_000))
        assertEquals(901f, t.here!![0], 1f)
    }

    @Test fun clearStartsAgainFromWhereYouAre() {
        val t = WalkTrack()
        for (s in 0..60) t.walk(s * 1.4, 0.0, s * 1000L)
        t.clear()
        assertEquals(0f, t.metres, 0f)
        t.walk(90.0, 0.0, 61_000)
        assertEquals(0f, t.here!![0], 0f)
    }

    private fun assertInside(points: List<FloatArray>, x: Float, y: Float, scale: Float, slack: Float) {
        for (p in points) {
            assertTrue(abs(p[0] - x) / scale <= WalkCamera.HALF_W + slack)
            assertTrue(abs(p[1] - y) / scale <= WalkCamera.HALF_H + slack)
        }
    }

    @Test fun everyShapeFitsInsideTheRoundDial() {
        assertTrue(hypot(WalkCamera.HALF_W, WalkCamera.HALF_H) < 0.9f)
        for ((w, h) in listOf(20f to 5f, 500f to 40f, 40f to 500f, 3000f to 2000f)) {
            val line = (0..40).map { floatArrayOf(700f + w * it / 40f, -300f + h * sin(it / 40f * PI.toFloat())) }
            val v = WalkCamera.fit(line, null)
            assertInside(line, v.x, v.y, v.metresPerRadius, 0.001f)
        }
    }

    @Test fun aShortWalkStaysZoomedInAndALongOneZoomsOut() {
        fun span(m: Float) = WalkCamera.fit(listOf(floatArrayOf(0f, 0f), floatArrayOf(0f, m)), null).metresPerRadius
        assertEquals(span(0f), span(20f), 0.001f)
        assertTrue(span(500f) > span(20f) * 10)
        assertEquals(6f, span(3000f) / span(500f), 0.01f)
    }

    @Test fun theCameraGlidesWithoutJumpsAndTheLineNeverLeavesTheArea() {
        val t = WalkTrack(); val cam = WalkCamera()
        for (s in 0..2000) {
            t.walk(s * 1.5 * cos(s / 900.0), s * 1.5 * sin(s / 900.0), s * 1000L)
            for (f in 0 until 30) {
                val before = cam.metresPerRadius
                cam.step(1 / 30f, WalkCamera.fit(t.points, t.here))
                if (before > 0f) assertTrue(cam.metresPerRadius / before < 1.03f)
            }
            if (s % 20 == 0) assertInside(t.points, cam.x, cam.y, cam.metresPerRadius, 0.03f)
        }
    }

    @Test fun aWalkFoundAgainAfterASleepGlidesToFit() {
        val cam = WalkCamera()
        cam.step(0f, WalkView(0f, 0f, 30f))
        val far = WalkView(400f, 0f, 900f)
        cam.step(1 / 60f, far)
        assertTrue(cam.metresPerRadius < 37f)
        repeat(240) { cam.step(1 / 60f, far) }
        assertEquals(900f, cam.metresPerRadius, 5f)
    }

    @Test fun theLineStaysReadable() {
        for (m in listOf(1f, 35f, 700f, 4000f, 1e6f)) assertTrue(WalkCamera.lineWidth(m) in 0.037f..0.056f)
    }

    @Test fun theCameraButtonSavesAndHasRoomAboveIt() {
        val scene = DrawScene(ClockDial())
        val r = 227f
        val y = r + r * DrawScene.BTN_Y
        // reset, the camera in the middle, and the album of kept drawings
        assertEquals(DrawScene.RESET, scene.hit(r - r * DrawScene.BTN_X, y, 2 * r, true))
        assertEquals(DrawScene.SAVE, scene.hit(r, y, 2 * r, true))
        assertEquals(DrawScene.ALBUM, scene.hit(r + r * DrawScene.BTN_X, y, 2 * r, true))
        // the buttons' touch areas do not overlap
        assertTrue(DrawScene.BTN_X > 2 * DrawScene.BTN_R * 1.35f)
        val lowestInk = DrawScene.AREA_Y + WalkCamera.HALF_H + DrawScene.BEAD_R
        assertTrue(DrawScene.BTN_Y - DrawScene.BTN_R - lowestInk >= DrawScene.BTN_R)
        assertTrue(hypot(DrawScene.BTN_X, DrawScene.BTN_Y) + DrawScene.BTN_R < 0.9f)
    }
}
