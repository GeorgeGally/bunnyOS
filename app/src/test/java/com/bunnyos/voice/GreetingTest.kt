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

    /** The captain: "clicking on friend used to have a hi bunny, hi [her name], chosen from the names". */
    @Test fun aTapSaysHiByNameEvenJustAfterAGreetingAndTheNamesTakeTurns() {
        names = listOf("Pip", "Lulu")
        greeting.next()!!; greeting.greeted() // she said hello by herself on arrival
        now += 1_000; assertNull("not by herself again", greeting.next())
        assertNull("a quick second tap waits", greeting.next(tapped = true))
        val heard = (1..4).map {
            now += Greeting.TAP_GAP_MS
            val line = greeting.next(tapped = true)!!
            greeting.greeted()
            line
        }
        assertTrue(heard.all { "Pip" in it || "Lulu" in it })
        assertTrue("both names", heard.any { "Pip" in it } && heard.any { "Lulu" in it })
        assertTrue("Hi in each", heard.all { it.contains("Hi") || it.contains("Hello") })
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
        assertEquals("never over the child", 1, speaker.here.count { it == "Hi, Nicky!" })
        s.cancel(); s.greet("Hi, Nicky!") { heard++ }; speaker.done()
        assertEquals(1, heard)
    }
}
