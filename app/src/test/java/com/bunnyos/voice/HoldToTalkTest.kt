package com.bunnyos.voice

import android.speech.SpeechRecognizer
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

    @Test fun aHoldListensAtOnceAndAsksTheCloudForNothing() {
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

    /**
     * The captain: "the holding down to speak it kind of unresponsive. and then u let go because u think it isn't working - then it
     * says 'i didn't quite catch that'". On the watch the recogniser once took 4.5 s to open; a hold let go before then heard nothing
     * because nothing listened, and that is never the child's fault.
     */
    @Test fun lettingGoBeforeTheMicrophoneOpensIsNotBlamedOnTheChild() {
        mic.opens = false
        val s = session()
        val hints = VoiceWorld.nothingHeard
        s.press(); now = 2_700; s.release(); mic.error(VoiceSession.NOTHING_HEARD)
        assertTrue("nothing said aloud", speaker.said.isEmpty())
        assertEquals(hints + 1, VoiceWorld.nothingHeard); assertTrue(VoiceWorld.tooEarly)
        assertEquals(VoiceState.IDLE, s.state)
    }

    /** The captain: "what if we hold down and the friend says hi". */
    @Test fun aHoldIsAnsweredWithHiAndHerHelloIsNeverTakenForTheQuestion() {
        speaker.ready[VoiceSession.HI] = 420
        mic.opens = false
        val s = session()
        s.press()
        assertEquals(listOf(VoiceSession.HI), speaker.said)
        assertEquals(VoiceState.LISTENING, s.state)
        // the microphone opened while she was still saying it
        now = 300; mic.ear(Ear.OPEN)
        mic.final("Hi why is the sky blue")
        assertEquals(listOf("why is the sky blue"), sent)
        s.cancel()
    }

    @Test fun aHiTheChildSaysAfterHersIsKept() {
        speaker.ready[VoiceSession.HI] = 420
        mic.opens = false
        val s = session()
        s.press()
        now = 1_000; mic.ear(Ear.OPEN)
        mic.final("hi friend")
        assertEquals(listOf("hi friend"), sent)
        s.cancel()
    }

    @Test fun aMicrophoneThatHeardSilenceForHerHelloKeepsEveryWord() {
        speaker.ready[VoiceSession.HI] = 420
        mic.hushes = true
        val s = session()
        s.press()
        assertEquals(listOf(420 + VoiceSession.ECHO_MS), mic.hushed)
        mic.final("hi friend")
        assertEquals("her hello was never recorded, so the child's hi is theirs", listOf("hi friend"), sent)
        s.cancel()
    }

    /** The captain: "when u hold down friend it doesn't give a greeting still". */
    @Test fun aHiNotOnTheWatchIsSaidInTheWatchsOwnVoiceAndFetchedForNextTime() {
        mic.hushes = true
        val s = session()
        s.press()
        assertTrue("no waiting on a network", speaker.said.isEmpty())
        assertEquals(listOf(VoiceSession.HI), speaker.here)
        assertEquals(listOf(VoiceSession.HI), speaker.preloaded)
        assertEquals(listOf(VoiceSession.HI_HERE_MS + VoiceSession.ECHO_MS), mic.hushed)
        s.cancel()
    }

    /** On the watch her "Hi!" came back 73,432 bytes long: 1.37 s at 24 kHz and the cute speed-up, more than the old 0.9 s limit. */
    @Test fun herHiAsTheWatchKeptItIsSaidInHerVoice() {
        speaker.ready[VoiceSession.HI] = 73_432L / 2 * 1000 / (24_000 * 112 / 100)
        val s = session()
        s.press()
        assertEquals(listOf(VoiceSession.HI), speaker.said)
        assertTrue(speaker.here.isEmpty())
        s.cancel()
    }

    @Test fun onlyAHiAtTheVeryFrontIsTakenOff() {
        assertEquals("why is the sky blue", VoiceSession.withoutHi("Hi! why is the sky blue"))
        assertEquals("tell me a joke", VoiceSession.withoutHi("hey, tell me a joke"))
        assertEquals("high five", VoiceSession.withoutHi("high five"))
        assertEquals("say hi to mum", VoiceSession.withoutHi("say hi to mum"))
    }

    @Test fun aRecogniserThatFailsAfterAnEarlyReleaseIsNotBlamedEither() {
        mic.opens = false
        val s = session()
        s.press(); now = 2_700; s.release(); mic.error("recognizer error 11")
        assertTrue(speaker.said.isEmpty()); assertTrue(VoiceWorld.tooEarly)
        mic.opens = true
        s.press(); now = 6_000; s.release(); mic.error(VoiceSession.NOTHING_HEARD)
        assertEquals("once it listened, silence is silence", listOf(VoiceSession.DID_NOT_HEAR), speaker.said)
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
        mic.opens = false
        val s = session(tail = 20, tailMax = 60_000)
        s.press(); assertFalse("not open yet: the ring says not yet", VoiceWorld.micOpen)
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
        assertEquals(1, speaker.said.size); assertTrue(speaker.said.single() in VoiceSession.EARS_STUCK)
        assertEquals(speaker.said.single(), VoiceWorld.trouble.line)
    }

    @Test fun brokenListeningIsNeverExcusedTheSameWayTwiceRunning() {
        val chat = Conversation()
        repeat(VoiceSession.EARS_STUCK.size * 2 + 1) {
            // a new session each time: the page goes away with the screen between two questions
            val s = VoiceSession(scope, face, mic, speaker, { RouteResult.Cloud }, { "bunny" }, { _, _, _ -> reply() }, conversation = chat)
            s.listen(); mic.error("recognizer error 11"); s.cancel()
        }
        assertTrue(speaker.said.zipWithNext().all { (a, b) -> a != b })
        assertEquals(VoiceSession.EARS_STUCK.toSet(), speaker.said.toSet())
    }

    @Test fun aWatchWithoutTheWordsSaysSoAtOnceInsteadOfTryingAgain() {
        val s = session()
        s.press(); mic.error(describe(SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE))
        assertEquals(1, mic.starts)
        assertEquals(listOf(VoiceSession.NO_WORDS), speaker.said)
        assertEquals(VoiceNotice.NO_MIC, VoiceNotice.of(VoiceWorld.trouble.line))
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
        // seven common lines, and the "Hi!" a hold starts with
        for (a in Animal.values()) assertTrue(a.name, CloudPrefetch.lines(a).size <= 8)
    }

    @Test fun aKeptLineIsFiledWithoutItsWords() {
        val k = PhraseAudio.key("bunny", "Hello there!")
        assertTrue(Regex("^[0-9a-f]{32}$").matches(k))
        assertEquals(k, PhraseAudio.key("bunny", " Hello there! ")); assertFalse(k == PhraseAudio.key("cat", "Hello there!"))
    }
}
