package com.bunnyos.voice

import com.bunnyos.location.Place
import com.bunnyos.location.Places

/**
 * "Where is Bali?", "show me Africa", "find Paris on the map": the globe turns to it. Takes words already through
 * [SpeechText.clean]. A name that is not a place ("where is my teddy") is nobody's business here and returns null,
 * unless the map was asked for by name.
 */
internal object PlaceQuestions {
    const val UNKNOWN = "I don't know that place yet. Shall we look for another one?"

    /** [place] is null when a place was clearly asked for, but is not one the globe knows. */
    class Asked(val place: Place?)

    private const val LEAD = "(?:(?:do you know|tell me|show me|i want to know|i want to see|let me see|can i see|can we see|let us see|find out|find|see) )?"
    private const val BE = "(?:is|are)"
    private val WHERE = Regex("${LEAD}where(?:abouts)?(?: in the world| on earth)? (?:$BE (?<a>.+)|(?:can|do) (?:i|we) find (?<b>.+)|(?<c>.+) $BE)")
    private val SHOW = Regex(
        "(?:can (?:i|we) |let us |let me |i want to )?(?:show me|show us|show|find me|find|look for|look at|search for|see|take me to|take us to|go to|fly to|fly me to|travel to|visit|point to|spin to|turn to|zoom in on|zoom to) (?<a>.+)",
    )
    /** Too much a thing to chat about ("I want to see Japan") to leave the Friend for. */
    private val WISH = Regex("i want to .+")
    private val MAP_OF = Regex("(?:(?:a|the) )?(?:map|globe) of (?<a>.+)")
    private val ON_MAP = Regex(" (?:on|in) (?:(?:a|the|my|your) )?(?:(?:gps|world) )?(?:map|globe|gps|atlas)$")
    private val ON_EARTH = Regex(" (?:on|in) (?:the )?(?:earth|world)$")
    /** Somebody's own thing or someone here, which no map has. */
    private val OWN = setOf("my", "your", "our", "his", "her", "their", "a", "an", "some", "any", "this", "that", "i", "we", "me", "you", "it", "he", "she", "they", "here", "there", "everyone", "everybody")

    fun parse(tokens: List<String>): Asked? {
        val text = tokens.joinToString(" ")
        val bare = text.replace(ON_MAP, "")
        val place = bare.replace(ON_EARTH, "")
        val where = WHERE.matchEntire(place)
        val named = where?.let { m -> listOf("a", "b", "c").firstNotNullOfOrNull { m.groups[it]?.value } } ?: SHOW.matchEntire(place)?.groups?.get("a")?.value ?: return null
        val of = MAP_OF.matchEntire(named)?.groups?.get("a")?.value
        val words = (of ?: named).split(' ')
        if (words.any { it in OWN }) return null
        val sure = bare != text || of != null
        if (!sure && where == null && WISH.matches(place)) return null
        val found = Places.find(words, if (sure) Places.Trust.SURE else Places.Trust.MAYBE)
        return if (found != null || sure) Asked(found) else null
    }
}
