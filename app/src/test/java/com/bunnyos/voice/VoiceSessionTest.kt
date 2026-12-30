package com.bunnyos.voice

import com.bunnyos.friends.face.FaceState
import com.bunnyos.friends.face.FriendFaceController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

internal class FakeRecognizer : Recognizer {
    var partial: (String) -> Unit = {}
    var final: (String) -> Unit = {}
    var error: (String) -> Unit = {}
    var starts = 0
    var stops = 0
    var cancels = 0
    var failStart = false
    /** A real recogniser says it is ready once the microphone is open; false for one that has not got there yet. */
    var opens = true
    /** Whether this microphone can hear silence on request (bunnyOS holds it); what it was asked for. */
    var hushes = false
    val hushed = mutableListOf<Long>()
    override fun hush(ms: Long): Boolean { if (hushes) hushed += ms; return hushes }
    var warms = 0
    var cools = 0
    override fun warm() { warms++ }
    override fun cool() { cools++ }
    override fun start(onPartial: (String) -> Unit, onFinal: (String) -> Unit, onError: (String) -> Unit) {
        starts++
        if (failStart) throw IllegalStateException("no mic")
        partial = onPartial; final = onFinal; error = onError
        if (opens) ear(Ear.OPEN)
    }
    override fun stop() { stops++ }
    override fun cancel() { cancels++ }
    var ear: (Ear) -> Unit = {}
    override fun onEar(listener: (Ear) -> Unit) { ear = listener }
}

internal class FakeSpeaker : Speaker {
    /** Lines already on the watch, with how long each lasts. */
    val ready = mutableMapOf<String, Long>()
    override fun readyMs(text: String) = ready[text] ?: -1L
    val said = mutableListOf<String>()
    var done: () -> Unit = {}
    var stops = 0
    var boom = false
    val here = mutableListOf<String>()
    val preloaded = mutableListOf<String>()
    var audio: () -> Unit = {}
    override fun speakHere(text: String, face: FriendFaceController, onDone: () -> Unit) { here += text; done = onDone }
    val whole = mutableListOf<String>()
    override fun speakWhole(text: String, face: FriendFaceController, onDone: () -> Unit) { whole += text; speak(text, face, onDone) }
    override fun onFirstAudio(listener: () -> Unit) { audio = listener }
    override fun preload(text: String) { preloaded += text }
    override fun speak(text: String, face: FriendFaceController, onDone: () -> Unit) {
        if (boom) throw IllegalStateException("tts dead")
        said += text; done = onDone; face.setState(FaceState.SPEAKING)
    }
    override fun stop() { stops++ }
}

class VoiceSessionTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val face = FriendFaceController()
    private val mic = FakeRecognizer()
    private val speaker = FakeSpeaker()
    private var route: (String) -> RouteResult = { RouteResult.Cloud }
    private val sent = mutableListOf<Triple<String, String, List<Pair<String, String>>>>()
    private var reply: suspend () -> GatewayReply = { GatewayReply("Hi!", "idle", false) }
    private val effects = mutableListOf<LocalEffect>()
    private val arrived = mutableListOf<LocalEffect>()
    private val states = mutableListOf<VoiceState>()

    private fun session(listenMs: Long = 60_000, graceMs: Long = 60_000, prepare: () -> Unit = {}, onEffect: (LocalEffect) -> String? = { effects += it; null }) = VoiceSession(
        scope, face, mic, speaker,
        { route(it) },
        { "sprout" },
        { t, f, c -> sent += Triple(t, f, c); reply() },
        onEffect, { arrived += it }, listenMs, graceMs, moodMs = 40, prepareNetwork = prepare,
    ).also { s -> s.onState = { states += it } }

    @After fun end() = scope.cancel()

    @Test fun happyPathWalksEveryStateAndEndsIdle() {
        val s = session()
        s.toggle()
        assertEquals(VoiceState.LISTENING, s.state); assertEquals(FaceState.LISTENING, face.state)
        mic.final("what is the moon")
        assertEquals(VoiceState.SPEAKING, s.state); assertEquals(FaceState.SPEAKING, face.state)
        assertEquals(listOf("Hi!"), speaker.said)
        assertEquals("sprout", sent.single().second)
        speaker.done()
        assertEquals(VoiceState.IDLE, s.state); assertEquals(FaceState.IDLE, face.state)
        assertEquals(listOf(VoiceState.LISTENING, VoiceState.THINKING, VoiceState.SPEAKING, VoiceState.IDLE), states)
    }

    @Test fun theTimeIsSaidInOneGoAndNeverSentAnywhere() {
        val router = ActionRouter(now = { java.time.LocalDateTime.of(2031, 3, 4, 18, 20) })
        route = router::route
        val s = session()
        s.toggle()
        mic.final("what's the time")
        assertEquals(listOf("It is six twenty in the evening."), speaker.said)
        assertEquals(speaker.said, speaker.whole)
        assertTrue(sent.isEmpty())
        speaker.done()
        assertEquals(VoiceState.IDLE, s.state)
    }

    @Test fun otherRepliesStartAsSoonAsTheyCan() {
        route = { RouteResult.Local("Let us play a game!", null) }
        session().inject("play")
        assertEquals(listOf("Let us play a game!"), speaker.said)
        assertTrue(speaker.whole.isEmpty())
    }

    @Test fun holdListensUntilReleaseThenSends() {
        var now = 0L
        val s = VoiceSession(scope, face, mic, speaker, { route(it) }, { "sprout" }, { t, f, c -> sent += Triple(t, f, c); reply() },
            listenMs = 60_000, graceMs = 60_000, moodMs = 40, clock = { now })
        s.press()
        assertEquals(VoiceState.LISTENING, s.state)
        mic.partial("what is the moon"); now = 2_000
        s.release()
        mic.final("what is the moon")
        assertEquals(VoiceState.SPEAKING, s.state); assertEquals("what is the moon", sent.single().first)
    }

    @Test fun holdReleasedWithoutSpeechReturnsToIdle() {
        var now = 0L
        val s = VoiceSession(scope, face, mic, speaker, { route(it) }, { "sprout" }, { t, f, c -> sent += Triple(t, f, c); reply() },
            listenMs = 60_000, graceMs = 60_000, moodMs = 40, clock = { now })
        s.press(); now = 1_500
        s.release()
        mic.error("nothing heard")
        assertEquals(listOf(VoiceSession.DID_NOT_HEAR), speaker.said)
        speaker.done(); Thread.sleep(150)
        assertEquals(VoiceState.IDLE, s.state); assertTrue(sent.isEmpty())
    }

    @Test fun holdAgainWhileSpeakingStopsHerAndListens() {
        val s = session()
        s.press(); mic.final("hello")
        assertEquals(VoiceState.SPEAKING, s.state)
        s.press()
        assertEquals(1, speaker.stops); assertEquals(VoiceState.LISTENING, s.state); assertEquals(2, mic.starts)
    }

    @Test fun releaseShowsThinkingAtOnceAndSendsTheFinalWords() {
        var now = 0L
        val s = VoiceSession(scope, face, mic, speaker, { route(it) }, { "sprout" }, { t, f, c -> sent += Triple(t, f, c); reply() },
            listenMs = 60_000, graceMs = 60_000, moodMs = 40, clock = { now })
        s.onState = { states += it }
        s.press(); now = 1_000
        s.release()
        assertEquals(VoiceState.THINKING, s.state); assertEquals(FaceState.THINKING, face.state)
        mic.final("hello")
        assertEquals(listOf(VoiceState.LISTENING, VoiceState.THINKING, VoiceState.SPEAKING), states)
    }

    @Test fun rapidPressesNeverQueueUpOrStick() {
        val s = session()
        repeat(5) { s.press() }
        assertEquals(VoiceState.LISTENING, s.state); assertEquals(1, mic.starts)
        s.cancel()
        assertEquals(VoiceState.IDLE, s.state)
        s.press()
        assertEquals(VoiceState.LISTENING, s.state)
    }

    @Test fun cancelFromEveryStateReturnsToIdleAndAcceptsThePress() {
        val s = session()
        s.press(); s.cancel(); assertEquals(VoiceState.IDLE, s.state)
        s.press(); mic.final("hi"); assertEquals(VoiceState.SPEAKING, s.state)
        s.cancel(); assertEquals(VoiceState.IDLE, s.state)
        s.press(); mic.error("recognizer error 5"); assertEquals(VoiceState.LISTENING, s.state)
        s.cancel(); assertEquals(VoiceState.IDLE, s.state)
        s.press(); assertEquals(VoiceState.LISTENING, s.state)
    }

    @Test fun pressWarmsTheNetworkOnceEvenWhenItFails() {
        var warms = 0
        val s = session(prepare = { warms++; error("offline") })
        s.press()
        assertEquals(1, warms); assertEquals(VoiceState.LISTENING, s.state)
    }

    @Test fun warmAndCoolReachTheRecogniserOnlyWhenQuiet() {
        val s = session()
        s.warm(); s.cool()
        assertEquals(1, mic.warms); assertEquals(1, mic.cools)
        s.press(); s.warm()
        assertEquals(1, mic.warms)
    }

    @Test fun holdStopsItselfAtTheMaximum() {
        val s = VoiceSession(scope, face, mic, speaker, { route(it) }, { "sprout" }, { _, _, _ -> reply() },
            listenMs = 60_000, holdMaxMs = 30, graceMs = 20, moodMs = 40)
        s.press()
        Thread.sleep(200)
        assertTrue(mic.stops >= 1)
    }

    @Test fun thinkingFaceShowsWhileTheGatewayIsOut() {
        val gate = kotlinx.coroutines.CompletableDeferred<GatewayReply>()
        reply = { gate.await() }
        val s = session()
        s.listen(); mic.final("hello")
        assertEquals(VoiceState.THINKING, s.state); assertEquals(FaceState.THINKING, face.state)
        gate.complete(GatewayReply("Hi", "idle", false))
        assertEquals(VoiceState.SPEAKING, s.state)
    }

    @Test fun musicIsHushedFromListeningUntilSheIsDone() {
        val busy = mutableListOf<Boolean>()
        route = { RouteResult.Local("Here is a song!", LocalEffect.PlaySong(null)) }
        val s = VoiceSession(scope, face, mic, speaker, { route(it) }, { "sprout" }, { _, _, _ -> reply() }, onBusy = { busy += it })
        s.listen(); assertEquals(true, busy.last())
        mic.final("play a song"); assertEquals(VoiceState.SPEAKING, s.state); assertTrue(busy.all { it })
        speaker.done(); assertEquals(false, busy.last())
        s.listen(); s.cancel(); assertEquals(false, busy.last())
    }

    @Test fun localRepliesNeverReachTheGatewayOrItsContext() {
        route = { RouteResult.Local("Timer set.", LocalEffect.SetTimer(60)) }
        val s = session()
        s.listen(); mic.final("set a timer"); speaker.done()
        assertTrue(sent.isEmpty()); assertEquals(1, effects.size)
        assertEquals(listOf("Timer set."), speaker.said)
        route = { RouteResult.Cloud }
        s.listen(); mic.final("hello"); speaker.done()
        assertTrue(sent.single().third.isEmpty())
    }

    /** The captain: "friend doesn't seem to have context of the previous conversation". */
    @Test fun theWeatherTheWatchToldIsKnownToTheNextCloudQuestion() {
        route = { RouteResult.Local("It is sunny and 24 degrees.", null, whole = true).remembered() }
        val s = session()
        s.listen(); mic.final("what is the weather"); speaker.done()
        assertTrue("the weather itself is never sent", sent.isEmpty())
        route = { RouteResult.Cloud }
        s.listen(); mic.final("is that hot"); speaker.done()
        assertEquals(listOf("user" to "what is the weather", "assistant" to "It is sunny and 24 degrees."), sent.single().third)
    }

    @Test fun aSongTheChatStartedIsRememberedAsWhatTheWatchSaid() {
        reply = { GatewayReply("old watch line", "happy", false, play = "The Wobbling Teapots") }
        val s = VoiceSession(scope, face, mic, speaker, { route(it) }, { "sprout" }, { t, f, c -> sent += Triple(t, f, c); reply() },
            onEffect = { effects += it; null }, song = { RouteResult.Local(SongRequests.HERE, LocalEffect.PlaySong("a.mp3")) })
        s.listen(); mic.final("I am in the mood for the wobbling teapots"); speaker.done()
        reply = { GatewayReply("Okay!", "happy", false) }
        s.listen(); mic.final("play another one"); speaker.done()
        assertEquals(listOf("user" to "I am in the mood for the wobbling teapots", "assistant" to SongRequests.HERE), sent.last().third)
    }

    @Test fun keepsOnlyTheLastSixLines() {
        val s = session()
        repeat(5) { i -> s.listen(); mic.final("q$i"); speaker.done() }
        val last = sent.last().third
        assertEquals(6, last.size)
        assertEquals("user" to "q1", last.first())
        assertEquals("assistant" to "Hi!", last.last())
    }

    @Test fun aFallbackLineIsSpokenButOnlyTheChildsWordsAreRemembered() {
        reply = { GatewayReply("I can't reach the clouds.", "idle", true) }
        val s = session()
        s.listen(); mic.final("hi"); speaker.done()
        assertEquals(listOf("I can't reach the clouds."), speaker.said)
        s.listen(); mic.final("again"); assertEquals(listOf("user" to "hi"), sent.last().third)
    }

    @Test fun tapWhileListeningThinkingOrSpeakingCancels() {
        val s = session()
        s.toggle(); s.toggle()
        assertEquals(VoiceState.IDLE, s.state); assertTrue(mic.cancels >= 1)
        reply = { kotlinx.coroutines.awaitCancellation() }
        s.toggle(); mic.final("hello"); assertEquals(VoiceState.THINKING, s.state)
        s.toggle(); assertEquals(VoiceState.IDLE, s.state); assertEquals(FaceState.IDLE, face.state)
        reply = { GatewayReply("Hi", "idle", false) }
        s.toggle(); mic.final("hello"); assertEquals(VoiceState.SPEAKING, s.state)
        s.toggle(); assertEquals(VoiceState.IDLE, s.state); assertTrue(speaker.stops >= 1)
    }

    @Test fun staleCallbacksAfterACancelAreIgnored() {
        val s = session()
        s.toggle(); val late = mic.final
        s.cancel()
        late("hello")
        assertEquals(VoiceState.IDLE, s.state); assertTrue(sent.isEmpty())
    }

    @Test fun aWatchThatCannotListenSaysWhyAloudAndOnScreen() {
        val s = session()
        val before = VoiceWorld.trouble.seq
        s.press(); mic.error("unavailable")
        assertEquals(listOf(VoiceSession.CANNOT_HEAR), speaker.said)
        assertEquals(VoiceState.SPEAKING, s.state)
        assertEquals(VoiceWorld.Trouble(before + 1, VoiceSession.CANNOT_HEAR), VoiceWorld.trouble)
        s.cancel()
        s.press(); mic.error("no microphone permission")
        assertEquals(VoiceSession.NO_MIC, speaker.said.last())
    }

    @Test fun aSlipGetsTheSilentHintOnly() {
        val s = session()
        val before = VoiceWorld.trouble.seq; val hints = VoiceWorld.nothingHeard
        s.press(); s.release(); mic.error("nothing heard")
        assertTrue(speaker.said.isEmpty()); assertEquals(before, VoiceWorld.trouble.seq); assertEquals(VoiceState.IDLE, s.state)
        assertEquals(hints + 1, VoiceWorld.nothingHeard)
    }

    @Test fun everyFailureRecoversToIdle() {
        val s = session()
        s.toggle(); mic.error("nothing heard"); s.cancel(); assertEquals(VoiceState.IDLE, s.state)
        mic.failStart = true; s.toggle(); assertEquals(VoiceSession.CANNOT_HEAR, speaker.said.last()); mic.failStart = false
        s.cancel(); assertEquals(VoiceState.IDLE, s.state)
        reply = { throw IllegalStateException("boom") }
        s.toggle(); mic.final("hi"); assertEquals(VoiceSession.LOST_WORDS, speaker.said.last())
        s.cancel(); assertEquals(VoiceState.IDLE, s.state); assertEquals(FaceState.IDLE, face.state)
        reply = { GatewayReply("Hi", "idle", false) }; speaker.boom = true
        s.toggle(); mic.final("hi"); assertEquals(VoiceState.IDLE, s.state)
        speaker.boom = false
        s.toggle(); mic.final("   "); assertEquals(VoiceSession.DID_NOT_HEAR, speaker.said.last()); s.cancel()
        s.toggle(); assertEquals(VoiceState.LISTENING, s.state)
    }

    @Test fun listeningStopsAfterTheLimitAndUsesWhatWasHeard() {
        val s = session(listenMs = 30, graceMs = 30)
        s.toggle(); mic.partial("hello fri")
        Thread.sleep(150)
        assertTrue(mic.stops >= 1)
        assertEquals(VoiceState.SPEAKING, s.state)
        assertEquals("hello fri", sent.single().first)
    }

    @Test fun silenceAtTheLimitEndsInIdle() {
        val s = session(listenMs = 30, graceMs = 30)
        s.toggle(); Thread.sleep(150)
        assertEquals(listOf(VoiceSession.DID_NOT_HEAR), speaker.said); assertTrue(sent.isEmpty())
    }

    @Test fun happyReplyShowsAHappyFaceThenRests() {
        reply = { GatewayReply("Yay!", "happy", false) }
        val s = session()
        s.toggle(); mic.final("hi"); speaker.done()
        assertEquals(FaceState.HAPPY, face.state)
        Thread.sleep(150)
        assertEquals(FaceState.IDLE, face.state); assertEquals(VoiceState.IDLE, s.state)
    }

    @Test fun injectedTextSkipsTheMicrophone() {
        val s = session()
        s.inject("a made up sentence")
        assertEquals(0, mic.starts); assertEquals(VoiceState.SPEAKING, s.state)
        assertEquals("a made up sentence", sent.single().first)
    }

    @Test fun effectRunsAtOnceAndThePageOpensAfterTheFriendHasSpoken() {
        route = { RouteResult.Local("Okay, the weather!", LocalEffect.OpenPage("weather")) }
        val s = session()
        s.inject("open the weather")
        assertEquals(listOf(LocalEffect.OpenPage("weather")), effects)
        assertTrue("page must not open while the reply is still being said", arrived.isEmpty())
        assertEquals(listOf("Okay, the weather!"), speaker.said)
        speaker.done()
        assertEquals(listOf<LocalEffect>(LocalEffect.OpenPage("weather")), arrived)
        assertTrue(sent.isEmpty())
    }

    @Test fun anEffectThatCouldNotBeDoneIsSaidInsteadAndDoesNotNavigate() {
        route = { RouteResult.Local("Okay! Alarm for seven.", LocalEffect.SetAlarm(7, 0)) }
        val s = session(onEffect = { "I could not set that one." })
        s.inject("set an alarm for seven")
        assertEquals(listOf("I could not set that one."), speaker.said)
        speaker.done()
        assertTrue(arrived.isEmpty())
    }

    @Test fun aCrashingEffectStillLetsTheFriendAnswer() {
        route = { RouteResult.Local("Okay!", LocalEffect.SetTimer(60)) }
        val s = session(onEffect = { throw IllegalStateException("boom") })
        s.inject("timer for a minute")
        assertEquals(listOf("Okay!"), speaker.said)
    }

    @Test fun stopSpeakingIsHandledByTheSessionItself() {
        route = { RouteResult.Local("", LocalEffect.StopSpeaking) }
        val s = session()
        s.inject("stop")
        assertEquals(VoiceState.IDLE, s.state); assertTrue(speaker.said.isEmpty()); assertTrue(arrived.isEmpty())
    }

    @Test fun aLongStoryIsSaidWholeInPiecesWithTheNextOneReady() {
        val line = "The little rabbit hopped softly through the quiet, silver grass. "
        val story = "Once upon a time there was a rabbit. " + line.repeat(45) + "And everyone was fast asleep."
        reply = { GatewayReply(story, "idle", false) }
        val s = session()
        s.inject("tell me a bedtime story")
        while (s.state == VoiceState.SPEAKING) { speaker.audio(); speaker.done() }
        assertEquals(story, speaker.said.joinToString(" "))
        assertTrue(speaker.said.size > 10); assertTrue(speaker.said.all { it.length <= SpokenText.PIECE })
        assertEquals("every piece but the first is fetched ahead", speaker.said.drop(1), speaker.preloaded)
        reply = { GatewayReply("Hi!", "idle", false) }
        s.inject("thank you")
        assertTrue("the gateway refuses longer turns", sent.last().third.all { it.second.length <= VoiceSession.MAX_TEXT })
    }

    @Test fun theNextQuestionKnowsTheLastAnswerEvenWhenTheScreenDimmedInBetween() {
        var now = 1_000L
        val chat = Conversation(clock = { now })
        // the page, and so the session, is built again each time the screen comes back
        fun page() = VoiceSession(scope, face, mic, speaker, { route(it) }, { "sprout" }, { t, f, c -> sent += Triple(t, f, c); reply() },
            moodMs = 40, conversation = chat)
        reply = { GatewayReply("Snails! I will remember that.", "happy", false) }
        page().apply { inject("i love snails"); cancel() }
        now += 60_000
        page().apply { inject("what do i love"); cancel() }
        assertEquals(listOf("user" to "i love snails", "assistant" to "Snails! I will remember that."), sent.last().third)
        now += Conversation.KEEP_MS
        page().inject("hello again friend")
        assertTrue("an old chat is over", sent.last().third.isEmpty())
    }

    @Test fun wordsCutOffBeforeTheAnswerAreStillKnownNextTime() {
        val chat = Conversation(clock = { 1_000L })
        fun page() = VoiceSession(scope, face, mic, speaker, { route(it) }, { "sprout" }, { t, f, c -> sent += Triple(t, f, c); reply() },
            moodMs = 40, conversation = chat)
        reply = { kotlinx.coroutines.awaitCancellation() }
        page().apply { inject("i love snails"); cancel() }
        page().apply { inject("i love snails"); cancel() }
        assertTrue("tried again, not said twice", sent.last().third.isEmpty())
        page().apply { inject("what do i love"); cancel() }
        assertEquals(listOf("user" to "i love snails"), sent.last().third)
    }

    @Test fun aFailedAnswerIsNotPartOfTheChatAndOnlyTheLastLinesAreKept() {
        val s = session()
        reply = { GatewayReply("lost", "idle", true) }
        s.inject("one")
        reply = { GatewayReply("Yes!", "idle", false) }
        for (i in 1..5) s.inject("line $i")
        assertEquals(VoiceSession.MAX_TURNS, sent.last().third.size)
        assertTrue(sent.none { (_, _, c) -> c.any { it.second == "lost" } })
        assertEquals("line 2", sent.last().third.first().second)
    }

    @Test fun sheSaysHereYouGoOnlyOnceTheSongPlays() {
        val playing = kotlinx.coroutines.CompletableDeferred<String?>()
        route = { RouteResult.Local(SongRequests.HERE, LocalEffect.PlaySong("a.mp3")) }
        val s = VoiceSession(scope, face, mic, speaker, { route(it) }, { "sprout" }, { _, _, _ -> reply() }, onEffect = { playing.await() })
        s.listen(); mic.final("play the wobbling teapots")
        assertEquals(VoiceState.THINKING, s.state); assertTrue(speaker.said.isEmpty())
        playing.complete(null)
        assertEquals(listOf(SongRequests.HERE), speaker.said)
        speaker.done()
        val broken = VoiceSession(scope, face, mic, speaker, { route(it) }, { "sprout" }, { _, _, _ -> reply() }, onEffect = { error("no player") })
        broken.listen(); mic.final("play the wobbling teapots")
        assertTrue(SongRequests.HERE != speaker.said.last())
    }

    @Test fun aNewHoldWhileASongStartsDropsTheOldLine() {
        val playing = kotlinx.coroutines.CompletableDeferred<String?>()
        route = { RouteResult.Local(SongRequests.HERE, LocalEffect.PlaySong("a.mp3")) }
        val s = VoiceSession(scope, face, mic, speaker, { route(it) }, { "sprout" }, { _, _, _ -> reply() }, onEffect = { playing.await() })
        s.listen(); mic.final("play the wobbling teapots"); s.press(); playing.complete(null)
        assertEquals(VoiceState.LISTENING, s.state); assertTrue(speaker.said.isEmpty())
    }

    @Test fun aMusicRequestTheChatUnderstoodIsDoneNotSpoken() {
        reply = { GatewayReply("old watch line", "happy", false, play = "The Wobbling Teapots") }
        val looked = mutableListOf<String>()
        val s = VoiceSession(scope, face, mic, speaker, { route(it) }, { "sprout" }, { _, _, _ -> reply() }, onEffect = { effects += it; null },
            song = { looked += it; RouteResult.Local(SongRequests.HERE, LocalEffect.PlaySong("a.mp3")) })
        s.listen(); mic.final("I am in the mood for the wobbling teapots")
        assertEquals(listOf("The Wobbling Teapots"), looked)
        assertEquals(listOf<LocalEffect>(LocalEffect.PlaySong("a.mp3")), effects)
        assertEquals(listOf(SongRequests.HERE), speaker.said)
    }

    @Test fun aPlaceTheChatUnderstoodIsShownAndNotSpokenByTheChat() {
        reply = { GatewayReply("old watch line", "happy", false, place = "Bali") }
        val s = VoiceSession(scope, face, mic, speaker, { route(it) }, { "sprout" }, { _, _, _ -> reply() }, onEffect = { effects += it; null }, onArrive = { arrived += it },
            place = ActionRouter()::place)
        s.listen(); mic.final("which bit of the sea is bali in")
        assertEquals("Bali", (effects.single() as LocalEffect.ShowPlace).place.name)
        assertTrue(speaker.said.single().startsWith("Bali is an island in Indonesia."))
    }

    /** The watch's speech engine is slower than the grace: "set alarm" was acted on before "for 8 p.m." arrived. */
    @Test fun aHalfHeardAlarmWaitsForItsTime() {
        val router = ActionRouter(now = { java.time.LocalDateTime.of(2031, 3, 4, 18, 20) })
        route = router::route
        val s = VoiceSession(
            scope, face, mic, speaker, { route(it) }, { "sprout" }, { _, _, _ -> reply() }, { effects += it; null }, { arrived += it },
            releaseGraceMs = 20, releaseMaxMs = 60_000, tailMs = 1, halfSaid = router::halfSaid,
        )
        s.press(); mic.partial("set alarm"); s.release()
        Thread.sleep(150)
        assertEquals(VoiceState.THINKING, s.state)
        assertTrue(effects.isEmpty())
        mic.final("set alarm for 8 p.m.")
        assertEquals(listOf<LocalEffect>(LocalEffect.SetAlarm(20, 0)), effects)
        assertEquals(listOf("Alarm set for 8 PM."), speaker.said)
    }
}
