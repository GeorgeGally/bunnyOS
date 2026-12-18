package com.bunnyos.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin

class PlacesTest {
    private fun find(name: String, trust: Places.Trust = Places.Trust.MAYBE) = Places.find(name.lowercase().split(' ', '-'), trust)?.name
    private fun place(name: String) = Places.all.single { it.name == name }
    private fun GlobeMotion.run(seconds: Float) { repeat((seconds / 0.02f + 0.5f).toInt()) { step(0.02f) } }

    // the table

    @Test fun everyPlaceIsSomewhereAndFoundByItsOwnName() {
        for (p in Places.all) {
            assertTrue(p.name, p.lat in -90.0..90.0 && p.lon in -180.0..180.0 && p.says.isNotBlank() && '|' !in p.says)
            assertEquals(p.name, find(p.name))
        }
        assertEquals(Places.all.size, Places.all.map { it.name }.distinct().size)
        assertTrue(Places.all.count { it.kind == PlaceKind.COUNTRY } >= 195)
        assertTrue(Places.all.count { it.kind == PlaceKind.CITY } >= 150)
        assertEquals(7, Places.all.count { it.kind == PlaceKind.CONTINENT })
    }

    @Test fun noNameMeansTwoPlaces() {
        val names = listOf(PlaceTable.CONTINENTS, PlaceTable.REGIONS, PlaceTable.COUNTRIES, PlaceTable.ISLANDS, PlaceTable.CITIES)
            .flatMap { it.trim().lines() }.flatMap { l -> l.split('|').let { f -> listOf(f[0]) + f.getOrNull(4).orEmpty().split(',').filter { it.isNotEmpty() } } }
            .map { it.lowercase().removePrefix("the ").replace(" ", "").replace("-", "") }
        assertEquals(emptyList<String>(), names.groupBy { it }.filter { it.value.size > 1 }.keys.toList())
    }

    /** A slip in a coordinate would put a city outside the country it is said to be in. */
    @Test fun citiesAreNearTheirCountry() {
        val big = setOf("Russia", "America", "Canada", "Australia", "Brazil", "China", "Argentina")
        for (p in Places.all.filter { it.kind == PlaceKind.CITY && it.says.startsWith("is a city in ") }) {
            val where = p.says.removePrefix("is a city in ")
            val home = Places.find(where.lowercase().split(' '))!!
            assertTrue("${p.name} $where ${apart(p, home)}", apart(p, home) < if (where in big) 70 else 16)
        }
    }

    private fun apart(a: Place, b: Place): Double {
        fun r(d: Double) = Math.toRadians(d)
        return Math.toDegrees(acos((sin(r(a.lat)) * sin(r(b.lat)) + cos(r(a.lat)) * cos(r(b.lat)) * cos(r(a.lon - b.lon))).coerceIn(-1.0, 1.0)))
    }

    @Test fun otherWaysToSayIt() {
        for ((said, name) in listOf("holland" to "Netherlands", "the netherlands" to "Netherlands", "usa" to "United States", "new york city" to "New York",
            "st lucia" to "Saint Lucia", "newzealand" to "New Zealand", "hong kong" to "Hong Kong", "bali island" to "Bali", "island of bali" to "Bali", "paris in france" to "Paris",
            "paris france" to "Paris", "bar lee" to "Bali", "mexico city" to "Mexico City", "mexico" to "Mexico", "amazon" to "Amazon Rainforest")) assertEquals(said, name, find(said))
    }

    @Test fun aSlipOfTheEarIsForgivenButNotAGuess() {
        assertEquals("Australia", find("austrailia")); assertEquals("Austria", find("austria"))
        assertEquals("Indonesia", find("indoneesia"))
        assertEquals("Brazil", find("brazzil", Places.Trust.SURE))
        for (s in listOf("zorbland", "mulan", "merlin", "frances", "the child", "teddy", "mama", "santa", "daddy", "")) assertNull(s, find(s))
        assertNull(find("wobbleton", Places.Trust.SURE))
    }

    @Test fun whatIsSaid() {
        assertEquals("Bali is an island in Indonesia.", place("Bali").line)
        assertEquals("The Netherlands is a country in Europe.", place("Netherlands").line)
        assertEquals("Paris is a city in France.", place("Paris").line)
    }

    @Test fun longNamesTakeTwoLines() {
        assertEquals(listOf("Bali"), GlobeWords.lines("Bali"))
        assertEquals(listOf("Papua New", "Guinea"), GlobeWords.lines("Papua New Guinea"))
        assertEquals(listOf("Liechtensteiner"), GlobeWords.lines("Liechtensteiner"))
    }

    // the globe turning to one

    @Test fun itSpinsOnceRoundThenDropsAPinAndGoesIn() {
        val m = GlobeMotion()
        val bali = place("Bali")
        m.show(bali)
        var turned = 0f
        var last = m.lon
        while (!m.zoomedIn) { m.step(0.02f); turned += abs(GlobeMotion.wrap(m.lon - last)); last = m.lon; if (!m.zoomedIn) { assertEquals(0f, m.zoom, 0f); assertEquals(0f, m.drop, 0f) } }
        assertTrue("$turned", turned > 359f)
        m.run(0.7f)
        assertEquals(1f, m.zoom, 0f); assertEquals(1f, m.drop, 0f)
        assertEquals(-8.4f, m.lat, 1e-3f); assertEquals(115.2f, m.lon, 1e-2f)
        assertTrue(m.settled && m.showing)
        assertFalse(m.placed)
    }

    @Test fun theNextTapGoesBackToTheChildsOwnPin() {
        val m = GlobeMotion()
        m.show(place("Paris"))
        m.run(1f)
        m.place(22.3, 114.2) // found meanwhile: the place stays
        m.run(3f)
        assertEquals(2.4f, m.lon, 1e-2f)
        m.place(22.31, 114.21)
        assertEquals(2.4f, m.lon, 1e-2f)
        assertTrue(m.tap())
        m.run(1.3f)
        assertNull(m.shown); assertFalse(m.zoomedIn)
        assertEquals(114.21f, m.lon, 1e-2f); assertEquals(22.31f, m.lat, 1e-2f)
        // and then it is the same globe as ever
        assertTrue(m.tap()); m.run(0.5f)
        assertTrue(m.zoomedIn); assertEquals(1f, m.zoom, 0f)
    }

    @Test fun aTapWhileItSpinsStopsIt() {
        val m = GlobeMotion()
        m.show(place("Japan")); m.run(1f)
        assertFalse(m.turnable)
        m.tap(); m.run(5f)
        assertNull(m.shown); assertFalse(m.zoomedIn); assertTrue(m.turnable)
    }

    @Test fun aPositionFoundAfterwardsIsFaced() {
        val m = GlobeMotion()
        m.show(place("Peru")); m.run(4f); m.tap(); m.run(0.1f)
        m.place(22.3, 114.2); m.run(1.3f)
        assertEquals(114.2f, m.lon, 1e-2f)
    }

    @Test fun calmGoesStraightThere() {
        val m = GlobeMotion()
        m.show(place("South Pole"))
        repeat(4) { m.step(0.02f, calm = true) }
        assertEquals(1f, m.zoom, 0f); assertEquals(1f, m.drop, 0f); assertEquals(-90f, m.lat, 1e-3f)
    }

    @Test fun anotherPlaceCanFollow() {
        val m = GlobeMotion()
        m.show(place("Peru")); m.run(4f)
        m.show(place("Kenya")); assertNotEquals(1f, m.drop); m.run(4f)
        assertEquals("Kenya", m.shown?.name); assertEquals(37.8f, m.lon, 1e-2f)
    }
}
