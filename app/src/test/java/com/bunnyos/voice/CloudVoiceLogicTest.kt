package com.bunnyos.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudVoiceLogicTest {
    @Test fun cloudNeedsVoiceOnTokenNetworkAndAHealthyCloud() {
        assertTrue(CloudVoicePolicy.usable(voiceOn = true, hasToken = true, online = true, breakerOpen = false))
        assertFalse(CloudVoicePolicy.usable(false, true, true, false))
        assertFalse(CloudVoicePolicy.usable(true, false, true, false))
        assertFalse(CloudVoicePolicy.usable(true, true, false, false))
        assertFalse(CloudVoicePolicy.usable(true, true, true, true))
    }

    @Test fun deadlineIsTwoSeconds() = assertEquals(2_000L, CloudVoicePolicy.FIRST_AUDIO_MS)

    @Test fun audioBeforeTheDeadlinePlaysAndTheTimeoutIsThenIgnored() {
        val r = FirstAudioRace()
        assertEquals(FirstAudioRace.Outcome.PLAY, r.audio())
        assertNull(r.timeout())
        assertNull(r.failed())
    }

    @Test fun slowStartFallsBackOnceAndLateAudioIsIgnored() {
        val r = FirstAudioRace()
        assertEquals(FirstAudioRace.Outcome.FALLBACK, r.timeout())
        assertNull(r.audio())
        assertNull(r.timeout())
    }

    @Test fun errorFallsBack() {
        val r = FirstAudioRace()
        assertEquals(FirstAudioRace.Outcome.FALLBACK, r.failed())
        assertFalse(r.open)
    }

    @Test fun aSentenceThatRunsDryInTheMiddleIsStarvedNotFinished() {
        val w = PlayWatch(starveMs = 1_500, stallMs = 3_000)
        assertEquals(PlayWatch.Now.PLAYING, w.look(0, 0, 2_400, done = false))
        assertEquals(PlayWatch.Now.PLAYING, w.look(100, 2_400, 2_400, done = false))
        assertEquals(PlayWatch.Now.PLAYING, w.look(1_600, 2_400, 2_400, done = false))
        assertEquals(PlayWatch.Now.STARVED, w.look(1_601, 2_400, 2_400, done = false))
    }

    @Test fun aShortGapInTheNetworkIsRiddenOut() {
        val w = PlayWatch(starveMs = 1_500, stallMs = 3_000)
        w.look(0, 2_400, 2_400, done = false)
        assertEquals(PlayWatch.Now.PLAYING, w.look(1_400, 2_400, 4_800, done = false))
        assertEquals(PlayWatch.Now.PLAYING, w.look(2_000, 4_800, 4_800, done = false))
        assertEquals(PlayWatch.Now.FINISHED, w.look(2_100, 4_800, 4_800, done = true))
    }

    @Test fun stoppingJustShortOfTheEndWhileMoreIsDueIsStarvedToo() {
        val w = PlayWatch(starveMs = 1_500, stallMs = 3_000)
        w.look(0, 2_390, 2_400, done = false)
        assertEquals(PlayWatch.Now.STARVED, w.look(3_001, 2_390, 2_400, done = false))
    }

    @Test fun soundThatNeverDrainsIsStalled() {
        val w = PlayWatch(starveMs = 1_500, stallMs = 3_000)
        w.look(0, 0, 2_400, done = true)
        assertEquals(PlayWatch.Now.PLAYING, w.look(3_000, 0, 2_400, done = true))
        assertEquals(PlayWatch.Now.STALLED, w.look(3_001, 0, 2_400, done = true))
    }

    @Test fun breakerOpensAfterTwoFailuresAndClosesAfterTheRest() {
        var t = 1_000L
        val b = CloudBreaker({ t })
        b.failed(); assertFalse(b.isOpen())
        b.failed(); assertTrue(b.isOpen())
        t += 59_999; assertTrue(b.isOpen())
        t += 2; assertFalse(b.isOpen())
    }

    @Test fun successResetsTheFailureCount() {
        val b = CloudBreaker({ 0L })
        b.failed(); b.worked(); b.failed()
        assertFalse(b.isOpen())
    }

    @Test fun cacheKeepsRepeatedLinesPerFriendAndDropsTheOldestOverTheCap() {
        val c = AudioCache(capBytes = 100)
        val a = c.key("bunny", " Hello! "); assertEquals(c.key("bunny", "Hello!"), a)
        assertTrue(c.key("cat", "Hello!") != a)
        c.put(a, ByteArray(60)); c.put("b", ByteArray(60))
        assertNull(c.get(a)); assertEquals(60, c.get("b")!!.size)
        c.put("huge", ByteArray(101)); assertNull(c.get("huge"))
        assertTrue(c.bytes() <= 100)
    }

    @Test fun requestCarriesOnlyTextAndFriend() {
        val j = org.json.JSONObject(String(SpeakClient.requestBody("Hi there!", "fox")))
        assertEquals(setOf("text", "friend"), j.keys().asSequence().toSet())
    }
}
