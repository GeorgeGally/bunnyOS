package com.bunnyos.voice

import com.bunnyos.friends.Animal
import com.bunnyos.friends.face.FriendFaceController
import com.bunnyos.friends.face.Mouth
import com.bunnyos.friends.face.Viseme
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class SpeechTimingTest {
    private fun sampled(t: com.bunnyos.friends.face.VisemeTimeline, at: Long) = FloatArray(Mouth.COUNT).also { t.sample(at, it) }

    @Test fun clockFollowsTimeAndFreezesWhenAudioStops() {
        var t = 1000L
        val clock = SpeechClock { t }
        assertEquals(-1L, clock.positionMs())
        clock.start()
        t += 500
        assertEquals(500L, clock.positionMs())
        clock.freeze()
        t += 700
        assertEquals(500L, clock.positionMs())
        clock.resume()
        t += 100
        assertEquals(600L, clock.positionMs())
        clock.end()
        assertEquals(-1L, clock.positionMs())
    }

    @Test fun heardWordsReplaceTheEstimate() {
        val text = "Hello there my friend"
        val guess = SpeechTiming(text, 1f).timeline()
        val heard = SpeechTiming(text, 1f).apply {
            onRange(0, 100); onRange(6, 900); onRange(12, 1100); onRange(15, 1300)
        }
        val timeline = heard.timeline()
        assertNotEquals(guess.events.map { it.tMs }, timeline.events.map { it.tMs })
        // "there" starts 900 ms in, so the mouth at 900 + lead is the start of that word, not of "Hello"
        assertTrue(timeline.events.any { it.tMs in 850..950 })
        assertTrue(timeline.durationMs > 1300)
    }

    @Test fun unheardWordsFollowMeasuredPace() {
        val timing = SpeechTiming("aaaa bbbb cccc dddd eeee", 1f)
        timing.onRange(0, 0)
        timing.onRange(5, 500)
        // 100 ms a character: the last word, 20 characters in, starts near 2000 ms
        val last = timing.timeline().events.last { it.viseme != Viseme.REST }
        assertTrue("was ${last.tMs}", last.tMs in 1700..2300)
    }

    @Test fun rangeInsideAWordKeepsItsFirstTime() {
        val timing = SpeechTiming("wonderful day", 1f)
        timing.onRange(0, 200)
        timing.onRange(3, 400)
        assertEquals(1, timing.rangesHeard)
    }

    @Test fun emptyTextHasNoMouth() {
        val timeline = SpeechTiming("   ", 1f).timeline()
        assertTrue(timeline.events.isEmpty())
    }

    @Test fun slowerRateSpreadsTheEstimate() {
        val slow = SpeechTiming("one two three four", .5f).timeline().events.last { it.viseme != Viseme.REST }.tMs
        val fast = SpeechTiming("one two three four", 2f).timeline().events.last { it.viseme != Viseme.REST }.tMs
        assertTrue(slow > fast * 2)
    }

    @Test fun everyFriendHasADistinctVoice() {
        val voices = Animal.entries.map { FriendVoices.of(it) }
        assertEquals(Animal.entries.size, voices.map { it.pitch to it.rate }.toSet().size)
        assertTrue(voices.all { it.pitch in .5f..2f && it.rate in .7f..1.3f })
    }

    @Test fun everyFriendHasEveryLocalLine() {
        for (a in Animal.entries) for (l in LocalLine.entries) {
            val lines = LocalVoice.lines(a, l)
            assertTrue("$a $l", lines.isNotEmpty() && lines.all { it.length in 3..90 })
            assertTrue(LocalVoice.pick(a, l, -7) in lines)
        }
    }

    @Test fun wavIsParsed() {
        val pcm = shortArrayOf(1, -2, 300, -400)
        val out = ByteArrayOutputStream()
        fun le(n: Int, bytes: Int) = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(n).array().copyOf(bytes)
        out.write("RIFF".toByteArray()); out.write(le(36 + pcm.size * 2, 4)); out.write("WAVEfmt ".toByteArray())
        out.write(le(16, 4)); out.write(le(1, 2)); out.write(le(1, 2)); out.write(le(22050, 4)); out.write(le(44100, 4))
        out.write(le(2, 2)); out.write(le(16, 2)); out.write("data".toByteArray()); out.write(le(pcm.size * 2, 4))
        for (s in pcm) out.write(le(s.toInt(), 2))
        val wav = WavPcm.parse(out.toByteArray())!!
        assertEquals(22050, wav.rate)
        assertArrayEquals(pcm, wav.samples)
        assertEquals(null, WavPcm.parse(ByteArray(10)))
    }

    @Test fun faceFollowsTimingAndStopsOnSilence() {
        var t = 0L
        val clock = SpeechClock { t }
        val face = FriendFaceController()
        val timing = SpeechTiming("Hello there my friend", 1f).apply { onRange(0, 0); onRange(6, 400) }
        clock.start()
        face.speak(timing.timeline(), clock)
        assertTrue(face.speaking)
        var peak = 0f
        repeat(40) { t += 16; face.update(16f); peak = maxOf(peak, face.mouth[Mouth.OPEN]) }
        assertTrue("mouth never opened", peak > .05f)
        face.stopSpeaking()
        assertTrue(!face.speaking)
    }
}
