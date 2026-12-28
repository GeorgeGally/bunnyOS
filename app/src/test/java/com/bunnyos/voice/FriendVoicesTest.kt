package com.bunnyos.voice

import com.bunnyos.friends.Animal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FriendVoicesTest {
    @Test fun everyFriendHasADistinctVoice() {
        val voices = Animal.entries.map { FriendVoices.of(it) }
        assertEquals(Animal.entries.size, voices.map { it.pitch to it.rate }.toSet().size)
        assertTrue(voices.all { it.pitch in 1f..1.25f && it.rate in .7f..1.3f })
    }

    /** The gateway's voice for each Friend, as companion/bunnyvoice/speech.mjs has it. */
    private val gateway = Regex("""\n  (\w+): +\{ voice: '(\w+)', +speed: ([0-9.]+)""")
        .findAll(java.io.File("../companion/bunnyvoice/speech.mjs").readText())
        .associate { it.groupValues[1] to (it.groupValues[2] to it.groupValues[3].toDouble()) }

    @Test fun friendsWhoShareAGatewayVoiceSoundFarApartOnTheWatch() {
        assertEquals(Animal.entries.map { VoiceWorld.slug(it.name) }.toSet(), gateway.keys)
        val voices = Animal.entries.associateWith { FriendVoices.of(it) }
        // small and young, never a grown-up: always higher, never chipmunk-fast
        assertTrue(voices.values.all { it.lift in 1.05..1.2 })
        for ((a, va) in voices) for ((b, vb) in voices) {
            if (a >= b || gateway.getValue(VoiceWorld.slug(a.name)).first != gateway.getValue(VoiceWorld.slug(b.name)).first) continue
            // apart by ear, gently: near a semitone or more
            assertTrue("$a $b", kotlin.math.abs(va.lift / vb.lift - 1) >= .045)
        }
        // the pace a child hears is the gateway's speed times the lift: gentle for all
        for ((a, v) in voices) assertTrue("$a", gateway.getValue(VoiceWorld.slug(a.name)).second * v.lift in .94..1.16)
    }

    @Test fun everyFriendHasEveryLocalLine() {
        for (a in Animal.entries) for (l in LocalLine.entries) {
            val lines = LocalVoice.lines(a, l)
            assertTrue("$a $l", lines.isNotEmpty() && lines.all { it.length in 3..90 })
            assertTrue(LocalVoice.pick(a, l, -7) in lines)
        }
    }
}
