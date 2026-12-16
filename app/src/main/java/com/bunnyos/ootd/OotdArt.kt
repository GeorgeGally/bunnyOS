package com.bunnyos.ootd

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Pim as she is dressed right now, a small picture for the games stack's splash. */
object OotdArt {
    var splash by mutableStateOf<Bitmap?>(null)
        private set
    private var busy = false

    /** Build the picture off the UI thread; the old one stays up until the new one is ready. */
    fun refresh(context: Context) {
        if (busy) return
        busy = true
        val app = context.applicationContext
        Thread {
            runCatching {
                val m = Manifest.parse(app.assets.open("ootd/items.json").bufferedReader().use { it.readText() })
                val look = Store(app).loadCurrent()?.takeIf { o -> o.worn.values.all { m.itemOrNull(it.id) != null } } ?: m.defaultLook
                val full = Figure(app.assets, m).compose(look)
                splash = Bitmap.createScaledBitmap(full, full.width / 2, full.height / 2, true)
            }
            busy = false
        }.start()
    }
}
