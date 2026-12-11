package com.bunnyos.game

import android.content.Context
import android.content.SharedPreferences

/** The garden and the paused round, kept in the app's private storage. Nothing leaves the watch. */
class GardenStore(context: Context) {
    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences("star_garden", Context.MODE_PRIVATE)

    var totalSeeds: Int
        get() = prefs.getInt(TOTAL, 0)
        set(v) { prefs.edit().putInt(TOTAL, v.coerceAtLeast(0)).apply() }

    /** The round in progress, or "" if none. */
    var snapshot: String
        get() = prefs.getString(SNAP, "") ?: ""
        set(v) { prefs.edit().putString(SNAP, v).apply() }

    fun add(seeds: Int): Int {
        val next = totalSeeds + seeds
        totalSeeds = next
        return next
    }

    private companion object {
        const val TOTAL = "total"
        const val SNAP = "snap"
    }
}
