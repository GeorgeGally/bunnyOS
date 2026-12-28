package com.bunnyos.talk

import android.app.ActivityOptions
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.util.Log
import org.json.JSONObject

/** Parent notes to put in front of the child now: their ids, oldest first, and who sent them. */
internal data class TalkDue(val ids: List<String>, val from: Set<String>) {
    /** "Mommy", "Daddy", "Mommy and Daddy", or null when no sender is known yet (a push that came before its note could be fetched). */
    val who: String? get() = TalkNoticeLogic.who(from)
    /** What the notice says: "Mommy sent you a message!", "Daddy sent you 2 messages!", "A message for you!". */
    val line: String get() {
        val n = if (ids.size == 1) "a message" else "${ids.size} messages"
        return who?.let { "$it sent you $n!" } ?: if (ids.size == 1) "A message for you!" else "${ids.size} messages for you!"
    }
}

/**
 * Which new walkie notes from Mum or Dad still need the up-front notice. Pure, so it can be tested: a note is due once,
 * while the child has not listened to it and it has not expired, whether it came by a push or by a later fetch of the
 * inbox (a note sent while the watch was offline).
 */
internal object TalkNoticeLogic {
    /**
     * The captain: "change mom and dad in walkie talkie to mommy and daddy". Display only: the server's sender ids
     * (parent-a, parent-b) and everything stored stay as they are; every walkie name on the watch comes from here.
     */
    fun name(sender: String): String? = when (sender) { "parent-a" -> "Daddy"; "parent-b" -> "Mommy"; else -> null }

    fun who(from: Set<String>): String? {
        val names = listOfNotNull(name("parent-b").takeIf { "parent-b" in from }, name("parent-a").takeIf { "parent-a" in from })
        return names.takeIf { it.isNotEmpty() }?.joinToString(" and ")
    }

    /**
     * [raw] is the newest inbox snapshot, [unread] the notes the watch counts as not listened to, [noticed] those already
     * put up front, and [pushed] a note a push just told of, which the snapshot may not list yet.
     */
    fun due(raw: String?, unread: Collection<String>, noticed: Set<String>, now: Long, pushed: String? = null): TalkDue? {
        val rows = runCatching {
            val a = JSONObject(raw ?: return@runCatching emptyList()).getJSONArray("messages")
            (0 until a.length()).map { a.getJSONObject(it) }
        }.getOrDefault(emptyList())
        val listed = rows.map { it.optString("id") }.toSet()
        val fresh = rows.filter {
            val id = it.optString("id")
            it.optString("sender") != "child" && it.optLong("expires") > now && id in unread && id !in noticed
        }.sortedWith(compareBy({ it.optLong("created") }, { it.optString("id") }))
        val ids = fresh.map { it.getString("id") }.toMutableList()
        val from = fresh.map { it.getString("sender") }.toMutableSet()
        // A push for a note the snapshot does not have yet: announce it now, without a name, rather than wait.
        if (pushed != null && pushed !in listed && pushed !in noticed && pushed in unread) ids += pushed
        return if (ids.isEmpty()) null else TalkDue(ids, from)
    }

    /** The noticed list kept: only notes the snapshot still lists, plus anything announced before the snapshot caught up. */
    fun keep(noticed: Set<String>, raw: String?, announced: Collection<String>): Set<String> {
        val listed = UnreadTracker.listedIds(raw).toSet()
        return noticed.filter { it in listed }.toSet() + announced
    }
}

/**
 * Puts a new note from Mum or Dad in front of the child at once: the notice screen over whatever is showing, waking the
 * screen, with a buzz (and the walkie chime by day), and the walkie notification behind it for later. Once per note.
 */
internal object TalkNotice {
    private const val TAG = "BunnyTalkNotice"
    private val lock = Any()

    /** Call after the inbox snapshot (and [TalkUnread]) is up to date, or with [pushed] when a push names a note. */
    fun check(context: Context, pushed: String? = null) {
        val app = context.applicationContext
        val store = TalkStore(app)
        if (store.identity() == null) return
        val due = synchronized(lock) {
            TalkUnread.ensureLoaded(store)
            val raw = store.snapshot()
            val noticed = store.noticed()
            val due = TalkNoticeLogic.due(raw, TalkUnread.ids.value, noticed, System.currentTimeMillis(), pushed)
            if (due != null) store.saveNoticed(TalkNoticeLogic.keep(noticed, raw, due.ids))
            due
        } ?: return
        Log.i(TAG, "notice for ${due.ids.size} note(s) from ${due.who ?: "unknown"}")
        show(app, due)
    }

    fun show(context: Context, due: TalkDue) {
        val level = TalkAlertPolicy.level(java.time.LocalTime.now().hour, context.getSystemService(NotificationManager::class.java).currentInterruptionFilter)
        val wake = level != AlertLevel.SILENT
        val open = PendingIntent.getActivity(context, 7, TalkNoticeActivity.intent(context, due, level),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        // The notification stays behind the notice for later; its full-screen intent is what wakes a sleeping watch.
        TalkAlert.post(context, due.ids.last(), java.time.LocalTime.now().hour, due.line, if (wake) open else null)
        if (wake) runCatching {
            context.getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or PowerManager.ON_AFTER_RELEASE, "bunnyOS:walkie-notice")
                .acquire(8_000)
        }
        // Over whatever is showing: bunnyOS may start it from the background (it may draw over other apps).
        runCatching {
            val options = ActivityOptions.makeBasic()
            if (Build.VERSION.SDK_INT >= 34) options.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
            open.send(context, 0, null, null, null, null, options.toBundle())
        }.onFailure { Log.i(TAG, "notice screen not started: ${it.javaClass.simpleName}") }
    }
}
