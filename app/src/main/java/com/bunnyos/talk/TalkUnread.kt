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
    /** Pushed ids with when they arrived, until a snapshot lists them, or a newer one shows they are gone. */
    private val pushed = LinkedHashMap<String, Long>()
    private val heard = HashSet<String>()
    val ids = MutableStateFlow<List<String>>(emptyList())

    private fun publish() {
        val all = (fromSnapshot + pushed.keys).distinct().filterNot { it in heard }
        if (all != ids.value) ids.value = all
    }
    fun loadHeard(saved: Set<String>) { heard.addAll(saved); publish() }
    /** A push arrived for [id] before any snapshot lists it. */
    fun arrived(id: String, at: Long = System.currentTimeMillis()) { if (id !in heard) { pushed[id] = at; publish() } }
    /**
     * The newest server snapshot is the truth for everything it lists. [askedAt] is when it was asked for: a note pushed
     * before then that it does not list was deleted (by a parent, say) and goes too. A snapshot read back from storage
     * passes nothing, so it never drops a push that came after it.
     */
    fun snapshot(raw: String?, now: Long, askedAt: Long = Long.MIN_VALUE) {
        fromSnapshot = unreadIn(raw, now)
        val listed = listedIds(raw).toSet()
        pushed.keys.removeAll(listed)
        pushed.values.removeAll { it <= askedAt }
        heard.retainAll(listed + pushed.keys)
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
        fun listedIds(raw: String?): List<String> = complete(raw) ?: emptyList()
        /** Every id in a whole messages list, or null when [raw] is not one (an error page, a cut-off answer). */
        fun complete(raw: String?): List<String>? = runCatching {
            val rows = JSONObject(raw ?: return null).getJSONArray("messages")
            (0 until rows.length()).map { rows.getJSONObject(it).getString("id") }
        }.getOrNull()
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
    fun snapshot(store: TalkStore, raw: String, askedAt: Long = Long.MIN_VALUE) { tracker.snapshot(raw, System.currentTimeMillis(), askedAt) }
    fun listened(store: TalkStore, id: String) { tracker.listened(id); store.saveHeard(tracker.heardIds()) }
}

/**
 * What the watch keeps of the walkie is what the server lists: every fetch of the inbox (the page, a push, the inbox job)
 * ends here. A note deleted on the server, by a parent or by the watch, leaves the inbox, the unread count, the green light,
 * the notice and the notification, and its cached audio and waveform go. Unsent notes are in the outbox and never touched;
 * an answer that is not a whole messages list changes nothing.
 */
internal object TalkInboxSync {
    /**
     * Applies [raw], asked for at [askedAt] (wall clock); false when it was not a whole list and nothing changed. The
     * page passes [signal] false: it shows the list itself, and a signal would only make it fetch again.
     */
    fun apply(context: android.content.Context, store: TalkStore, identity: TalkIdentity, raw: String, askedAt: Long, signal: Boolean = true): Boolean {
        val listed = UnreadTracker.complete(raw)?.toSet() ?: return false
        if (store.identity()?.id != identity.id) return false
        store.snapshot(raw, identity.id)
        TalkUnread.ensureLoaded(store)
        TalkUnread.snapshot(store, raw, askedAt)
        store.trimAudio(listed)
        runCatching {
            val manager = context.getSystemService(android.app.NotificationManager::class.java)
            val kept = listed.map { it.hashCode() }.toSet()
            manager.activeNotifications.filter { it.tag == "bunnytalk" && it.id !in kept }.forEach { manager.cancel("bunnytalk", it.id) }
        }
        if (signal) TalkSignals.changed()
        return true
    }
}
