package com.bunnyos.voice

import org.junit.Assert.*
import org.junit.Test

class VoiceConfigTest {
    private val token = "a".repeat(40)

    @Test fun offUnlessServerSaysOnWithToken() {
        assertEquals(VoiceConfig.OFF, VoiceConfig.parse("""{"enabled":false}"""))
        assertEquals(VoiceConfig.OFF, VoiceConfig.parse("""{}"""))
        assertEquals(VoiceConfig.OFF, VoiceConfig.parse("""{"enabled":true}"""))
        assertEquals(VoiceConfig.OFF, VoiceConfig.parse("""{"enabled":true,"gatewayToken":"short"}"""))
        assertEquals(VoiceConfig.OFF, VoiceConfig.parse("not json"))
        assertEquals(VoiceConfig.OFF, VoiceConfig.parse("""{"enabled":"yes","gatewayToken":"$token"}"""))
    }

    @Test fun onCarriesUrlAndToken() {
        val c = VoiceConfig.parse("""{"enabled":true,"gatewayUrl":"https://voice.example.test","gatewayToken":"$token"}""")
        assertTrue(c.enabled); assertEquals("https://voice.example.test", c.gatewayUrl); assertEquals(token, c.gatewayToken)
    }

    @Test fun badGatewayUrlFallsBackToDefault() {
        for (u in listOf("http://voice.example.test", "https://u:p@voice.example.test", "https://voice.example.test/x", "https://voice.example.test?a=1", "javascript:1", "")) {
            val c = VoiceConfig.parse("""{"enabled":true,"gatewayUrl":"$u","gatewayToken":"$token"}""")
            assertNull(u, c.gatewayUrl)
        }
        assertEquals("https://voice.example.test:8443", VoiceConfig.cleanUrl("https://voice.example.test:8443/"))
    }

    /** The server address comes from the build, not the source: either none, or a clean https origin. */
    @Test fun defaultUrlIsEmptyOrAnHttpsOrigin() {
        val url = VoiceConfig.DEFAULT_URL
        assertTrue(url.isEmpty() || VoiceConfig.cleanUrl(url) == url)
    }

    @Test fun noServerAddressSaysNotSetUp() = kotlinx.coroutines.runBlocking {
        assertEquals(GatewayClient.fallback(GatewayClient.Failure.NOT_SET_UP), GatewayClient("", { token }).talk("hi", "sprout", emptyList()))
    }

    @Test fun storedFormRoundTripsAndCorruptionMeansOff() {
        val on = VoiceConfig(true, "https://voice.example.test", token)
        assertEquals(on, VoiceConfig.decode(VoiceConfig.encode(on)))
        assertEquals(VoiceConfig.OFF, VoiceConfig.decode(VoiceConfig.encode(VoiceConfig.OFF)))
        assertEquals(VoiceConfig.OFF, VoiceConfig.decode(null))
        assertEquals(VoiceConfig.OFF, VoiceConfig.decode("{"))
        assertEquals(VoiceConfig.OFF, VoiceConfig.decode("""{"enabled":true,"token":"x"}"""))
    }
}
