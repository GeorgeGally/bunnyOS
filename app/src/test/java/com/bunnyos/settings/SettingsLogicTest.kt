package com.bunnyos.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SettingsLogicTest {
    private fun bt(address: String, name: String?, kind: DeviceKind = DeviceKind.HEADPHONES, bonded: Boolean = false, connected: Boolean = false, rssi: Int = -60) =
        BtItem(address, name, kind, bonded, connected, rssi)

    @Test fun nearbyShowsHeadphonesFirstAndSkipsTheNamelessAndThePaired() {
        val all = listOf(bt("a", "Laptop", DeviceKind.OTHER, rssi = -30), bt("b", "Far buds", rssi = -90), bt("c", "Near buds", rssi = -40),
            bt("d", null, DeviceKind.OTHER), bt("e", " ", DeviceKind.OTHER), bt("f", "Boom box", DeviceKind.SPEAKER), bt("g", "Mine", bonded = true))
        assertEquals(listOf("Near buds", "Far buds", "Boom box", "Laptop"), BtLogic.nearby(all).map { it.name })
        assertEquals(listOf("Mine"), BtLogic.mine(all).map { it.name })
    }

    @Test fun headphonesShowEvenBeforeTheirNameIsKnown() =
        assertEquals(listOf("a"), BtLogic.nearby(listOf(bt("a", null), bt("b", null, DeviceKind.OTHER))).map { it.address })

    @Test fun earbudsHeardUnderSeveralAddressesAreOneRow() {
        val left = bt("l", "Ear", DeviceKind.OTHER, rssi = -50).copy(lowEnergy = true)
        val right = bt("r", "Ear", DeviceKind.OTHER, rssi = -40).copy(lowEnergy = true)
        assertEquals(listOf("r"), BtLogic.nearby(listOf(left, right)).map { it.address })
        assertEquals(listOf("c"), BtLogic.nearby(listOf(left, right, bt("c", "Ear", rssi = -70))).map { it.address })
        assertEquals(emptyList<BtItem>(), BtLogic.nearby(listOf(left, right, bt("c", "Ear", bonded = true))))
    }

    @Test fun onlyConnectedHeadphonesOrSpeakersHoldOffLooking() {
        assertFalse(BtLogic.listening(listOf(bt("p", "Phone", DeviceKind.OTHER, bonded = true, connected = true), bt("h", "Ear", bonded = true))))
        assertTrue(BtLogic.listening(listOf(bt("h", "Ear", bonded = true, connected = true))))
    }

    private fun search(vararg events: SearchEvent) = events.fold<SearchEvent, Search>(Search.Idle, SearchLogic::next)

    @Test fun lookingEndsAfterItsRounds() {
        assertEquals(Search.Looking(1), search(SearchEvent.BEGIN))
        assertEquals(Search.Looking(2), search(SearchEvent.BEGIN, SearchEvent.ROUND_OVER))
        assertEquals(Search.Done, search(SearchEvent.BEGIN, SearchEvent.ROUND_OVER, SearchEvent.ROUND_OVER))
    }

    @Test fun lookingEndsEvenWhenTheRadioSaysNothing() =
        assertEquals(Search.Done, search(SearchEvent.BEGIN, SearchEvent.TIME_UP))

    @Test fun aNewLookStartsFromTheFirstRound() {
        assertEquals(Search.Looking(1), search(SearchEvent.BEGIN, SearchEvent.TIME_UP, SearchEvent.BEGIN))
        assertEquals(Search.Looking(1), search(SearchEvent.BEGIN, SearchEvent.ROUND_OVER, SearchEvent.STOP, SearchEvent.BEGIN))
    }

    @Test fun lateNewsDoesNotRestartAStoppedSearch() {
        assertEquals(Search.Idle, search(SearchEvent.BEGIN, SearchEvent.STOP, SearchEvent.ROUND_OVER, SearchEvent.TIME_UP))
        assertEquals(Search.Done, search(SearchEvent.BEGIN, SearchEvent.TIME_UP, SearchEvent.ROUND_OVER))
    }

    @Test fun connectedDevicesLeadTheOnesThatArePaired() =
        assertEquals(listOf("Zed", "Alpha"), BtLogic.mine(listOf(bt("a", "Alpha", bonded = true), bt("z", "Zed", bonded = true, connected = true))).map { it.name })

    @Test fun kindsComeFromBluetoothsOwnClasses() {
        assertEquals(DeviceKind.HEADPHONES, BtLogic.kind(0x0400, 0x0418))
        assertEquals(DeviceKind.HEADPHONES, BtLogic.kind(0x0400, 0x0404))
        assertEquals(DeviceKind.SPEAKER, BtLogic.kind(0x0400, 0x0414))
        assertEquals(DeviceKind.OTHER, BtLogic.kind(0x0200, 0x020C))
        assertEquals(DeviceKind.HEADPHONES, BtLogic.kind(0x1F00, 0x1F00, audioService = true))
        assertEquals(DeviceKind.OTHER, BtLogic.kind(null, null))
    }

    private fun run(vararg events: PairEvent) = events.fold<PairEvent, Pairing>(Pairing.Idle, PairLogic::next)

    @Test fun headphonesWithoutACodePairStraightThrough() =
        assertEquals(Pairing.Done("a"), run(PairEvent.Start("a"), PairEvent.Bonded("a")))

    @Test fun aPinIsAskedForSentAndThenPairs() {
        assertEquals(Pairing.AskPin("a"), run(PairEvent.Start("a"), PairEvent.Request("a", PairLogic.VARIANT_PIN, 0)))
        assertEquals(Pairing.Working("a"), run(PairEvent.Start("a"), PairEvent.Request("a", PairLogic.VARIANT_PIN, 0), PairEvent.PinSent("a")))
        assertEquals(Pairing.Failed("a"), run(PairEvent.Start("a"), PairEvent.Request("a", PairLogic.VARIANT_PIN, 0), PairEvent.PinSent("a"), PairEvent.Lost("a")))
    }

    @Test fun codesKeepTheirLeadingNoughts() {
        assertEquals(Pairing.ShowCode("a", "000042"), run(PairEvent.Start("a"), PairEvent.Request("a", PairLogic.VARIANT_CONFIRM, 42)))
        assertEquals(Pairing.ShowCode("a", "0042"), run(PairEvent.Start("a"), PairEvent.Request("a", PairLogic.VARIANT_SHOW_PIN, 42)))
    }

    @Test fun newsOfAnotherDeviceOrAfterTheEndChangesNothing() {
        assertEquals(Pairing.Working("a"), run(PairEvent.Start("a"), PairEvent.Bonded("b"), PairEvent.Lost("b"), PairEvent.Request("b", 0, 0)))
        assertEquals(Pairing.Idle, run(PairEvent.Request("a", 0, 0)))
        assertEquals(Pairing.Done("a"), run(PairEvent.Start("a"), PairEvent.Bonded("a"), PairEvent.Lost("a")))
        assertEquals(Pairing.Working("a"), run(PairEvent.Start("a"), PairEvent.Lost("a"), PairEvent.Start("a")))
    }

    @Test fun wifiSecurityIsReadFromWhatTheNetworkAnnounces() {
        assertEquals(Security.PSK, WifiLogic.security("[WPA2-PSK-CCMP][ESS]"))
        assertEquals(Security.PSK, WifiLogic.security("[WPA2-PSK+SAE-CCMP][ESS]"))
        assertEquals(Security.SAE, WifiLogic.security("[RSN-SAE-CCMP][ESS]"))
        assertEquals(Security.OPEN, WifiLogic.security("[ESS]"))
        assertEquals(Security.UNSUPPORTED, WifiLogic.security("[WPA2-EAP/SHA1-CCMP][ESS]"))
        assertEquals(Security.UNSUPPORTED, WifiLogic.security("[WEP][ESS]"))
    }

    @Test fun eachNetworkIsOneRowWithTheConnectedAndSavedOnesFirst() {
        val seen = listOf(Sighting("Cafe", "[ESS]", -50), Sighting("Home", "[WPA2-PSK]", -85), Sighting("Home", "[WPA2-PSK]", -65),
            Sighting("", "[ESS]", -40), Sighting("Work", "[WPA2-EAP]", -40), Sighting("Gran", "[WPA2-PSK]", -75))
        val list = WifiLogic.list(seen, saved = setOf("Home", "Gran", "Away"), connected = "Gran")
        assertEquals("saved but out of range goes below everything in range", listOf("Gran", "Home", "Cafe", "Away"), list.map { it.name })
        assertEquals(2, list[1].level)
        assertTrue(list[0].connected)
        assertTrue(list[3].saved && !list[3].near)
        assertFalse(list[2].saved)
    }

    /** The captain's watch asked again for the password of a network its own set-up had saved, which the helper may not change. */
    @Test fun aSavedNetworkIsNeverAskedForItsPasswordAndOneOutOfRangeIsSaidSo() {
        val list = WifiLogic.list(listOf(Sighting("Home", "[WPA2-PSK]", -60), Sighting("Cafe", "[ESS]", -50), Sighting("Next door", "[WPA2-PSK]", -85)),
            saved = setOf("Home", "Tulip-Lane_7B1D"), connected = null)
        val by = list.associateBy { it.name }
        assertFalse(WifiLogic.asksPassword(by.getValue("Home")))
        assertFalse(WifiLogic.asksPassword(by.getValue("Tulip-Lane_7B1D")))
        assertFalse(WifiLogic.asksPassword(by.getValue("Cafe")))
        assertTrue(WifiLogic.asksPassword(by.getValue("Next door")))
        assertFalse("saved, and not in the scan", by.getValue("Tulip-Lane_7B1D").near)
        assertTrue("seen, weakly", by.getValue("Next door").near && by.getValue("Next door").level == 1)
    }

    /** The captain: "wifi on watch shows 1 black dot even if the wifi is unavailable - so it looks like its available just with a weak signal". */
    @Test fun onlyANetworkInRangeShowsAnySignalAndTheWeakestInRangeShowsOne() {
        val list = WifiLogic.list(listOf(Sighting("Far", "[WPA2-PSK]", -95), Sighting("Near", "[WPA2-PSK]", -50)),
            saved = setOf("Gone"), connected = "Gone")
        val by = list.associateBy { it.name }
        assertEquals("not in the scan: no signal at all", 0, by.getValue("Gone").level)
        assertFalse(by.getValue("Gone").near)
        assertEquals("in range but faint: one, weak", 1, by.getValue("Far").level)
        assertEquals(3, by.getValue("Near").level)
    }

    /**
     * The captain tapped Sunny-Meadow-4A2C and the watch joined Tulip-Lane_7B1D: a scan, or the saved names arriving
     * from the helper, re-sorted the rows under the tap. Rows now keep their place while the page is up.
     */
    @Test fun aScanDoesNotMoveTheRowsUnderAFinger() {
        val first = WifiLogic.list(listOf(Sighting("Sunny-Meadow-4A2C", "[WPA2-PSK]", -55), Sighting("Cafe", "[ESS]", -70)), saved = emptySet(), connected = null)
        assertEquals(listOf("Sunny-Meadow-4A2C", "Cafe"), first.map { it.name })
        val later = WifiLogic.list(listOf(Sighting("Sunny-Meadow-4A2C", "[WPA2-PSK]", -75), Sighting("Cafe", "[ESS]", -50), Sighting("New", "[ESS]", -40)),
            saved = setOf("Tulip-Lane_7B1D"), connected = null)
        assertEquals(listOf("Sunny-Meadow-4A2C", "Cafe", "New", "Tulip-Lane_7B1D"), WifiLogic.steady(first, later).map { it.name })
        val joined = WifiLogic.list(listOf(Sighting("Sunny-Meadow-4A2C", "[WPA2-PSK]", -75), Sighting("Cafe", "[ESS]", -50)), saved = setOf("Cafe"), connected = "Cafe")
        assertEquals("the one joined comes first", listOf("Cafe", "Sunny-Meadow-4A2C"), WifiLogic.steady(first, joined).map { it.name })
    }

    /** The helper's words: "Wrong password" only when the watch says so, never for any failure. */
    @Test fun eachReasonTheHelperGivesHasItsOwnMessage() {
        assertEquals(Joining.WRONG, WifiLogic.missed("password"))
        assertEquals(Joining.AWAY, WifiLogic.missed("range"))
        assertEquals(Joining.LOCKED, WifiLogic.missed("locked"))
        assertEquals(Joining.FAILED, WifiLogic.missed(null))
        assertEquals(Joining.FAILED, WifiLogic.missed("anything else"))
    }

    @Test fun passwordLengthsAndNames() {
        assertFalse(WifiLogic.passwordOk("1234567")); assertTrue(WifiLogic.passwordOk("12345678"))
        assertTrue(WifiLogic.passwordOk("x".repeat(63))); assertFalse(WifiLogic.passwordOk("x".repeat(64)))
        assertEquals("Lab net", WifiLogic.cleanName("\"Lab net\""))
        assertNull(WifiLogic.cleanName("<unknown ssid>")); assertNull(WifiLogic.cleanName(null))
    }

    /** Wear OS turns Wi-Fi back on unless the airplane setting holds it off; Bluetooth has to come through that unchanged. */
    @Test fun wifiOffGoesThroughAirplaneAndLeavesBluetoothAsItWas() {
        assertEquals(RadioPlan(airplane = true, bluetooth = true), RadioLogic.wifi(false, Radios(true, true)))
        assertEquals(RadioPlan(airplane = true, bluetooth = false), RadioLogic.wifi(false, Radios(true, false)))
        assertEquals(RadioPlan(airplane = false, wifi = true, bluetooth = false), RadioLogic.wifi(true, Radios(false, false)))
    }

    @Test fun everyBrightnessStepReadsBackAsItself() {
        for (step in 1..ScreenLogic.STEPS) assertEquals(step, ScreenLogic.step(ScreenLogic.brightness(step)))
    }

    @Test fun brightnessChangesEvenWhenTheWatchRefusesTheSetting() {
        for (step in 1..ScreenLogic.STEPS) {
            assertEquals(step, ScreenLogic.keep(step) { false })
            assertNull(ScreenLogic.keep(step) { true })
        }
        assertEquals(ScreenLogic.STEPS, ScreenLogic.keep(ScreenLogic.STEPS + 1) { false })
        assertEquals(1, ScreenLogic.keep(0) { false })
        val windows = (1..ScreenLogic.STEPS).map(ScreenLogic::window)
        assertEquals(windows.sorted().distinct(), windows)
        assertTrue(windows.all { it > 0f && it <= 1f })
        assertEquals(-1f, ScreenLogic.window(null))
    }

    /** Volume, Bluetooth, Wi-Fi and Brightness belong to the child: nothing on them may lead to "Ask a grown-up". */
    @Test fun noSettingsPageSendsTheChildToAGrownUp() {
        val main = listOf(File("src/main/java/com/bunnyos"), File("app/src/main/java/com/bunnyos")).first { it.isDirectory }
        val page = File(main, "settings/SettingsPage.kt").readText()
        // the one mention is the page itself being drawn
        val mentions = page.lines().filter { "SETUP" in it || "grown-up" in it }
        assertEquals(1, mentions.size)
        assertTrue(mentions.single().trim().startsWith("else -> SettingsMessage("))
        val others = File(main, "settings").listFiles()!!.filter { it.name !in listOf("SettingsPage.kt", "SettingsLogic.kt") } + File(main, "volume").listFiles()!!
        for (file in others) file.readText().let { assertFalse(file.name, "SETUP" in it || "grown-up" in it) }
    }

    @Test fun theKeyboardReachesEveryCharacterAPasswordMayHave() {
        val reachable = KeyLogic.groups.flatMap(KeyLogic::characters)
        assertEquals((' '..'~').toSet(), reachable.toSet())
        assertEquals(reachable.size, reachable.toSet().size)
        assertTrue(KeyLogic.groups.all { KeyLogic.characters(it).size <= 12 })
    }

    @Test fun onlyADragThatStartsAtTheEndOfAListLeavesIt() {
        val turn = EndTurn(30f)
        turn.drag(0f, -50f); assertEquals(1, turn.end())
        turn.drag(0f, 50f); assertEquals(-1, turn.end())
        turn.drag(-80f, -50f); assertEquals(0, turn.end())
        turn.drag(0f, -20f); assertEquals(0, turn.end())
        // what one drag left over does not count towards the next
        turn.drag(0f, -20f); assertEquals(0, turn.end())
        turn.drag(0f, -20f); turn.start(); turn.drag(0f, -20f); assertEquals(0, turn.end())
    }

    /** Every letter one wide, so [room] is a number of letters. */
    private fun name(text: String, room: Int) = NameLogic.lines(text, room.toFloat()) { it.length.toFloat() }

    @Test fun aShortNameStaysOnOneLine() {
        assertEquals(listOf("Home"), name("Home", 8))
        assertEquals(listOf("Homework"), name("Homework", 8))
        assertEquals(listOf(""), name("", 8))
    }

    @Test fun aLongNameBreaksWhereItReadsBest() {
        assertEquals(listOf("Granny", "Upstairs"), name("Granny Upstairs", 8))
        assertEquals(listOf("guest-", "network"), name("guest-network", 8))
        assertEquals(listOf("Vodafone", "Mobile"), name("VodafoneMobile", 10))
        // no seam at all, or one that would lose letters: the line is filled instead
        assertEquals(listOf("abcdefgh", "ijkl"), name("abcdefghijkl", 8))
        assertEquals(listOf("My abcde", "fghijkl"), name("My abcdefghijkl", 8))
    }

    @Test fun aNameTooLongForTwoLinesEndsInAnEllipsis() {
        assertEquals(listOf("Hopping", "Bunny F\u2026"), name("Hopping Bunny Family Wi-Fi", 8))
        // a word is not split just to fill the line, unless it has no space to break at
        assertEquals(listOf("The", "Hopping\u2026"), name("The Hopping Bunny Family Wi-Fi", 8))
        assertEquals(listOf("abcdefgh", "ijklmno\u2026"), name("abcdefghijklmnopqrstuvwxyz", 8))
    }

    @Test fun noLineIsEverWiderThanItsRoom() {
        val names = listOf("x".repeat(32), "The Hopping Bunny Family Wi-Fi 5G", "VodafoneMobileWiFi-2.4GHz", "a b c d e f g h i j k l m n o p", "\uD83D\uDC30".repeat(8))
        for (text in names) for (room in 2..34) {
            val lines = name(text, room)
            assertTrue("$text in $room: $lines", lines.size <= 2 && lines.all { it.length <= room && it.isNotEmpty() })
            assertTrue("$text in $room: $lines", lines.none { it.removeSuffix("\u2026").lastOrNull()?.isHighSurrogate() == true })
        }
    }
}
