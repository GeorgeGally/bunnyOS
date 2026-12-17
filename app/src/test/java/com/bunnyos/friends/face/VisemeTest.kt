package com.bunnyos.friends.face

import com.bunnyos.friends.face.Viseme.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class VisemeTest {
    private fun word(text: String) = VisemeMapper.word(text).map { it.viseme }
    private fun at(t: VisemeTimeline, ms: Long) = FloatArray(Mouth.COUNT).also { t.sample(ms, it) }

    @Test fun lipsMeetForMBPAndTeethShowForFV() {
        for (w in listOf("mama", "bee", "puppy", "happy")) assertTrue(w, CLOSED in word(w))
        for (w in listOf("five", "fox", "phone", "very")) assertTrue(w, FV in word(w))
        assertFalse(CLOSED in word("hello"))
    }

    @Test fun vowelsFollowTheSpellingNotJustTheLetter() {
        assertEquals(listOf(CLOSED, U, I), word("moon"))
        assertEquals(listOf(I, I), word("see"))
        assertEquals("silent e, long i", listOf(I, A, I, CLOSED), word("time"))
        assertEquals("closing y says eye", listOf(CLOSED, A, I), word("my"))
        assertEquals(listOf(CLOSED, I), word("me"))
        assertEquals(listOf(CLOSED, O, U, I), word("boat"))
        assertEquals(listOf(A, I), word("I"))
    }

    @Test fun punctuationCaseAccentsAndDigitsAreHandled() {
        assertEquals(word("hello"), word("\"HELLO!\""))
        assertEquals(word("cafe"), word("café"))
        assertEquals(word("seven"), word("7"))
        assertTrue(word("...").isEmpty())
        assertTrue("another alphabet still moves", word("你好").isNotEmpty())
        assertTrue(word("").isEmpty())
    }

    @Test fun arpabetAndIpaAgree() {
        for ((arpa, ipa) in listOf("AA1" to "ɑː", "M" to "m", "F" to "f", "IY0" to "iː", "UW1" to "ˈu", "AY1" to "aɪ", "CH" to "t͡ʃ", "TH" to "θ"))
            assertEquals("$arpa $ipa", VisemeMapper.phoneme(arpa), VisemeMapper.phoneme(ipa))
        val all = "AA AE AH AO AW AY B CH D DH EH ER EY F G HH IH IY JH K L M N NG OW OY P R S SH T TH UH UW V W Y Z ZH"
        for (p in all.split(' ')) assertTrue(p, VisemeMapper.phoneme(p).isNotEmpty())
        assertTrue(VisemeMapper.phoneme("??").isEmpty())
    }

    @Test fun shapesAreReachedOnTimeAndHeld() {
        val t = VisemeTimeline(listOf(VisemeEvent(200, A), VisemeEvent(600, CLOSED)), 1000)
        assertArrayEquals("not yet", REST.shape, at(t, 100), 0f)
        assertTrue("lips lead the sound", at(t, 190)[Mouth.OPEN] > 0f)
        assertArrayEquals(A.shape, at(t, 200 + VisemeTimeline.EASE_MS - VisemeTimeline.LEAD_MS), 1e-5f)
        assertArrayEquals(A.shape, at(t, 500), 1e-5f)
        assertArrayEquals(CLOSED.shape, at(t, 700), 1e-5f)
        assertArrayEquals("over", REST.shape, at(t, 1000), 0f)
        assertArrayEquals("before playback", REST.shape, at(t, -1), 0f)
    }

    @Test fun seekingGivesTheSameMouthAsPlayingThere() {
        val t = VisemeTimeline.fromText("Hello, shall we play a game?", 2000)
        val played = (0L until 2000L step 7).map { at(t, it) }
        (0L until 2000L step 7).toList().withIndex().shuffled(java.util.Random(4)).forEach { (i, ms) ->
            assertArrayEquals(played[i], at(t, ms), 0f)
        }
    }

    @Test fun theMouthNeverJumpsBetweenNeighbouringMilliseconds() {
        val t = VisemeTimeline.fromText("Pop! Happy bunnies eat big purple berries quickly.", 2600)
        var before = at(t, 0)
        for (ms in 1L until 2600L) {
            val now = at(t, ms)
            for (c in now.indices) assertTrue("ms $ms channel $c", abs(now[c] - before[c]) <= Mouth.range[c] * .03f)
            before = now
        }
    }

    @Test fun rushedSoundsKeepAMinimumHoldAndClosuresSurvive() {
        val rushed = (0 until 20).map { VisemeEvent(it * 15L, if (it % 2 == 0) A else I) }
        val t = VisemeTimeline(rushed, 400)
        t.events.zipWithNext { a, b -> assertTrue("$a $b", b.tMs - a.tMs >= VisemeTimeline.HOLD_MS) }
        // closed lips keep their moment; the vowel after them waits
        val lips = VisemeTimeline(listOf(VisemeEvent(0, A), VisemeEvent(100, CLOSED), VisemeEvent(110, A)), 400)
        assertEquals(listOf(0L to A, 100L to CLOSED, 160L to A), lips.events.map { it.tMs to it.viseme })
    }

    @Test fun wordTimesAreRespectedAndSilencesRest() {
        val t = VisemeTimeline.fromWords(listOf(Timed("mama", 500), Timed("mama", 1500, 1900)), 2500)
        assertEquals(500L, t.events.first().tMs)
        assertEquals(CLOSED, t.events.first { it.tMs == 1500L }.viseme)
        assertArrayEquals("between words", REST.shape, at(t, 1350), 1e-5f)
        assertArrayEquals("after the last", REST.shape, at(t, 2200), 1e-5f)
        val p = VisemeTimeline.fromPhonemes(listOf(Timed("HH", 0), Timed("AY1", 90, 400)), 500)
        assertEquals(listOf(E, A, I, REST), p.events.map { it.viseme })
    }

    @Test fun emptySpeechIsARestingMouth() {
        for (t in listOf(VisemeTimeline(emptyList(), 500), VisemeTimeline.fromText("", 500), VisemeTimeline.fromText("...", 500)))
            assertArrayEquals(REST.shape, at(t, 200), 0f)
    }
}
