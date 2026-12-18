package com.bunnyos.find

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class FindLogicTest {
    private val id = "0b8c2a3e-6a4d-4f1e-9a2b-1c2d3e4f5a6b"

    @Test fun pendingRingIsRead() {
        assertEquals(FindCommand(id, "Mum"), FindLogic.parsePending("""{"find":{"id":"$id","by":"parent-b","byLabel":"Mum","created":1,"state":"sent"}}"""))
    }

    @Test fun noRingOrBadAnswerIsNull() {
        assertNull(FindLogic.parsePending("""{"find":null}"""))
        assertNull(FindLogic.parsePending("""{"find":{"id":"not-an-id"}}"""))
        assertNull(FindLogic.parsePending("<html>"))
    }

    @Test fun unknownNameIsNotShown() {
        assertEquals("Your family", FindLogic.parsePending("""{"find":{"id":"$id","byLabel":"<script>"}}""")!!.byLabel)
    }

    @Test fun serverSaysWhetherToKeepRinging() {
        assertFalse(FindLogic.keepRinging("""{"state":"stopped","ring":false}"""))
        assertTrue(FindLogic.keepRinging("""{"state":"ringing","ring":true}"""))
        assertTrue(FindLogic.keepRinging("garbage"))
    }

    @Test fun reportCarriesBatteryAndLocation() {
        val j = JSONObject(FindLogic.report("location", 64, true, FindFix(51.5, -0.12, 14f, 1000L)))
        assertEquals("location", j.getString("state"))
        assertEquals(64, j.getInt("battery"))
        assertTrue(j.getBoolean("charging"))
        assertEquals(51.5, j.getJSONObject("location").getDouble("lat"), 0.0)
        assertEquals(1000L, j.getJSONObject("location").getLong("at"))
        assertFalse(j.has("locationOff"))
        val off = JSONObject(FindLogic.report("ringing", null, null, null, locationOff = true))
        assertTrue(off.getBoolean("locationOff"))
        assertFalse(off.has("battery"))
    }

    @Test(expected = IllegalArgumentException::class) fun unknownReportStateIsRefused() {
        FindLogic.report("explode", 1, false)
    }

    @Test fun batteryHeader() {
        assertEquals("73", FindLogic.batteryHeader(73, false))
        assertEquals("100+", FindLogic.batteryHeader(100, true))
        assertNull(FindLogic.batteryHeader(null, false))
        assertNull(FindLogic.batteryHeader(120, false))
    }

    @Test fun pushOnlyChecksOrStops() {
        assertEquals(FindLogic.Push.Check(id), FindLogic.parsePush(mapOf("findId" to id)))
        assertEquals(FindLogic.Push.Stop(id), FindLogic.parsePush(mapOf("findId" to id, "findStop" to "1")))
        assertNull(FindLogic.parsePush(mapOf("messageId" to id)))
        assertNull(FindLogic.parsePush(mapOf("findId" to "../x")))
    }

    @Test fun onlyBetterFixesAreSent() {
        val a = FindFix(1.0, 1.0, 100f, 0)
        assertTrue(FindLogic.better(a, null))
        assertFalse(FindLogic.better(a.copy(accuracy = 90f, at = 5000), a))
        assertTrue(FindLogic.better(a.copy(accuracy = 20f, at = 5000), a))
        assertTrue(FindLogic.better(a.copy(accuracy = 100f, at = 61_000), a))
    }
}
