package com.bunnyos.track

import android.Manifest
import com.bunnyos.find.FindFix
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** What a parent set: off until one switches it on. [since] is when, so the child is told again each time it goes on. */
internal data class TrackSettings(val enabled: Boolean = false, val precise: Boolean = false, val since: Long = 0L) {
    fun encode(): String = JSONObject().put("enabled", enabled).put("precise", precise).put("since", since).toString()

    companion object {
        /** An answer of the family server, or null when it makes no sense (the watch then keeps what it has). */
        fun parse(raw: String): TrackSettings? = runCatching {
            val j = JSONObject(raw)
            TrackSettings(j.getBoolean("enabled"), j.optBoolean("precise", false), j.optLong("since", 0L))
        }.getOrNull()
    }
}

/** Why the watch is, or is not, recording; the parent reads it in plain words. */
internal enum class TrackState(val wire: String) {
    MOVING("moving"), STILL("still"), NOT_WORN("not_worn"), LOW_BATTERY("low_battery"),
    PERMISSION("permission"), LOCATION_OFF("location_off"), NO_FIX("no_fix"),
}

/** Pure decisions of location tracking, kept apart from Android so they can be tested. */
internal object TrackLogic {
    const val MIN = 60_000L
    const val MOVING_MS = 2 * MIN
    /** "High accuracy while out": closer together, and a longer look at the sky. */
    const val PRECISE_MS = 1 * MIN
    const val STILL_MS = 12 * MIN
    /** Not recording: only a word to the server that the watch is there. The parent's page calls 20 minutes of silence offline. */
    const val CHECK_MS = 15 * MIN
    const val MOVED_FOR = 5 * MIN
    const val LOW_BATTERY = 10
    const val BATCH = 50

    /** [every]: when to look again. [good]: a fix this exact ends the search at once, which otherwise takes [search] at most. */
    data class Plan(val state: TrackState, val record: Boolean, val every: Long, val good: Float = 50f, val search: Long = 30_000L)

    /**
     * What to do now. [worn] is null on a watch that cannot tell. A watch off the wrist that still moves is being carried, as in a
     * bag or on a cord, so it goes on recording; off the wrist and lying still it records nothing.
     */
    fun plan(settings: TrackSettings, worn: Boolean?, movedAgo: Long, battery: Int?, allowed: Boolean, locationOn: Boolean): Plan {
        val moving = movedAgo < MOVED_FOR
        return when {
            !allowed -> Plan(TrackState.PERMISSION, false, CHECK_MS)
            !locationOn -> Plan(TrackState.LOCATION_OFF, false, CHECK_MS)
            battery != null && battery < LOW_BATTERY -> Plan(TrackState.LOW_BATTERY, false, CHECK_MS)
            moving && settings.precise -> Plan(TrackState.MOVING, true, PRECISE_MS, 15f, 45_000L)
            moving -> Plan(TrackState.MOVING, true, MOVING_MS)
            worn == false -> Plan(TrackState.NOT_WORN, false, CHECK_MS)
            else -> Plan(TrackState.STILL, true, STILL_MS)
        }
    }

    /**
     * Location while bunnyOS is in use is enough to record: bunnyOS is the watch's home, so it is in front each time the watch is
     * looked at, and the service it starts then goes on with the screen off. All the time only lets it start again before that.
     */
    fun allowed(granted: (String) -> Boolean): Boolean =
        granted(Manifest.permission.ACCESS_FINE_LOCATION) || granted(Manifest.permission.ACCESS_COARSE_LOCATION)

    /** Further apart than both fixes could be wrong, so the watch itself moved. */
    fun moved(a: FindFix, b: FindFix): Boolean = metres(a, b) > maxOf(50.0, (a.accuracy + b.accuracy).toDouble())

    fun newer(before: FindFix, next: FindFix): Boolean = next.at - before.at >= 5_000

    fun metres(a: FindFix, b: FindFix): Double {
        val r = Math.PI / 180
        val h = sin((b.lat - a.lat) * r / 2).let { it * it } + cos(a.lat * r) * cos(b.lat * r) * sin((b.lon - a.lon) * r / 2).let { it * it }
        return 2 * 6_371_000 * asin(minOf(1.0, sqrt(h)))
    }

    fun body(state: TrackState, points: List<FindFix>): String = JSONObject().put("state", state.wire).put("points", JSONArray().also { a ->
        points.forEach { a.put(JSONObject().put("lat", it.lat).put("lon", it.lon).put("accuracy", it.accuracy.roundToInt()).put("at", it.at)) }
    }).toString()
}

/** Positions waiting to be sent: three days at most, the oldest go first when there is no more room. Not thread safe. */
internal class TrackQueue(points: List<FindFix> = emptyList()) {
    private val points = ArrayDeque(points)
    val size get() = points.size
    val last: FindFix? get() = points.lastOrNull()

    fun add(fix: FindFix, now: Long) {
        if (points.none { it.at == fix.at }) points.addLast(fix)
        trim(now)
    }
    fun trim(now: Long) {
        points.removeAll { it.at < now - KEEP_MS }
        while (points.size > MAX) points.removeFirst()
    }
    /** The newest first: after a day offline a parent sees where the watch is now before the rest of the trail fills in. */
    fun batch(): List<FindFix> = points.takeLast(TrackLogic.BATCH)
    fun clear() = points.clear()
    fun sent(batch: List<FindFix>) { val done = batch.mapTo(HashSet()) { it.at }; points.removeAll { it.at in done } }

    fun encode(): ByteArray = ByteBuffer.allocate(1 + points.size * BYTES).put(VERSION).also { b ->
        points.forEach { b.putLong(it.at).putInt((it.lat * 1e6).roundToInt()).putInt((it.lon * 1e6).roundToInt()).putInt(it.accuracy.roundToInt()) }
    }.array()

    companion object {
        const val KEEP_MS = 3 * 24 * 60 * TrackLogic.MIN
        /** Three days at the closest spacing. */
        const val MAX = 3 * 24 * 60
        private const val BYTES = 20
        private const val VERSION: Byte = 1

        /** Anything unreadable is an empty queue: tracking goes on from here. */
        fun decode(raw: ByteArray?): TrackQueue {
            if (raw == null || raw.isEmpty() || raw[0] != VERSION || (raw.size - 1) % BYTES != 0) return TrackQueue()
            val b = ByteBuffer.wrap(raw, 1, raw.size - 1)
            return TrackQueue(List((raw.size - 1) / BYTES) {
                val at = b.getLong(); val lat = b.getInt() / 1e6; val lon = b.getInt() / 1e6
                FindFix(lat, lon, b.getInt().toFloat(), at)
            })
        }
    }
}

/** Sends the queue batch by batch. What the server took is gone from [save] before the next batch, so a drop loses nothing and repeats little. */
internal class TrackUpload(
    private val queue: TrackQueue,
    private val save: (TrackQueue) -> Unit,
    /** Posts a body and returns the answer, or throws; [status] reads the HTTP status of what was thrown, null for no connection. */
    private val post: (String) -> String,
    private val status: (Exception) -> Int?,
) {
    sealed interface End {
        /** Everything is sent. The settings come with the answer. */
        data class Done(val settings: TrackSettings) : End
        /** A parent switched it off: what was waiting is deleted. */
        data class Off(val settings: TrackSettings) : End
        /** No connection or a busy server; the rest waits for the next time. */
        data object Later : End
        /** This watch is no longer paired. */
        data object Unpaired : End
    }

    /** Always says [state] at least once, also with nothing to send, so the parent knows the watch is there. */
    fun run(state: TrackState): End {
        while (true) {
            val batch = queue.batch()
            val answer = try { TrackSettings.parse(post(TrackLogic.body(state, batch))) } catch (e: Exception) {
                when (status(e)) {
                    401 -> return End.Unpaired
                    // The server will never take this batch; keeping it would hold up all the others.
                    400, 413, 422 -> { if (batch.isEmpty()) return End.Later; queue.sent(batch); save(queue); continue }
                    else -> return End.Later
                }
            } ?: return End.Later
            if (!answer.enabled) { queue.clear(); save(queue); return End.Off(answer) }
            if (batch.isNotEmpty()) { queue.sent(batch); save(queue) }
            if (queue.size == 0) return End.Done(answer)
        }
    }
}
