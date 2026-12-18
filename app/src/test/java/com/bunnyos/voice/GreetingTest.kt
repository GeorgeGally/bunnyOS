package com.bunnyos.voice

import com.bunnyos.friends.face.FaceState
import com.bunnyos.friends.face.FriendFaceController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GreetingTest {
    private var now = 1_000L
    private var names = listOf("Test Child", "Nicky")
    private fun planner(start: Int = 0) = GreetingPlanner({ names }, { now }, start = start)

    @Test fun rotatesThroughNamesAndWordings() {
        val p = planner()
        val said = mutableListOf<String>()
        repeat(6) { said += p.next()!!; now += 31_000 }
        assertEquals(listOf("Hi Test Child!", "Hi Nicky!", "Hello Test Child!", "Hello Nicky!", "Hey Test Child!", "Hey Nicky!"), said)
        assertEquals("Hi Test Child!", p.next())
    }

    @Test fun oncePerThirtySeconds() {
        val p = planner()
        assertNotNull(p.next())
        now += 29_999
        assertNull(p.next())
        now += 2
        assertNotNull(p.next())
    }

    @Test fun noGreetingDuringOrJustAfterAConversation() {
        val p = planner()
        p.noteActivity()
        now += 10_000
        assertNull(p.next())
        now += 21_000
        assertNotNull(p.next())
    }

    @Test fun noNamesMeansOnlyAHappyChirp() {
        names = emptyList()
        val p = planner()
        val said = mutableListOf<String>()
        repeat(4) { said += p.next()!!; now += 31_000 }
        assertTrue(said.all { it in GreetingPlanner.CHIRPS })
        assertEquals(said[0], said[3])
    }

    @Test fun greetingLinesNeverHardCodeAName() {
        assertEquals(listOf("Hi Test Child!", "Hello Test Child!", "Hey Test Child!"), GreetingPlanner.lines(listOf("Test Child")))
        assertTrue(GreetingPlanner.CHIRPS.none { it.contains("%") })
    }

    @Test fun configKeepsOnlyCleanNames() {
        val raw = """{"enabled":true,"gatewayUrl":"https://v.example.test","gatewayToken":"${"t".repeat(40)}","names":[" Test Child ","Nicky","nicky","<b>","Extra","Four"]}"""
        assertEquals(listOf("Test Child", "Nicky", "Extra"), VoiceConfig.parse(raw).names)
        assertEquals(listOf("Test Child", "Nicky", "Extra"), VoiceConfig.decode(VoiceConfig.encode(VoiceConfig.parse(raw))).names)
        assertTrue(VoiceConfig.parse(raw.replace("\"names\"", "\"other\"")).names.isEmpty())
        assertTrue(VoiceConfig.OFF.names.isEmpty())
    }

    @Test fun fileKeyHidesTheName() {
        val k = GreetingAudio.key("bunny", "Hi Test Child!")
        assertTrue(Regex("^[0-9a-f]{32}$").matches(k))
        assertEquals(k, GreetingAudio.key("bunny", " Hi Test Child! "))
        assertFalse(k == GreetingAudio.key("bunny", "Hi Nicky!"))
    }
}

private class GreetMic : Recognizer {
    var starts = 0
    var final: (String) -> Unit = {}
    override fun start(onPartial: (String) -> Unit, onFinal: (String) -> Unit, onError: (String) -> Unit) { starts++; final = onFinal }
    override fun stop() {}
    override fun cancel() {}
}

private class GreetSpeaker : Speaker {
    val said = mutableListOf<String>()
    var done: () -> Unit = {}
    override fun speak(text: String, face: FriendFaceController, onDone: () -> Unit) { said += text; done = onDone }
    override fun stop() {}
}

class GreetingSessionTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val face = FriendFaceController()
    private val mic = GreetMic()
    private val speaker = GreetSpeaker()
    private val sent = mutableListOf<String>()
    private var now = 0L
    private var line: String? = "Hi Test Child!"
    private var conversations = 0

    private fun session() = VoiceSession(
        scope, face, mic, speaker, { RouteResult.Cloud }, { "bunny" },
        { t, _, _ -> sent += t; GatewayReply("ok", "idle", false) },
        listenMs = 60_000, graceMs = 60_000, moodMs = 40, clock = { now },
        greeting = { line.also { line = null } }, onConversation = { conversations++ },
    )

    @After fun end() = scope.cancel()

    @Test fun holdGreetsFirstThenListensWhenTheGreetingEnds() {
        val s = session()
        s.press()
        assertEquals(listOf("Hi Test Child!"), speaker.said)
        assertEquals(VoiceState.SPEAKING, s.state); assertEquals(0, mic.starts)
        speaker.done()
        assertEquals(VoiceState.LISTENING, s.state); assertEquals(1, mic.starts)
        mic.final("what is the moon")
        assertEquals(listOf("what is the moon"), sent) // the greeting never went to the gateway
    }

    @Test fun releaseDuringTheGreetingFinishesItThenRests() {
        val s = session()
        s.press(); now = 400
        s.release()
        // letting go stops the greeting at once and she is ready for the next hold
        assertEquals(VoiceState.IDLE, s.state); assertEquals(0, mic.starts); assertEquals(FaceState.IDLE, face.state)
    }

    @Test fun interruptingTheFriendGetsNoGreeting() {
        line = null
        val s = session()
        s.press(); mic.final("hi")
        assertEquals(VoiceState.SPEAKING, s.state)
        line = "Hi Test Child!"
        s.press()
        assertFalse(speaker.said.contains("Hi Test Child!"))
        assertEquals(VoiceState.LISTENING, s.state)
    }

    @Test fun noGreetingMeansListeningAtOnce() {
        line = null
        val s = session()
        s.press()
        assertEquals(VoiceState.LISTENING, s.state); assertTrue(speaker.said.isEmpty())
    }

    @Test fun aConversationTurnIsReported() {
        line = null
        val s = session()
        s.press(); mic.final("hello")
        assertTrue(conversations >= 1)
    }
}
