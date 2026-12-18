package com.bunnyos.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineVoicePickerTest {
    private fun v(name: String, q: Int = 400, cc: String = "US", lang: String = "en", net: Boolean = false, missing: Boolean = false) =
        VoiceInfo(name, lang, cc, q, net, missing)

    @Test fun neverUsesNetworkMissingOrNonEnglishVoices() {
        val r = OfflineVoicePicker.rank(listOf(v("a-network", net = true), v("b", missing = true), v("c", lang = "fr"), v("d")))
        assertEquals(listOf("d"), r.map { it.name })
    }

    @Test fun neuralAndHighQualityBeatRoboticDefaults() {
        val r = OfflineVoicePicker.rank(listOf(v("en-us-legacy-local", q = 300), v("en-us-x-tpf-local", q = 400), v("en-us-neural-local", q = 400), v("en-gb-x-gba-local", q = 400, cc = "GB")))
        assertEquals("en-us-neural-local", r.first().name)
        assertEquals("en-us-legacy-local", r.last().name)
    }

    @Test fun poolDropsClearlyWorseVoicesAndSlotsWrap() {
        val r = OfflineVoicePicker.rank(listOf(v("good1-local"), v("good2-local"), v("flat-local", q = 200)))
        val pool = OfflineVoicePicker.pool(r)
        assertEquals(2, pool.size)
        assertEquals(OfflineVoicePicker.pick(pool, 0), OfflineVoicePicker.pick(pool, 2))
        assertTrue(OfflineVoicePicker.pick(pool, 3) !== OfflineVoicePicker.pick(pool, 2))
    }

    /** What the captain's watch has installed. */
    @Test fun friendsNeverShareOutAMansVoice() {
        val watch = listOf("gba", "gbb", "gbc", "gbd", "gbg", "rjs").map { v("en-gb-x-$it-local", cc = "GB") }
        val pool = OfflineVoicePicker.pool(OfflineVoicePicker.rank(watch))
        assertEquals(listOf("gba", "gbc", "gbg"), pool.map { it.name.substringAfter("-x-").substringBefore("-") })
    }

    @Test fun nothingInstalledPicksNothing() {
        assertNull(OfflineVoicePicker.pick(OfflineVoicePicker.pool(OfflineVoicePicker.rank(emptyList())), 0))
    }

    @Test fun orderIsStable() {
        val a = OfflineVoicePicker.rank(listOf(v("b-local"), v("a-local")))
        assertEquals(listOf("a-local", "b-local"), a.map { it.name })
    }
}
