package com.bunnyos.settings

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** How bright the screen is. It is the watch's own setting where bunnyOS may change it, and bunnyOS's own window where it may not. */
internal object ScreenGlow {
    private const val KEY = "brightness"
    /** The step bunnyOS keeps for its own window; null while the watch's setting is the one in use. */
    var own by mutableStateOf<Int?>(null); private set

    private fun prefs(context: Context) = context.getSharedPreferences("bunnyos_settings", Context.MODE_PRIVATE)

    fun init(context: Context) { own = prefs(context).getInt(KEY, 0).takeIf { it in 1..ScreenLogic.STEPS } }

    fun step(context: Context) = own ?: ScreenLogic.step(WatchSystem.brightness(context))

    fun set(context: Context, step: Int) {
        val keep = ScreenLogic.keep(step) { WatchSystem.setBrightness(context, it) }
        own = keep
        prefs(context).edit().apply { if (keep == null) remove(KEY) else putInt(KEY, keep) }.apply()
    }
}
