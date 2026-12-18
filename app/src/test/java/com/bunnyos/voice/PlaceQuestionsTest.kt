package com.bunnyos.voice

import com.bunnyos.location.CompassWorld
import com.bunnyos.location.Places
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The places are real; Zorbland is invented. */
class PlaceQuestionsTest {
    private val router = ActionRouter()
    private fun effect(text: String) = (router.route(text) as? RouteResult.Local)?.effect
    private fun shown(text: String) = (effect(text) as? LocalEffect.ShowPlace)?.place?.name

    @Test fun whereIsIt() {
        for ((text, name) in listOf(
            "Where is Bali?" to "Bali", "where's Australia" to "Australia", "where is Paris" to "Paris", "show me Africa" to "Africa", "hey bunny, where is Japan please" to "Japan",
            "can you show me Italy on the map" to "Italy", "show me where Egypt is" to "Egypt", "do you know where Brazil is" to "Brazil", "tell me where is India" to "India",
            "find Iceland" to "Iceland", "where are the Philippines" to "Philippines", "where in the world is Peru" to "Peru", "where is Peru in the world" to "Peru", "take me to Hawaii" to "Hawaii",
            "let's go to Antarctica" to "Antarctica", "show me a map of Canada" to "Canada", "where is the North Pole" to "North Pole", "can I see New Zealand" to "New Zealand",
            "where can I find Madagascar" to "Madagascar", "show me Brasil on the globe" to "Brazil", "where is São Paulo" to "Sao Paulo", "where is the United States of America" to "United States",
            "I want to see Kenya on the map" to "Kenya",
        )) assertEquals(text, name, shown(text))
    }

    @Test fun everyPlaceCanBeAskedFor() {
        for (p in Places.all) for (q in listOf("where is ${p.spoken}", "show me ${p.spoken} on the map")) assertEquals(q, p.name, shown(q))
    }

    @Test fun itSaysWhatItIsThenShowsIt() {
        val r = router.route("where is Bali") as RouteResult.Local
        assertTrue(r.reply, r.reply.startsWith("Bali is an island in Indonesia. ") && r.reply.substringAfter(". ") in RouterContent.LOOK)
        val to = EffectMap.destination(r.effect!!)!!
        assertEquals("compass", to.app); assertEquals(CompassWorld.COORDINATES, to.compassLevel); assertEquals("Bali", to.place?.name)
    }

    @Test fun aPlaceNobodyKnows() {
        val unknown = RouteResult.Local(PlaceQuestions.UNKNOWN, null)
        assertEquals(unknown, router.route("show me Zorbland on the map"))
        assertEquals(unknown, router.route("where is Zorbland on the globe"))
        // without the map it may be anything: the chat knows best
        assertEquals(RouteResult.Cloud, router.route("where is Zorbland"))
    }

    @Test fun otherThingsAreLeftAlone() {
        for (t in listOf("where is my teddy", "where is mama", "where is the cat", "show me your house on the map", "where are you from", "where do bunnies live", "I want to go to Japan", "I want to see Japan",
            "I live in Bali", "Bali", "where is the biggest dinosaur in the world", "where is the moon", "what is the capital of France", "find us", "where is everybody", "where is a turkey"))
            assertNull(t, PlaceQuestions.parse(SpeechText.clean(t)))
        for (t in listOf("where am I", "find me", "show me where I am")) assertEquals(t, LocalEffect.OpenPage("location"), effect(t))
        assertEquals(LocalEffect.OpenPage("compass"), effect("where is north"))
        assertEquals(LocalEffect.OpenPage("weather"), effect("show me the weather"))
    }

    @Test fun whatTheChatUnderstoodIsLookedUpHere() {
        assertEquals("Bali", (router.place("Bali").effect as LocalEffect.ShowPlace).place.name)
        assertEquals("Ivory Coast", (router.place("Côte d'Ivoire").effect as LocalEffect.ShowPlace).place.name)
        assertEquals(RouteResult.Local(PlaceQuestions.UNKNOWN, null), router.place("Zorbland"))
        assertEquals(RouteResult.Local(PlaceQuestions.UNKNOWN, null), router.place(""))
    }
}
