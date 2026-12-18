package com.bunnyos.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class HopSoundsTest {
    private val tunes = mapOf(
        "hop" to HopSounds.Tunes.hop(),
        "heart" to HopSounds.Tunes.heart(),
        "cheer" to HopSounds.Tunes.cheer(),
        "splash" to HopSounds.Tunes.splash(),
        "squelch" to HopSounds.Tunes.squelch(),
        "boop" to HopSounds.Tunes.boop(),
        "boing" to HopSounds.Tunes.boing(),
        "ribbit" to HopSounds.Tunes.ribbit(),
        "rustle" to HopSounds.Tunes.rustle(),
    )

    @Test
    fun everySoundIsShortSoftAndEndsInSilence() {
        for ((name, pcm) in tunes) {
            val seconds = pcm.size / HopSounds.Tunes.RATE.toFloat()
            assertTrue("$name lasts $seconds s", seconds in 0.1f..1f)
            val peak = pcm.maxOf { abs(it.toInt()) }
            assertTrue("$name peaks at $peak", peak in 8000..(Short.MAX_VALUE * 0.6f).toInt())
            assertEquals("$name ends silent", 0, pcm.last().toInt())
            assertTrue("$name starts without a click", abs(pcm.first().toInt()) < 400)
        }
    }
}
