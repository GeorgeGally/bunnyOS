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

    private fun session(tail: Long = 0, grace: Long = 60_000, max: Long = grace) = VoiceSession(
        scope, face, mic, speaker, { RouteResult.Cloud }, { "bunny" }, { t, _, _ -> sent += t; reply() },
        listenMs = 60_000, graceMs = 60_000, releaseGraceMs = grace, releaseMaxMs = max, tailMs = tail, moodMs = 10, fillerMs = 0, clock = { now },
    ).also { it.onState = { s -> states += s } }

    @After fun end() = scope.cancel()

    @Test fun aHoldListensAtOnceAndSaysNothing() {
        val s = session()
        s.press()
        assertEquals(listOf(VoiceState.LISTENING), states)
        assertEquals(1, mic.starts); assertTrue(speaker.said.isEmpty())
    }

    @Test fun theMicrophoneIsOpenBeforeTheHoldIsRecognised() {
        val s = session()
        s.arm()
        assertEquals(1, mic.starts); assertEquals(VoiceState.IDLE, s.state); assertEquals(FaceState.IDLE, face.state)
        s.press()
        assertEquals("the hold takes over the open microphone", 1, mic.starts)
        assertEquals(VoiceState.LISTENING, s.state)
        s.release(); mic.final("why is the sky blue")
        assertEquals(listOf("why is the sky blue"), sent)
    }

    @Test fun aTapClosesTheMicrophoneAndNeverTalks() {
        val s = session()
        s.arm(); val late = mic.final
        s.disarm(); late("hello")
        assertEquals(1, mic.cancels); assertTrue(states.isEmpty()); assertTrue(sent.isEmpty()); assertTrue(speaker.said.isEmpty())
        s.disarm()
        assertEquals("nothing left to close", 1, mic.cancels)
    }

    @Test fun aMicrophoneThatFailedWhileArmingIsTriedAgainByTheHold() {
        val s = session()
        s.arm(); mic.error("recognizer error 8")
        assertTrue(speaker.said.isEmpty())
        s.press()
        assertEquals(2, mic.starts); assertEquals(VoiceState.LISTENING, s.state)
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
        s.press(); s.press(); s.arm()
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
        for (a in Animal.values()) assertTrue(a.name, CloudPrefetch.lines(a).size <= 6)
    }

    @Test fun aKeptLineIsFiledWithoutItsWords() {
        val k = PhraseAudio.key("bunny", "Hello there!")
        assertTrue(Regex("^[0-9a-f]{32}$").matches(k))
        assertEquals(k, PhraseAudio.key("bunny", " Hello there! ")); assertFalse(k == PhraseAudio.key("cat", "Hello there!"))
    }
}
