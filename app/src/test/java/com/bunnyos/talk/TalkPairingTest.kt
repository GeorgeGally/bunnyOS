package com.bunnyos.talk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TalkPairingTest {
    @Test fun challengeKeepsTheSixDigitCodeAndSecret() {
        val c = parseChallenge("""{"id":"i","code":"042917","secret":"s","ttlMs":300000}""")
        assertEquals(TalkChallenge("i", "042917", "s", 300000), c)
    }
    @Test fun challengeRejectsCodesThatAreNotSixDigits() {
        assertThrows(IllegalArgumentException::class.java) { parseChallenge("""{"id":"i","code":"12345","secret":"s","ttlMs":1}""") }
        assertThrows(IllegalArgumentException::class.java) { parseChallenge("""{"id":"i","code":"12345a","secret":"s","ttlMs":1}""") }
    }
    @Test fun pendingPollKeepsWaiting() {
        assertEquals(TalkPoll.Waiting(1200), parsePoll("""{"status":"pending","ttlMs":1200}"""))
    }
    @Test fun lockedPollStops() {
        assertTrue(parsePoll("""{"status":"locked"}""") === TalkPoll.Locked)
    }
    @Test fun pairedPollReturnsTheWatchIdentity() {
        val r = parsePoll("""{"status":"paired","id":"d","member":"child","token":"t"}""")
        assertEquals(TalkPoll.Paired(TalkIdentity("d", "t")), r)
    }
    @Test fun pairedPollRefusesAParentMember() {
        assertThrows(IllegalStateException::class.java) { parsePoll("""{"status":"paired","id":"d","member":"parent-a","token":"t"}""") }
    }
}
