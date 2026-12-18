package com.bunnyos.talk

import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject

/**
 * Which parent messages the child has not listened to yet. Pure bookkeeping so it can be tested:
 * the server snapshot says what exists, pushes add ids before the snapshot catches up, and a
 * message heard on the watch stays heard even if the next snapshot is stale.
 */
internal class UnreadTracker {
    private var fromSnapshot = emptyList<String>()
    private val pushed = LinkedHashSet<String>()
    private val heard = HashSet<String>()
    val ids = MutableStateFlow<List<String>>(emptyList())

    private fun publish() {
        val all = (fromSnapshot + pushed).distinct().filterNot { it in heard }
        if (all != ids.value) ids.value = all
    }
    fun loadHeard(saved: Set<String>) { heard.addAll(saved); publish() }
    /** A push arrived for [id] before any snapshot lists it. */
    fun arrived(id: String) { if (id !in heard) { pushed.add(id); publish() } }
    /** The newest server snapshot is the truth for everything it lists. */
    fun snapshot(raw: String?, now: Long) {
        fromSnapshot = unreadIn(raw, now)
        val listed = listedIds(raw)
        pushed.removeAll(listed.toSet())
        heard.retainAll(listed.toSet() + pushed)
        publish()
    }
    fun listened(id: String) { heard.add(id); pushed.remove(id); publish() }
    fun heardIds(): Set<String> = heard.toSet()
    fun clear() { fromSnapshot = emptyList(); pushed.clear(); heard.clear(); publish() }

    companion object {
        fun unreadIn(raw: String?, now: Long): List<String> = runCatching {
            val rows = JSONObject(raw ?: return emptyList()).getJSONArray("messages")
            (0 until rows.length()).mapNotNull { i ->
                val n = rows.getJSONObject(i)
                if (n.getString("sender") == "child" || n.getLong("expires") <= now) return@mapNotNull null
                val rs = n.getJSONArray("receipts")
                if (rs.length() > 0 && !rs.getJSONObject(0).isNull("listened")) null else n.getString("id")
            }
        }.getOrDefault(emptyList())
        fun listedIds(raw: String?): List<String> = runCatching {
            val rows = JSONObject(raw ?: return emptyList()).getJSONArray("messages")
            (0 until rows.length()).map { rows.getJSONObject(it).getString("id") }
        }.getOrDefault(emptyList())
    }
}

internal object TalkUnread {
    val tracker = UnreadTracker()
    val ids get() = tracker.ids
    /** Set by the home sign: the Talk page opens the inbox and plays the first unread note. */
    val playFirst = MutableStateFlow(false)
    private var loadedFor: String? = null
    /** Loads the saved state once per pairing; a different (or no) pairing starts clean. */
    fun ensureLoaded(store: TalkStore) {
        val who = store.identity()?.id
        if (who == loadedFor) return
        loadedFor = who
        tracker.clear()
        if (who == null) return
        tracker.loadHeard(store.heard())
        tracker.snapshot(store.snapshot(), System.currentTimeMillis())
    }
    fun snapshot(store: TalkStore, raw: String) { tracker.snapshot(raw, System.currentTimeMillis()) }
    fun listened(store: TalkStore, id: String) { tracker.listened(id); store.saveHeard(tracker.heardIds()) }
}
