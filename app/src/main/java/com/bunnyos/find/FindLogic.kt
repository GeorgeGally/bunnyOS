package com.bunnyos.find

import org.json.JSONObject

/** A ring a parent asked for, as the family server hands it to this watch. */
internal data class FindCommand(val id: String, val byLabel: String)

internal data class FindFix(val lat: Double, val lon: Double, val accuracy: Float, val at: Long)

/** Pure decisions and wire formats for "find the watch", kept apart from Android so they can be tested. */
internal object FindLogic {
    const val RING_MS = 2 * 60_000L
    const val POLL_MS = 4_000L
    private val idPattern = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")
    private val labels = setOf("Dad", "Mum")

    fun validId(id: String?): Boolean = id != null && idPattern.matches(id)

    /** GET find/pending: the live ring, or null when there is none or the answer is not one we accept. */
    fun parsePending(raw: String): FindCommand? = runCatching {
        val f = JSONObject(raw).optJSONObject("find") ?: return null
        val id = f.getString("id")
        if (!validId(id)) return null
        val by = f.optString("byLabel").takeIf { it in labels } ?: "Your family"
        FindCommand(id, by)
    }.getOrNull()

    /** POST find/:id/report answer: whether to keep ringing. Anything unreadable keeps the current ring going. */
    fun keepRinging(raw: String): Boolean = runCatching { JSONObject(raw).getBoolean("ring") }.getOrDefault(true)

    fun report(state: String, battery: Int?, charging: Boolean?, fix: FindFix? = null, locationOff: Boolean = false): String {
        require(state in setOf("ringing", "found", "timeout", "failed", "location"))
        val j = JSONObject().put("state", state)
        if (battery != null && battery in 0..100) { j.put("battery", battery); if (charging != null) j.put("charging", charging) }
        if (fix != null) j.put("location", JSONObject().put("lat", fix.lat).put("lon", fix.lon).put("accuracy", fix.accuracy.toDouble()).put("at", fix.at))
        else if (locationOff) j.put("locationOff", true)
        return j.toString()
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
