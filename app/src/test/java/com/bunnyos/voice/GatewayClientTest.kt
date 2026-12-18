package com.bunnyos.voice

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GatewayClientTest {
    @Test fun requestMatchesTheGatewayContract() {
        val body = JSONObject(String(GatewayClient.requestBody("hello friend", "sprout",
            listOf("user" to "hi", "assistant" to "Hello!")), Charsets.UTF_8))
        assertEquals("hello friend", body.getString("text"))
        assertEquals("sprout", body.getString("friend"))
        val turns = body.getJSONArray("context")
        assertEquals(2, turns.length())
        assertEquals("assistant", turns.getJSONObject(1).getString("role"))
        assertEquals("Hello!", turns.getJSONObject(1).getString("text"))
        assertEquals(setOf("text", "friend", "context", "today"), body.keys().asSequence().toSet())
    }

    @Test fun theNamesTheParentSetGoWithTheQuestion() = flaky(drop = 0) { url, asked ->
        GatewayClient(url, { "t" }, names = { listOf("Nicky", "Nick-Nick") }).talk("what's my name", "sprout", emptyList())
        val sent = asked.single().getJSONArray("names")
        assertEquals(listOf("Nicky", "Nick-Nick"), (0 until sent.length()).map(sent::getString))
    }

    @Test fun theDateGoesWithEveryQuestion() = flaky(drop = 0) { url, asked ->
        GatewayClient(url, { "t" }, today = { java.time.LocalDate.of(2028, 2, 29) }).talk("hi", "sprout", emptyList())
        val sent = asked.single().getJSONObject("today")
        assertEquals("2028-02-29", sent.getString("date"))
        assertEquals("Tuesday", sent.getString("weekday"))
        assertEquals(java.time.ZoneId.systemDefault().id, sent.getString("timezone"))
    }

    @Test fun theSpecialDayGoesWithTheQuestionAsOneWord() = flaky(drop = 0) { url, asked ->
        GatewayClient(url, { "t" }, occasion = { "christmas" }).talk("why the hat", "sprout", emptyList())
        assertEquals("christmas", asked.single().getString("occasion"))
        GatewayClient(url, { "t" }).talk("why the hat", "sprout", emptyList())
        assertFalse(asked.last().has("occasion"))
    }

    @Test fun parsesAReply() {
        val r = GatewayClient.parseReply("""{"text":" Hi there! ","mood":"happy"}""")
        assertEquals(GatewayReply("Hi there!", "happy", false), r)
        assertTrue(GatewayClient.parseReply("""{"text":"Oops","mood":"idle","fallback":true}""").fallback)
    }

    @Test fun unknownMoodBecomesIdle() {
        assertEquals("idle", GatewayClient.parseReply("""{"text":"ok","mood":"furious"}""").mood)
        assertEquals("idle", GatewayClient.parseReply("""{"text":"ok"}""").mood)
    }

    @Test fun brokenRepliesBecomeASpokenFallback() {
        for (raw in listOf("", "not json", "{}", """{"text":"   "}""", "[1]")) {
            val r = GatewayClient.parseReply(raw)
            assertTrue(raw, r.fallback)
            assertTrue(raw, r.text.isNotBlank())
        }
    }

    @Test fun statusCodesMapToKindLines() {
        assertEquals(GatewayClient.Failure.NOT_SET_UP, GatewayClient.failureFor(401))
        assertEquals(GatewayClient.Failure.BUSY, GatewayClient.failureFor(429))
        assertEquals(GatewayClient.Failure.BROKEN, GatewayClient.failureFor(500))
        assertFalse(GatewayClient.Failure.values().any { it.line.length > 240 })
    }

    @Test fun missingTokenOrUrlNeverTouchesTheNetwork() = kotlinx.coroutines.runBlocking {
        assertTrue(GatewayClient("https://example.invalid", { null }).talk("hi", "sprout", emptyList()).fallback)
        assertTrue(GatewayClient("", { "t" }).talk("hi", "sprout", emptyList()).fallback)
    }

    /** A gateway whose first [drop] connections die after the question was read, like Wi-Fi going away mid-answer. */
    private fun flaky(drop: Int, test: suspend (String, List<JSONObject>) -> Unit) {
        val asked = java.util.Collections.synchronizedList(mutableListOf<JSONObject>())
        java.net.ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1")).use { server ->
            kotlin.concurrent.thread(isDaemon = true) {
                runCatching {
                    while (true) server.accept().use { c ->
                        val input = c.getInputStream().bufferedReader()
                        var length = 0
                        while (true) {
                            val line = input.readLine() ?: break
                            if (line.isEmpty()) break
                            if (line.startsWith("Content-Length:", true)) length = line.substringAfter(':').trim().toInt()
                        }
                        val body = CharArray(length); var n = 0
                        while (n < length) { val r = input.read(body, n, length - n); if (r < 0) break; n += r }
                        if (length > 0) asked += JSONObject(String(body))
                        if (asked.size > drop) {
                            val out = """{"text":"Snails!","mood":"happy"}"""
                            c.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: ${out.length}\r\nConnection: close\r\n\r\n$out".toByteArray())
                        } else c.setSoLinger(true, 0)
                    }
                }
            }
            kotlinx.coroutines.runBlocking { test("http://127.0.0.1:${server.localPort}", asked) }
        }
    }

    @Test fun aDroppedConnectionIsAskedAgainQuietlyAsTheSameQuestion() = flaky(drop = 2) { url, asked ->
        var offline = 2
        val r = GatewayClient(url, { "t" }, online = { offline-- <= 0 }).talk("what do i love", "sprout", emptyList())
        assertEquals(GatewayReply("Snails!", "happy", false), r)
        assertTrue("waited for the network", offline < 0)
        assertEquals("one question to the gateway", 1, asked.map { it.getString("id") }.toSet().size)
        assertTrue(Regex("[A-Za-z0-9-]{8,64}").matches(asked.first().getString("id")))
    }

    @Test fun unreachableGatewayIsAFallbackNotACrash() = kotlinx.coroutines.runBlocking {
        val r = GatewayClient("http://127.0.0.1:1", { "t" }).talk("hi", "sprout", emptyList())
        assertTrue(r.fallback)
        assertEquals("idle", r.mood)
    }

    @Test fun onlyThePlayActionIsTaken() {
        assertEquals("The Dumplings", GatewayClient.parseReply("""{"text":"x","mood":"happy","action":{"type":"play","query":" The Dumplings "}}""").play)
        assertEquals("", GatewayClient.parseReply("""{"text":"","action":{"type":"play"}}""").play)
        assertEquals(80, GatewayClient.parseReply("""{"text":"x","action":{"type":"play","query":"${"a".repeat(200)}"}}""").play!!.length)
        for (raw in listOf("""{"text":"x"}""", """{"text":"x","action":{"type":"open","query":"y"}}""", """{"text":"x","action":"play"}""")) assertEquals(raw, null, GatewayClient.parseReply(raw).play)
    }

    @Test fun aPlaceIsANameAndNothingElse() {
        val r = GatewayClient.parseReply("""{"text":"x","mood":"happy","action":{"type":"show_place","place":" Bali ","lat":1.5,"lon":2.5}}""")
        assertEquals(GatewayReply("x", "happy", false, play = null, place = "Bali"), r)
        for (raw in listOf("""{"text":"x","action":{"type":"show_place"}}""", """{"text":"x","action":{"type":"show_place","place":" "}}""", """{"text":"x","action":{"type":"go","place":"Bali"}}"""))
            assertEquals(raw, null, GatewayClient.parseReply(raw).place)
    }
}
