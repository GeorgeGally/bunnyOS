package com.bunnyos.steps

import android.content.Context
import android.os.SystemClock
import com.bunnyos.talk.TalkApi
import com.bunnyos.talk.TalkStore

/**
 * Fetches the badge goals a parent set in the family app. The watch keeps the last answer, so the
 * badges work the same offline and on a watch that was never paired (the defaults).
 */
internal object StepGoalSync {
    private const val GAP_MS = 60_000L
    @Volatile private var lastAt = 0L

    /** Blocking; call off the main thread. Any failure keeps the goals the watch already has. */
    fun sync(context: Context) {
        val now = SystemClock.elapsedRealtime()
        if (lastAt != 0L && now - lastAt < GAP_MS) return
        if (!TalkApi.configured()) return
        val who = TalkStore(context).identity() ?: return
        lastAt = now
        runCatching {
            StepGoals.parse(String(TalkApi.request("steps", who.token), Charsets.UTF_8))
        }.getOrNull()?.let { StepHistoryStore.get(context).setGoals(it) }
    }
}
