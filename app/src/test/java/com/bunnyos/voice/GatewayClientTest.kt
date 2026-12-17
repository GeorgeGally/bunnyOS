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
        assertEquals(setOf("text", "friend", "context"), body.keys().asSequence().toSet())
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

    @Test fun unreachableGatewayIsAFallbackNotACrash() = kotlinx.coroutines.runBlocking {
        val r = GatewayClient("http://127.0.0.1:1", { "t" }).talk("hi", "sprout", emptyList())
        assertTrue(r.fallback)
        assertEquals("idle", r.mood)
    }
}
