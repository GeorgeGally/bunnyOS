package com.bunnyos.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import kotlin.math.abs
import kotlin.math.sqrt

class DayNightTest {
    private val sun = Sun()
    private val globe = Globe()
    private val light = Sunlight()

    private fun utc(s: String) = Instant.parse(s).toEpochMilli()

    private fun sunHeight(lat: Double, lon: Double, at: String): Float {
        light.fall(globe, utc(at))
        globe.place(lat, lon)
        return light.height(globe)
    }

    @Test fun theSunStandsOverTheTropicsAtTheSolsticesAndTheEquatorAtTheEquinoxes() {
        // the moments themselves, from the almanac
        for ((at, lat) in listOf(
            "2026-03-20T14:46:00Z" to 0.0, "2026-06-21T08:24:00Z" to 23.44,
            "2026-09-23T00:05:00Z" to 0.0, "2026-12-21T20:50:00Z" to -23.44,
        )) {
            sun.at(utc(at))
            assertEquals(at, lat, sun.lat, 0.03)
        }
    }

    @Test fun atNoonUtcItIsNearGreenwichByTheEquationOfTime() {
        // sundial minus clock: 16.4 minutes fast in early November, 14.2 slow in mid February
        sun.at(utc("2026-11-03T12:00:00Z")); assertEquals(-16.4 / 4, sun.lon, 0.1)
        sun.at(utc("2026-02-11T12:00:00Z")); assertEquals(14.2 / 4, sun.lon, 0.1)
    }

    @Test fun itGoesWestFifteenDegreesAnHourAndAcrossTheDateLine() {
        for (h in 0 until 48) {
            val from = utc("2026-12-18T00:00:00Z") + h * 3_600_000L
            sun.at(from); val a = sun.lon
            sun.at(from + 3_600_000L)
            assertTrue(sun.lon >= -180 && sun.lon < 180)
            assertEquals(-15f, GlobeMotion.wrap((sun.lon - a).toFloat()), 0.02f)
        }
    }

    @Test fun nightFallsInHongKongWhenTheAlmanacSaysSo() {
        // sunset 17:43 local on 18 December; the drawn edge ignores the air's bending, so allow a few minutes
        globe.look(22.3f, 114.2f)
        assertTrue(sunHeight(22.3, 114.2, "2026-12-18T09:30:00Z") > 0f)
        assertTrue(sunHeight(22.3, 114.2, "2026-12-18T09:50:00Z") < 0f)
    }

    @Test fun thePolesHaveTheirMidsummerDayAndMidwinterNight() {
        globe.look(0f, 0f)
        for (h in 0..23) {
            val at = "2026-12-21T%02d:00:00Z".format(h)
            assertTrue(sunHeight(80.0, 0.0, at) < 0f)
            assertTrue(sunHeight(-80.0, 0.0, at) > 0f)
        }
    }

    @Test fun turningTheGlobeCarriesTheNightWithTheGround() {
        val places = listOf(51.5 to -0.1, 22.3 to 114.2, 40.7 to -74.0, -33.9 to 151.2, 80.0 to 0.0)
        val at = "2026-12-18T10:25:00Z"
        globe.look(0f, 0f)
        val before = places.map { (lat, lon) -> sunHeight(lat, lon, at) }
        for (tilt in listOf(-55f, 0f, 30f, 55f)) for (turn in -180..180 step 30) {
            globe.look(tilt, turn.toFloat())
            places.forEachIndexed { i, (lat, lon) -> assertEquals(before[i], sunHeight(lat, lon, at), 1e-4f) }
        }
    }

    @Test fun theDrawnEdgeIsWhereTheSunIsOnTheHorizon() {
        val at = utc("2026-12-18T10:25:00Z")
        for (tilt in listOf(-40f, 0f, 22f)) for (turn in -180 until 180 step 20) {
            globe.look(tilt, turn.toFloat())
            light.fall(globe, at)
            val across = sqrt(light.x * light.x + light.y * light.y)
            if (across < 1e-3f) continue
            for (i in -9..9) {
                // a point on the ellipse, in the turned frame the shade is drawn in: the sun to the right
                val v = i / 10f
                val u = light.edge * sqrt(1 - v * v)
                val toward = sqrt((1 - u * u - v * v).coerceAtLeast(0f))
                assertEquals(0f, u * across + toward * light.z, 2e-3f)
                // and a step towards the sun is day, away from it night
                for (step in listOf(0.05f, -0.05f)) {
                    val p = u + step
                    if (p * p + v * v >= 1f) continue
                    val height = p * across + sqrt(1 - p * p - v * v) * light.z
                    assertTrue(height * step > 0f && abs(height) < 1f)
                }
            }
        }
    }
}
