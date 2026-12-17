package com.bunnyos.friends

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The picker and assistant share one persisted wardrobe. Mutations use the latest state. */
internal class FriendStore private constructor(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("bunnyos_friends", Context.MODE_PRIVATE)
    private val mutable = MutableStateFlow(Wardrobe.load { prefs.getString(it, null) })
    val state: StateFlow<Wardrobe> = mutable.asStateFlow()

    @Synchronized
    fun update(transform: (Wardrobe) -> Wardrobe): Wardrobe {
        val current = mutable.value
        val next = transform(current)
        if (next != current) {
            val edit = prefs.edit()
            next.save { key, value -> edit.putString(key, value) }
            edit.apply()
            mutable.value = next
        }
        return mutable.value
    }

    companion object {
        @Volatile private var instance: FriendStore? = null
        fun get(context: Context): FriendStore = instance ?: synchronized(this) {
            instance ?: FriendStore(context).also { instance = it }
        }
    }
}
