package com.bunnyos.game

import android.content.Context
import android.content.SharedPreferences

/** The round in progress and the count of slow rounds, kept in the app's private storage. Nothing leaves the watch. */
class PocketMemoryStore(context: Context) {
    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences("pocket_memory", Context.MODE_PRIVATE)

    /** The round in progress, or "" if none. */
    var snapshot: String
        get() = prefs.getString(SNAP, "") ?: ""
        set(v) { prefs.edit().putString(SNAP, v).apply() }

    var slowRun: Int
        get() = prefs.getInt(SLOW, 0)
        set(v) { prefs.edit().putInt(SLOW, v.coerceAtLeast(0)).apply() }

    private companion object {
        const val SNAP = "snap"
        const val SLOW = "slow"
    }
}
