package com.bunnyos.faces

import android.content.Context
import android.content.SharedPreferences
import com.bunnyos.Accent
import com.bunnyos.friends.FriendStore

/**
 * The looks of the bunnyOS watch face, in the order the app shows them.
 *
 * [value] is what the face reads from the app's complication: it must be the position (from 1) of [mode] in the face's
 * own "mode" options (watchface.xml).
 */
internal enum class FaceChoice(val value: Int, val mode: String, val label: String) {
    FRIEND(1, "friend", "Friend"),
    HANDS(2, "hands", "Hands"),
    BIG(3, "big", "Big digits"),
    NIGHT(4, "night", "Night"),
    AMBER(5, "amber", "Amber"),
    BLOCKS(6, "blocks", "Blocks"),
    ROWS(7, "rows", "Rows"),
    MONDRIAN(8, "mond", "Mondrian"),
    GRADIENT(9, "gradient", "Gradient"),
    ORBIT(10, "orbit", "Orbit"),
    DIAL(11, "analog", "Dial"),
    NUMBERS(12, "digital", "Numbers"),
    WATER(13, "water", "Water"),
    EGG(14, "egg", "Egg"),
    PEEK(15, "peek", "Bunny"),
    GARDEN(16, "garden", "Caterpillar"),
    FISH(17, "fish", "Fish"),
    PAWS(18, "paws", "Paws"),
    ROMAN(19, "roman", "Roman"),
    DOT(20, "dot", "Dot"),
    RINGS(21, "rings", "Rings"),
    WATER_HANDS(22, "waterhands", "Water hands"),
    GOOGLY(23, "googly", "Googly");

    /** The asset with this look's picture in system colour [colour]. */
    fun preview(colour: Int) = "faces/${name.lowercase()}_$colour.webp"

    companion object {
        /** The clock the app has always shown. */
        val DEFAULT = DIAL
    }
}

/**
 * The system colours as the watch face numbers them: the "colour" options of watchface.xml, COLOURS in
 * tools/generate-watchface-styles.py. A number never changes or comes back, wherever the picker shows its colour, so a
 * colour set in the system picker stays what it was. 11 (Coral) and 13 (Slate) are gone: near twins of Orange and Sky.
 */
internal object FaceColours {
    val all = mapOf(
        0 to Accent.DEFAULT, 1 to Accent.SORBET, 2 to Accent.ROSE, 3 to 0xFF85CEFF.toInt(), 4 to 0xFFC3A3FA.toInt(),
        5 to 0xFFFFD36C.toInt(), 6 to 0xFF2FAE5B.toInt(), 7 to 0xFF2E7DE6.toInt(), 8 to 0xFF8E5BE8.toInt(),
        9 to 0xFFFFB388.toInt(), 10 to com.bunnyos.Accent.CHERRY, 12 to 0xFFFFDBAD.toInt(),
    )

    /** What the face adds its colour number to, to tell it from the plain end of the range older versions sent. */
    const val BASE = 100

    /** The number of the system colour in use. */
    val current: Int get() = all.entries.firstOrNull { it.value == Accent.base }?.key ?: 0
}

/** The Friend chosen in the app as the watch face knows it: the "friend" options of watchface.xml are the animals in their own order. */
internal object FaceFriend {
    fun current(context: Context): String = FriendStore.get(context).current.name.lowercase()

    /** What the face reads to pick the Friend's pictures: minus the animal's place, so the bunny stays the answer of an app that sends none. */
    fun number(context: Context): Int = -FriendStore.get(context).current.ordinal
}

/** The face chosen in the app, and whether the bunnyOS face is the one the watch is showing. */
internal class FaceChoiceStore(private val prefs: SharedPreferences) {
    constructor(context: Context) : this(context.applicationContext.getSharedPreferences("faces", Context.MODE_PRIVATE))

    /** [FaceChoice.DEFAULT] until something is chosen, and for a saved name this version no longer has (Auto, once). The old digital clock is Numbers. */
    var choice: FaceChoice
        get() = chosen ?: FaceChoice.DEFAULT
        set(value) { prefs.edit().putString(CHOICE, value.name).apply() }

    /**
     * What the watch face is told: the look chosen in the app, or 0, which leaves the look picked in the watch's own
     * picker on show. Never [FaceChoice.DEFAULT] for want of a choice: that drew the dial over whatever was picked.
     */
    val sent: Int get() = chosen?.value ?: 0

    private val chosen: FaceChoice?
        get() = prefs.getString(CHOICE, null).let { name ->
            if (name == "DIGITAL") FaceChoice.NUMBERS else FaceChoice.entries.firstOrNull { it.name == name }
        }

    /**
     * True while the face's slot is bound to the app, which the system does only for the active watch face. Not to be
     * trusted from Wear OS 6, which does not say when another face takes over: there [FacePush.active] knows.
     */
    var active: Boolean
        get() = prefs.getBoolean(ACTIVE, false)
        set(value) { prefs.edit().putBoolean(ACTIVE, value).apply() }

    /** The token of the face last put on the watch by [FacePush], which changes with the face; null before the first. */
    var pushed: String?
        get() = prefs.getString(PUSHED, null)
        set(value) { prefs.edit().putString(PUSHED, value).apply() }

    private companion object {
        const val PUSHED = "pushed"
        const val CHOICE = "choice"
        const val ACTIVE = "active"
    }
}
