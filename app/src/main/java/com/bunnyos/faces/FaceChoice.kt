package com.bunnyos.faces

import android.content.Context
import android.content.SharedPreferences
import com.bunnyos.R

/**
 * The looks of the bunnyOS watch face, in the order the app shows them.
 *
 * [value] is what the face reads from the app's complication: it must be the position (from 1) of [mode] in the face's
 * own "mode" options (watchface.xml); [AUTO] draws nothing, so the choice made in the system picker shows.
 */
internal enum class FaceChoice(val value: Int, val mode: String, val label: String, val preview: Int) {
    FRIEND(1, "friend", "Friend", R.drawable.face_friend),
    HANDS(2, "hands", "Hands", R.drawable.face_hands),
    BIG(3, "big", "Big digits", R.drawable.face_big),
    NIGHT(4, "night", "Night", R.drawable.face_night),
    AMBER(5, "amber", "Amber", R.drawable.face_amber),
    BLOCKS(6, "blocks", "Blocks", R.drawable.face_blocks),
    ROWS(7, "rows", "Rows", R.drawable.face_rows),
    MONDRIAN(8, "mond", "Mondrian", R.drawable.face_mond),
    GRADIENT(9, "gradient", "Gradient", R.drawable.face_gradient),
    ORBIT(10, "orbit", "Orbit", R.drawable.face_orbit),
    DIAL(11, "analog", "Dial", R.drawable.face_analog),
    NUMBERS(12, "digital", "Numbers", R.drawable.face_digital),
    AUTO(0, "", "Auto", R.drawable.face_auto),
}

/** The face chosen in the app, and whether the bunnyOS face is the one the watch is showing. */
internal class FaceChoiceStore(private val prefs: SharedPreferences) {
    constructor(context: Context) : this(context.applicationContext.getSharedPreferences("faces", Context.MODE_PRIVATE))

    /** [FaceChoice.AUTO] until something is chosen, and for a saved name this version no longer has. */
    var choice: FaceChoice
        get() = prefs.getString(CHOICE, null).let { name -> FaceChoice.entries.firstOrNull { it.name == name } } ?: FaceChoice.AUTO
        set(value) { prefs.edit().putString(CHOICE, value.name).apply() }

    /** True while the face's slot is bound to the app, which the system does only for the active watch face. */
    var active: Boolean
        get() = prefs.getBoolean(ACTIVE, false)
        set(value) { prefs.edit().putBoolean(ACTIVE, value).apply() }

    private companion object {
        const val CHOICE = "choice"
        const val ACTIVE = "active"
    }
}
