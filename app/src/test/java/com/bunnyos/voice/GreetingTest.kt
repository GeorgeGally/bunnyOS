package com.bunnyos.voice

import com.bunnyos.friends.face.FriendFaceController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Invented names only. */
class GreetingTest {
    private var now = 1_000_000L
    private var hour = 9
    private var names = listOf("Nicky")
    private val keep = object : Greeting.Keep { override var at = 0L; override var count = 0 }
    private val greeting = Greeting({ names }, keep, { now }, { hour })

    @Test fun greetsByNameOncePerVisitInVaryingWords() {
        val said = (1..4).map {
            val line = greeting.next()!!
            assertEquals("said again until it was heard to the end", line, greeting.next())
            greeting.greeted()
            now += Greeting.GAP_MS - 1; assertNull("not on every visit to the page", greeting.next())
            now += 1
            line
        }
        assertEquals("Hi, Nicky!", said.first())
        assertEquals(4, said.toSet().size); assertTrue(said.all { "Nicky" in it })
        hour = 22; assertNull("not by herself at night", greeting.next()); assertTrue(greeting.next(tapped = true) != null); hour = 9
        names = emptyList(); assertNull(greeting.next())
    }

    @Test fun theNameStaysOnTheWatchAndAPressCutsTheGreetingOff() {
        val speaker = FakeSpeaker(); val mic = FakeRecognizer(); var heard = 0
        val s = VoiceSession(CoroutineScope(Dispatchers.Unconfined), FriendFaceController(), mic, speaker, { RouteResult.Cloud }, { "bunny" },
            { _, _, context -> assertTrue(context.isEmpty()); GatewayReply("Hi!", "idle", false) })
        s.greet("Hi, Nicky!") { heard++ }
        assertEquals(listOf("Hi, Nicky!"), speaker.here); assertTrue(speaker.said.isEmpty())
        s.press()
        assertEquals(VoiceState.LISTENING, s.state); assertEquals(0, heard)
        s.greet("Hi, Nicky!") { heard++ }
        assertEquals("never over the child", 1, speaker.here.size)
        s.cancel(); s.greet("Hi, Nicky!") { heard++ }; speaker.done()
        assertEquals(1, heard)
    }
}
