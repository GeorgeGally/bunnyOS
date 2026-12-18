package com.bunnyos.find

import org.json.JSONObject

/** A ring or a locate a parent asked for, as the family server hands it to this watch. */
internal data class FindCommand(val id: String, val byLabel: String)

/** What is open for this watch right now: at most one ring and one locate. */
internal data class FindPending(val ring: FindCommand?, val locate: FindCommand?)

internal data class FindFix(val lat: Double, val lon: Double, val accuracy: Float, val at: Long)

/** Pure decisions and wire formats for "find the watch", kept apart from Android so they can be tested. */
internal object FindLogic {
    const val RING_MS = 2 * 60_000L
    const val POLL_MS = 4_000L
    /** A locate takes one position fix, for at most this long. */
    const val FIX_MS = 30_000L
    private val idPattern = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")
    private val labels = setOf("Dad", "Mum")

    fun validId(id: String?): Boolean = id != null && idPattern.matches(id)

    /** GET find/pending: the live ring, or null when there is none or the answer is not one we accept. */
    fun parsePending(raw: String): FindCommand? = parseOpen(raw).ring

    /** GET find/pending in full. A locate comes in its own field, so it is never mistaken for a ring. */
    fun parseOpen(raw: String): FindPending {
        val j = runCatching { JSONObject(raw) }.getOrNull() ?: return FindPending(null, null)
        return FindPending(command(j.optJSONObject("find")), command(j.optJSONObject("locate")))
    }

    private fun command(f: JSONObject?): FindCommand? {
        val id = f?.optString("id")
        if (f == null || id == null || !validId(id)) return null
        return FindCommand(id, f.optString("byLabel").takeIf { it in labels } ?: "Your family")
    }

    /** POST find/:id/report answer: whether to keep ringing. Anything unreadable keeps the current ring going. */
    fun keepRinging(raw: String): Boolean = runCatching { JSONObject(raw).getBoolean("ring") }.getOrDefault(true)

    fun report(state: String, battery: Int?, charging: Boolean?, fix: FindFix? = null, locationOff: Boolean = false, reason: Miss? = null): String {
        require(state in setOf("ringing", "found", "timeout", "failed", "location", "locating"))
        val j = JSONObject().put("state", state)
        if (battery != null && battery in 0..100) { j.put("battery", battery); if (charging != null) j.put("charging", charging) }
        if (fix != null) j.put("location", JSONObject().put("lat", fix.lat).put("lon", fix.lon).put("accuracy", fix.accuracy.toDouble()).put("at", fix.at))
        else if (locationOff) j.put("locationOff", true)
        if (reason != null) j.put("reason", reason.wire)
        return j.toString()
    }

    /** Why a locate brought no new position. */
    enum class Miss(val wire: String) { OFF("off"), PERMISSION("permission"), NO_FIX("no_fix") }

    /** The report that ends a locate: the new position, or why there is none (with the last known one when there is one). */
    fun locateReport(fix: FindFix?, miss: Miss?, battery: Int?, charging: Boolean?): String =
        if (miss == null && fix != null) report("location", battery, charging, fix)
        else report("failed", battery, charging, fix, reason = miss ?: Miss.NO_FIX)

    /**
     * Picks the one fix a locate sends. Every provider is asked once, at the same time; the first precise answer wins, otherwise
     * the most precise one when all have answered or time is up. [offer] returns true once there is nothing to wait for.
     */
    class OneFix(private var waiting: Int, private val goodMetres: Float = 25f) {
        var best: FindFix? = null
            private set
        fun offer(fix: FindFix?): Boolean {
            waiting--
            val b = best
            if (fix != null && (b == null || fix.accuracy < b.accuracy)) best = fix
            return waiting <= 0 || (best?.accuracy ?: Float.MAX_VALUE) <= goodMetres
        }
    }

    /** The X-Bunny-Battery header: "73", or "73+" while charging; null when the level is unknown. */
    fun batteryHeader(level: Int?, charging: Boolean): String? =
        level?.takeIf { it in 0..100 }?.let { if (charging) "$it+" else "$it" }

    /** What a push asks for. A push can only start a check (the watch then fetches the ring itself) or stop a ring. */
    sealed interface Push {
        data class Check(val id: String) : Push
        data class Stop(val id: String) : Push
    }
    fun parsePush(data: Map<String, String>): Push? {
        val id = data["findId"]?.takeIf(::validId) ?: return null
        return if (data["findStop"] == "1") Push.Stop(id) else Push.Check(id)
    }

    /** A fix is worth sending when it is the first, clearly better, or a minute newer. */
    fun better(next: FindFix, last: FindFix?): Boolean =
        last == null || next.accuracy < last.accuracy * 0.7f || next.at - last.at > 60_000
}
