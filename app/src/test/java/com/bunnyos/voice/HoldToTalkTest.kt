package com.bunnyos.voice

import com.bunnyos.friends.Animal
import com.bunnyos.friends.face.FaceState
import com.bunnyos.friends.face.FriendFaceController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** One press on the Friend, from the finger landing to her answer. */
class HoldToTalkTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val face = FriendFaceController()
    private val mic = FakeRecognizer()
    private val speaker = FakeSpeaker()
    private val sent = mutableListOf<String>()
    private val states = mutableListOf<VoiceState>()
    private var now = 0L
    private var reply: () -> GatewayReply = { GatewayReply("Because!", "idle", false) }

    private fun session(tail: Long = 0, grace: Long = 60_000, max: Long = grace, tailMax: Long = tail) = VoiceSession(
        scope, face, mic, speaker, { RouteResult.Cloud }, { "bunny" }, { t, _, _ -> sent += t; reply() },
        listenMs = 60_000, graceMs = 60_000, releaseGraceMs = grace, releaseMaxMs = max, tailMs = tail, tailMaxMs = tailMax, moodMs = 10, clock = { now },
    ).also { it.onState = { s -> states += s } }

    @After fun end() = scope.cancel()

    @Test fun aHoldListensAtOnceAndSaysNothing() {
        val s = session()
        s.press()
        assertEquals(listOf(VoiceState.LISTENING), states)
        assertEquals(1, mic.starts); assertTrue(speaker.said.isEmpty())
    }

    @Test fun aQuickReleaseStillSendsWhatWasCaught() {
        val s = session()
        s.press(); now = 60
        s.release()
        assertEquals(VoiceState.THINKING, s.state); assertEquals(0, mic.cancels)
        mic.final("hello")
        assertEquals(listOf("hello"), sent)
    }

    @Test fun theMicrophoneStaysOpenForTheLastWordAfterRelease() {
        val s = session(tail = 120)
        s.press(); now = 900; s.release()
        assertEquals(FaceState.THINKING, face.state); assertEquals(0, mic.stops)
        Thread.sleep(400)
        assertEquals(1, mic.stops)
    }

    /** The captain's report: red ring, talk, let go, and only the hint came back, because the watch answers later than the old 0.6 s. */
    @Test fun aSlowRecogniserIsWaitedForInThinkingAndThenAnswered() {
        val s = session(grace = 20, max = 60_000)
        val hints = VoiceWorld.nothingHeard
        s.press(); now = 2_000; s.release()
        Thread.sleep(200)
        assertEquals(VoiceState.THINKING, s.state); assertEquals(0, mic.cancels)
        mic.final("why is the sky blue")
        assertEquals(listOf("why is the sky blue"), sent); assertEquals(listOf("Because!"), speaker.said)
        assertEquals(hints, VoiceWorld.nothingHeard)
    }

    @Test fun partialWordsAreSentWhenTheFinalNeverComes() {
        val s = session(grace = 20, max = 60_000)
        s.press(); mic.partial("tell me a story"); now = 2_000; s.release()
        Thread.sleep(200)
        assertEquals(listOf("tell me a story"), sent)
    }

    @Test fun nothingHeardIsSaidOnlyAfterTheRelease() {
        val s = session()
        s.press(); mic.error(VoiceSession.NOTHING_HEARD)
        assertEquals("still holding: still listening", VoiceState.LISTENING, s.state)
        assertEquals(2, mic.starts); assertTrue(speaker.said.isEmpty())
        now = 2_000; s.release(); mic.error(VoiceSession.NOTHING_HEARD)
        assertEquals(listOf(VoiceSession.DID_NOT_HEAR), speaker.said)
        assertEquals(VoiceSession.DID_NOT_HEAR, VoiceWorld.trouble.line)
        s.press()
        assertEquals("she is ready for the next try at once", VoiceState.LISTENING, s.state)
    }

    /** The captain's report, from the watch log: three loud sentences came back with no words and each got "I didn't hear you". */
    @Test fun didNotHearIsOnlyForSilence() {
        val s = session()
        s.press(); mic.ear(Ear.OPEN); mic.ear(Ear.VOICE); now = 2_000; s.release(); mic.error(VoiceSession.NOTHING_HEARD)
        assertEquals(listOf(VoiceSession.SAY_AGAIN), speaker.said)
        s.press(); mic.ear(Ear.OPEN); now = 4_000; s.release(); mic.error(VoiceSession.NOTHING_HEARD)
        assertEquals(VoiceSession.DID_NOT_HEAR, speaker.said.last())
    }

    @Test fun theSameQuestionIsNotAskedOverAndOver() {
        val s = session()
        fun muddle() { s.press(); mic.ear(Ear.VOICE); now += 2_000; s.release(); mic.error(VoiceSession.NOTHING_HEARD) }
        muddle(); muddle(); muddle()
        assertEquals(listOf(VoiceSession.SAY_AGAIN, VoiceSession.COME_CLOSER, VoiceSession.COME_CLOSER), speaker.said)
        s.press(); mic.final("hello"); muddle()
        assertEquals("words came through in between", VoiceSession.SAY_AGAIN, speaker.said.last())
    }

    /** From the log: in a noisy room the voice never "paused", and the microphone closed 3.2 s after the release instead of 1.8 s. */
    @Test fun noiseThatNeverPausesEndsAtTheLimitOnTheClock() {
        val s = session(tail = 20, tailMax = 1_800)
        s.press(); mic.ear(Ear.OPEN); mic.ear(Ear.VOICE); now = 2_000; s.release(); Thread.sleep(150)
        now = 3_700; Thread.sleep(150); assertEquals(0, mic.stops)
        now = 3_800; Thread.sleep(150); assertEquals(1, mic.stops)
    }

    /** Also from the log: the microphone opened 0.86 s into a 1.3 s hold, and closed again before the child was done. */
    @Test fun theMicrophoneStaysOpenWhileTheChildIsStillTalking() {
        val s = session(tail = 20, tailMax = 60_000)
        s.press(); assertFalse("not open yet, so no cue", VoiceWorld.micOpen)
        now = 856; mic.ear(Ear.OPEN); assertTrue(VoiceWorld.micOpen)
        now = 1_339; s.release(); Thread.sleep(200)
        assertEquals("opened late: still listening", 0, mic.stops)
        mic.ear(Ear.VOICE); now = 5_000; Thread.sleep(200)
        assertEquals("mid-sentence: still listening", 0, mic.stops)
        mic.ear(Ear.PAUSE); Thread.sleep(200)
        assertEquals(1, mic.stops)
    }

    @Test fun aRecogniserThatKeepsFailingIsNotHidden() {
        val s = session()
        s.press()
        repeat(VoiceSession.MAX_REOPEN + 1) { mic.error("recognizer error 11") }
        assertEquals(listOf(VoiceSession.EARS_STUCK), speaker.said)
        assertEquals(VoiceSession.EARS_STUCK, VoiceWorld.trouble.line)
    }

    @Test fun aGatewayFailureIsSaidAndShown() {
        reply = { GatewayClient.fallback(GatewayClient.Failure.OFFLINE) }
        val s = session()
        s.press(); now = 2_000; s.release(); mic.final("hello")
        assertEquals(listOf(GatewayClient.Failure.OFFLINE.line), speaker.said)
        assertEquals(GatewayClient.Failure.OFFLINE.line, VoiceWorld.trouble.line)
    }

    @Test fun aSecondTouchDownOfTheSamePressChangesNothing() {
        val s = session()
        s.press(); s.press()
        assertEquals(1, mic.starts); assertEquals(0, mic.cancels); assertEquals(listOf(VoiceState.LISTENING), states)
    }

    @Test fun prefetchRunsOncePerFriendAndBacksOffAfterAFailure() {
        val g = PrefetchGate(retryMs = 1_000)
        assertTrue(g.begin("bunny", 0)); assertFalse("one round at a time", g.begin("bunny", 1))
        g.end("bunny", complete = false, now = 10)
        assertFalse(g.begin("bunny", 1_009)); assertTrue(g.begin("bunny", 1_010))
        g.end("bunny", complete = true, now = 1_020)
        assertFalse(g.begin("bunny", 99_999_999)); assertTrue(g.begin("cat", 99_999_999))
    }

    @Test fun thePrefetchedSetIsSmall() {
        for (a in Animal.values()) assertTrue(a.name, CloudPrefetch.lines(a).size <= 7)
    }

    @Test fun aKeptLineIsFiledWithoutItsWords() {
        val k = PhraseAudio.key("bunny", "Hello there!")
        assertTrue(Regex("^[0-9a-f]{32}$").matches(k))
        assertEquals(k, PhraseAudio.key("bunny", " Hello there! ")); assertFalse(k == PhraseAudio.key("cat", "Hello there!"))
    }
}
