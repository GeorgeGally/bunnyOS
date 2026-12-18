package com.bunnyos.location

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

/** How large a place is, and so how far in the globe goes to show it: [zoom] times the whole globe. */
enum class PlaceKind(val zoom: Float) { CONTINENT(1.35f), REGION(2.2f), COUNTRY(2.6f), ISLAND(3.2f), CITY(3.2f) }

/** Somewhere on the Earth that everybody knows. [says] completes a sentence that starts with [spoken]. */
data class Place(val name: String, val spoken: String, val lat: Double, val lon: Double, val kind: PlaceKind, val says: String) {
    /** "Bali is an island in Indonesia." */
    val line get() = "${spoken.replaceFirstChar { it.uppercase(Locale.ROOT) }} $says."
}

/** Finds a place by what a child, or the chat, calls it. Everything is in [PlaceTable]; nothing is looked up anywhere else. */
object Places {
    /** What was asked for has to be this close: [SURE] the words can only be a place, [MAYBE] they may be a person or a toy. */
    enum class Trust(internal val shortest: Int, internal val alike: Double) { SURE(5, 0.75), MAYBE(7, 0.85) }

    val all: List<Place> by lazy {
        read(PlaceTable.CONTINENTS, PlaceKind.CONTINENT, "") + read(PlaceTable.COUNTRIES, PlaceKind.COUNTRY, "is a country in") +
            read(PlaceTable.ISLANDS, PlaceKind.ISLAND, "is an island in") + read(PlaceTable.CITIES, PlaceKind.CITY, "is a city in") +
            read(PlaceTable.REGIONS, PlaceKind.REGION, "")
    }

    /** Every name and alias, as [key] makes it. */
    internal val index: Map<String, Place> by lazy { all; names.associate { it } }

    private val names = ArrayList<Pair<String, Place>>()

    private fun read(table: String, kind: PlaceKind, usual: String): List<Place> = table.trim().lines().map { line ->
        val f = line.split('|')
        val says = if (f[3].startsWith("=")) f[3].drop(1) else "$usual ${f[3]}"
        val place = Place(f[0].removePrefix("the "), f[0], f[1].toDouble(), f[2].toDouble(), kind, says)
        (listOf(f[0]) + f.getOrNull(4).orEmpty().split(',').filter { it.isNotEmpty() }).forEach { names += key(words(it)) to place }
        place
    }

    private fun words(s: String) = s.lowercase(Locale.ROOT).split(' ', '-')

    /** The letters alone, as the recogniser may split or join words; "St" is "Saint" and "the" says nothing. */
    private fun key(words: List<String>) = words.filterNot { it == "the" }.joinToString("") { if (it == "st") "saint" else if (it == "mt") "mount" else it }

    private val SORT = setOf("island", "islands", "city", "country", "continent", "town", "land", "state")

    /** The place [words] (lowercase, without accents) name, or null. */
    fun find(words: List<String>, trust: Trust = Trust.MAYBE): Place? {
        val said = words.filterNot { it == "the" }
        if (said.isEmpty()) return null
        exact(said)?.let { return it }
        // "the island of Bali", "Bali island"
        if (said.size > 2 && said[0] in SORT && said[1] in setOf("of", "called")) return find(said.drop(2), trust)
        if (said.size > 1 && said.last() in SORT) exact(said.dropLast(1))?.let { return it }
        // "Paris in France", "Paris France"
        for (i in 1 until said.size) {
            val left = exact(said.take(i)) ?: continue
            if (exact(said.drop(i).let { if (it.size > 1 && it[0] == "in") it.drop(1) else it }) != null) return left
        }
        return like(key(said), trust)
    }

    private fun exact(words: List<String>) = index[key(words)]

    /** A name with a letter or so wrong; never when two places fit equally well. */
    private fun like(said: String, trust: Trust): Place? {
        if (said.length < trust.shortest) return null
        val near = index.entries.filter { it.key[0] == said[0] && it.key.length >= trust.shortest }
            .map { it.value to com.bunnyos.voice.SongMatch.alike(said, it.key) }.filter { it.second >= trust.alike }
        val top = near.maxOfOrNull { it.second } ?: return null
        return near.filter { it.second == top }.map { it.first }.distinct().singleOrNull()
    }
}

/** The place the globe has been asked to show, until the child goes back to their own. */
object PlaceNav {
    var wanted by mutableStateOf<Place?>(null)
}
