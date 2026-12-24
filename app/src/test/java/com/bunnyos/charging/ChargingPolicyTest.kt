package com.bunnyos.charging

import android.media.AudioAttributes
import android.media.AudioManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale

class ChargingPolicyTest {
    @Test fun showsWhilePluggedUntilLeftOrRinging() {
        assertTrue(ChargingPolicy.shouldShow(plugged = true, dismissedThisCharge = false, ringing = false))
        assertFalse(ChargingPolicy.shouldShow(plugged = false, dismissedThisCharge = false, ringing = false))
        assertFalse(ChargingPolicy.shouldShow(plugged = true, dismissedThisCharge = true, ringing = false))
        assertFalse(ChargingPolicy.shouldShow(plugged = true, dismissedThisCharge = false, ringing = true))
    }

    @Test fun aTapLightsTheClockInsteadOfReplacingIt() {
        val night = ChargingPolicy.glow(awake = true, tapped = false)
        val lit = ChargingPolicy.glow(awake = true, tapped = true)
        assertEquals(ChargingPolicy.Glow.NIGHT, night)
        // Every part of the clock is still there after the tap, and brighter than before it.
        assertTrue(lit.time > night.time && lit.detail > night.detail)
        // The watch's own brightness, never forced to full.
        assertTrue(lit.window < 0f)
        assertEquals(ChargingPolicy.Glow.NIGHT, ChargingPolicy.glow(awake = false, tapped = true))
    }

    @Test fun withTheScreenOffATapGoesThroughToTheWatchSoItWakes() {
        val shown = android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        val untouchable = android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        val asleep = ChargingPolicy.windowFlags(shown, awake = false)
        assertEquals(untouchable, asleep and untouchable)
        assertEquals("nothing else changes", shown, asleep and untouchable.inv())
        assertEquals("awake again, it takes taps again", shown, ChargingPolicy.windowFlags(asleep, awake = true))
        // shown on the plug-in with the screen turned on: as the screen goes off the window must not turn it back on
        val woken = shown or android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
        assertEquals(0, ChargingPolicy.windowFlags(woken, awake = false) and android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
    }

    @Test fun alarmsAndCallsRingButMusicDoesNot() {
        val normal = AudioManager.MODE_NORMAL
        assertTrue(ChargingPolicy.isRinging(listOf(AudioAttributes.USAGE_MEDIA, AudioAttributes.USAGE_ALARM), normal))
        assertTrue(ChargingPolicy.isRinging(listOf(AudioAttributes.USAGE_NOTIFICATION_RINGTONE), normal))
        assertTrue(ChargingPolicy.isRinging(emptyList(), AudioManager.MODE_IN_CALL))
        assertFalse(ChargingPolicy.isRinging(listOf(AudioAttributes.USAGE_MEDIA, AudioAttributes.USAGE_NOTIFICATION), normal))
        assertFalse(ChargingPolicy.isRinging(emptyList(), normal))
    }

    @Test fun recognisesOnlyGoogleChargingScreen() {
        assertTrue(ChargingPolicy.isGoogleChargingScreen(ChargingPolicy.GOOGLE_PACKAGE, ChargingPolicy.GOOGLE_CHARGING))
        assertFalse(ChargingPolicy.isGoogleChargingScreen(ChargingPolicy.GOOGLE_PACKAGE, "RecentsActivity"))
        assertFalse(ChargingPolicy.isGoogleChargingScreen(null, null))
    }

    @Test fun clockRespectsTwelveAndTwentyFourHour() {
        assertEquals("00", ChargingPolicy.hourText(0, true))
        assertEquals("12", ChargingPolicy.hourText(0, false))
        assertEquals("9", ChargingPolicy.hourText(21, false))
        assertEquals("PM", ChargingPolicy.meridiem(21, false))
        assertNull(ChargingPolicy.meridiem(21, true))
    }

    @Test fun driftStaysInsideTheBoxAndMoves() {
        val points = (0..3000 step 7).map { ChargingPolicy.drift(it.toDouble()) }
        assertTrue(points.all { it.first in -1f..1f && it.second in -1f..1f })
        assertTrue(points.maxOf { it.first } > .5f && points.minOf { it.first } < -.5f)
    }

    @Test fun moonAndStarsFillWithTheCharge() {
        assertEquals(0, ChargingPolicy.starsLit(9))
        assertEquals(1, ChargingPolicy.starsLit(10))
        assertEquals(7, ChargingPolicy.starsLit(79))
        assertEquals(ChargingPolicy.STARS.size, ChargingPolicy.starsLit(100))
        assertEquals(.5f, ChargingPolicy.moonLit(50), 0f)
        assertEquals(1f, ChargingPolicy.moonLit(100), 0f)
        assertTrue(ChargingPolicy.moonLit(0) > 0f)
        assertTrue((0..100).zipWithNext().all { (a, b) -> ChargingPolicy.moonLit(a) <= ChargingPolicy.moonLit(b) })
    }

    @Test fun starsStayOnTheRoundDialClearOfTheMoon() {
        // Largest drift is .045 of the width either way, on both axes at once.
        val reach = .045 * kotlin.math.sqrt(2.0)
        for (star in ChargingPolicy.STARS) {
            val fromCentre = kotlin.math.hypot(star.x - .5, star.y - .5)
            assertTrue(fromCentre + star.size + reach < .5)
            assertTrue(kotlin.math.hypot(star.x - .5, star.y - .215) > .125 + star.size + .02)
        }
    }

    @Test fun twinkleAndSnoreStayGentle() {
        for (star in ChargingPolicy.STARS.indices) for (s in 0..600) assertTrue(ChargingPolicy.twinkle(star, s.toDouble()) in .43f..1.001f)
        assertEquals(listOf(0, 1, 2, 3, 0), (40L..44L).map(ChargingPolicy::snores))
    }

    @Test fun alarmShownOnlyWithinADay() {
        val zone = ZoneOffset.UTC
        val now = Instant.parse("2026-12-18T22:00:00Z")
        assertEquals("07:30", ChargingPolicy.alarmText(Instant.parse("2026-12-19T07:30:00Z").toEpochMilli(), now, zone, true))
        assertEquals("7:30 AM", ChargingPolicy.alarmText(Instant.parse("2026-12-19T07:30:00Z").toEpochMilli(), now, zone, false))
        assertNull(ChargingPolicy.alarmText(Instant.parse("2026-12-21T07:30:00Z").toEpochMilli(), now, zone, true))
        assertNull(ChargingPolicy.alarmText(0, now, zone, true))
    }

    @Test fun dateAndDimming() {
        assertEquals("Fri 18 Dec", ChargingPolicy.dateText(LocalDate.of(2026, 12, 18), Locale.ENGLISH))
        assertEquals(0xff40607f.toInt(), ChargingPolicy.dim(0xff80c0ff.toInt(), .5f))
        assertEquals(0xff000000.toInt(), ChargingPolicy.dim(0xffffffff.toInt(), 0f))
    }
}
