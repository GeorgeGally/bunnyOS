package com.bunnyos.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ParentNamesTest {
    @Test fun configKeepsOnlyCleanNames() {
        val raw = """{"enabled":true,"gatewayUrl":"https://v.example.test","gatewayToken":"${"t".repeat(40)}","names":[" Test Child ","Nicky","nicky","<b>","Extra","Four"]}"""
        assertEquals(listOf("Test Child", "Nicky", "Extra"), VoiceConfig.parse(raw).names)
        assertEquals(listOf("Test Child", "Nicky", "Extra"), VoiceConfig.decode(VoiceConfig.encode(VoiceConfig.parse(raw))).names)
        assertTrue(VoiceConfig.parse(raw.replace("\"names\"", "\"other\"")).names.isEmpty())
        assertTrue(VoiceConfig.OFF.names.isEmpty())
    }
}
