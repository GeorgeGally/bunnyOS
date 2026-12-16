package com.bunnyos

import android.content.Context

/** Which affirmation is showing and what is still to come, kept in the app's private storage. */
internal class AffirmationStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("little_notes", Context.MODE_PRIVATE)
    private val bag = ShuffleBag.decode(prefs.getString(BAG, null), Affirmations.size)

    val current: Affirmation get() = Affirmations[bag.current]

    fun next() { bag.next(); save() }

    fun previous() { bag.previous(); save() }

    private fun save() { prefs.edit().putString(BAG, bag.encode()).apply() }

    init { if (!prefs.contains(BAG)) save() }

    private companion object {
        const val BAG = "bag"
    }
}
