package com.bunnyos.track

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import com.bunnyos.find.FindFix
import com.bunnyos.track.TrackLogic.MIN
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Every position here is invented, far out at sea. */
class TrackLogicTest {
    private val on = TrackSettings(enabled = true)
    private val now = 1_800_000_000_000L
    private fun fix(at: Long, i: Int = 0) = FindFix(10 + i / 1000.0, -40.0, 12f, at)
    private fun plan(s: TrackSettings = on, worn: Boolean? = true, moved: Long = 60 * MIN, battery: Int? = 80, allowed: Boolean = true, location: Boolean = true) =
        TrackLogic.plan(s, worn, moved, battery, allowed, location)

    @Test fun offUntilAParentSaysOtherwise() {
        assertFalse(TrackSettings().enabled)
        assertNull(TrackSettings.parse("<html>")); assertNull(TrackSettings.parse("{}"))
        val s = TrackSettings(true, true, 42)
        assertEquals(s, TrackSettings.parse(s.encode()))
        assertEquals(TrackSettings(), TrackSettings.parse("""{"enabled":false,"precise":false,"since":null}"""))
    }

    @Test fun oftenOnTheMoveSeldomWhenStill() {
        assertEquals(2 * MIN, plan(moved = 0).every); assertTrue(plan(moved = 0).record)
        assertEquals(2 * MIN, plan(moved = 5 * MIN - 1).every)
        val still = plan(moved = 5 * MIN)
        assertEquals(TrackState.STILL, still.state); assertTrue(still.record); assertTrue(still.every in 10 * MIN..15 * MIN)
    }

    @Test fun highAccuracyOnlyWhileOut() {
        val precise = on.copy(precise = true)
        assertEquals(MIN, plan(precise, moved = 0).every); assertTrue(plan(precise, moved = 0).good < plan(moved = 0).good)
        assertEquals(plan(), plan(precise))
    }

    @Test fun nothingOffTheWristUnlessCarried() {
        val off = plan(worn = false)
        assertEquals(TrackState.NOT_WORN, off.state); assertFalse(off.record)
        assertTrue("carried in a bag", plan(worn = false, moved = MIN).record)
        assertTrue("a watch that cannot tell", plan(worn = null).record)
    }

    @Test fun nothingUnderTenPercent() {
        assertFalse(plan(battery = 9, moved = 0).record); assertEquals(TrackState.LOW_BATTERY, plan(battery = 9).state)
        assertTrue(plan(battery = 10).record); assertTrue(plan(battery = null).record)
    }

    @Test fun deniedOrSwitchedOffIsSaid() {
        assertEquals(TrackState.PERMISSION, plan(allowed = false).state); assertFalse(plan(allowed = false, moved = 0).record)
        assertEquals(TrackState.LOCATION_OFF, plan(location = false).state); assertFalse(plan(location = false, moved = 0).record)
    }

    @Test fun locationWhileInUseIsEnoughWithoutAllTheTime() {
        assertTrue(TrackLogic.allowed { it == ACCESS_FINE_LOCATION || it == ACCESS_COARSE_LOCATION })
        assertTrue(TrackLogic.allowed { it == ACCESS_COARSE_LOCATION })
        assertFalse(TrackLogic.allowed { false })
    }

    @Test fun aWatchThatIsThereIsNeverCalledOffline() {
        // The parent's page says offline after 20 minutes without a word.
        for (p in listOf(plan(moved = 0), plan(), plan(worn = false), plan(battery = 1), plan(allowed = false))) assertTrue(p.every < 20 * MIN)
    }

    @Test fun movingIsMoreThanTheFixesCouldBeWrong() {
        assertTrue(TrackLogic.moved(fix(1), fix(2, 1))) // 111 m
        assertFalse(TrackLogic.moved(fix(1), FindFix(10.0003, -40.0, 12f, 2))) // 33 m
        assertFalse(TrackLogic.moved(fix(1).copy(accuracy = 100f), fix(2, 1).copy(accuracy = 100f)))
    }

    @Test fun theSameFixAgainIsNotNews() {
        assertFalse(TrackLogic.newer(fix(now), fix(now + 3))); assertFalse(TrackLogic.newer(fix(now), fix(now - MIN))); assertTrue(TrackLogic.newer(fix(now), fix(now + MIN)))
    }

    @Test fun theQueueKeepsThreeDays() {
        val q = TrackQueue()
        q.add(fix(now - 3 * 24 * 60 * MIN - 1), now); assertEquals(0, q.size)
        for (i in 0 until TrackQueue.MAX + 10) q.add(fix(now - (TrackQueue.MAX + 10 - i) * 30_000L, i % 50), now)
        assertEquals(TrackQueue.MAX, q.size)
        assertEquals("the newest stay", now - 30_000L, q.last!!.at)
        q.trim(now + 3 * 24 * 60 * MIN); assertEquals(0, q.size)
        val r = TrackQueue(); r.add(fix(now), now); r.add(fix(now, 3), now); assertEquals("one moment, one place", 1, r.size)
    }

    @Test fun theQueueSurvivesStorage() {
        val q = TrackQueue(); repeat(3) { q.add(FindFix(-10.123456, 170.654321, 33f, now + it), now) }
        val back = TrackQueue.decode(q.encode())
        assertEquals(3, back.size); assertEquals(-10.123456, back.last!!.lat, 1e-7); assertEquals(170.654321, back.last!!.lon, 1e-7); assertEquals(33f, back.last!!.accuracy)
        for (bad in listOf(null, ByteArray(0), byteArrayOf(9, 1, 2), byteArrayOf(1, 2, 3))) assertEquals(0, TrackQueue.decode(bad).size)
    }

    private class Http(val code: Int) : Exception()
    /** A server that answers as [script] says for each request: a status to throw, 0 for no connection, or 200. */
    private class Server(vararg val script: Int, val answer: String = """{"stored":1,"enabled":true,"precise":false,"since":1}""") {
        val got = mutableListOf<JSONObject>(); private var i = 0
        fun post(body: String): String = when (val s = script.getOrElse(i++) { 200 }) { 200 -> { got += JSONObject(body); answer }; 0 -> throw java.io.IOException(); else -> throw Http(s) }
        val ats get() = got.flatMap { g -> g.getJSONArray("points").let { a -> List(a.length()) { a.getJSONObject(it).getLong("at") } } }
    }
    private fun upload(q: TrackQueue, s: Server, saved: MutableList<Int> = mutableListOf()) = TrackUpload(q, { saved += it.size }, s::post) { (it as? Http)?.code }.run(TrackState.MOVING)
    private fun queue(n: Int) = TrackQueue().apply { repeat(n) { add(fix(now - (n - it) * MIN, it % 50), now) } }

    @Test fun sendsInBatchesNewestFirst() {
        val q = queue(120); val s = Server(); val saved = mutableListOf<Int>()
        assertTrue(upload(q, s, saved) is TrackUpload.End.Done)
        assertEquals(listOf(50, 50, 20), s.got.map { it.getJSONArray("points").length() })
        assertEquals(now - MIN, s.got[0].getJSONArray("points").getJSONObject(49).getLong("at"))
        assertEquals("saved after every batch", listOf(70, 20, 0), saved)
        assertEquals(120, s.ats.toSet().size)
        assertTrue("fits the server's 8 KB", s.got.all { it.toString().length < 8192 })
    }

    @Test fun goesOnWhereTheConnectionDropped() {
        val q = queue(120)
        val first = Server(200, 0); assertEquals(TrackUpload.End.Later, upload(q, first)); assertEquals(70, q.size)
        val busy = Server(429); assertEquals(TrackUpload.End.Later, upload(q, busy)); assertEquals(70, q.size)
        val second = Server(); upload(q, second)
        assertEquals(0, q.size); assertEquals(120, (first.ats + second.ats).size)
    }

    @Test fun aRefusedBatchDoesNotHoldUpTheRest() {
        val q = queue(60); val s = Server(400)
        assertTrue(upload(q, s) is TrackUpload.End.Done); assertEquals(0, q.size); assertEquals(10, s.ats.size)
        assertEquals(TrackUpload.End.Later, upload(TrackQueue(), Server(400)))
    }

    @Test fun offDeletesWhatWaits() {
        val q = queue(120); val end = upload(q, Server(answer = """{"stored":0,"enabled":false,"precise":false,"since":null}"""))
        assertTrue(end is TrackUpload.End.Off); assertEquals(0, q.size)
    }

    @Test fun anUnpairedWatchKeepsNothingGoing() {
        assertEquals(TrackUpload.End.Unpaired, upload(queue(1), Server(401)))
        assertEquals(TrackUpload.End.Later, upload(queue(1), Server(answer = "<html>login</html>")))
    }

    @Test fun saysItIsThereWithNothingToSend() {
        val s = Server(); upload(TrackQueue(), s)
        assertEquals("moving", s.got.single().getString("state")); assertEquals(0, s.ats.size)
    }
}
