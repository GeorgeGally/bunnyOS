package com.bunnyos.voice

import android.content.Context
import com.bunnyos.BuildConfig

// STUB for worker 4 (settings and pairing). The owner deletes this file when the real VoiceSettings lands.

/** Where voice is switched on and the gateway is found. Owner: worker 4. */
object VoiceSettings {
    private const val FILE = "bunnyos_voice_stub"

    /** Off for children until a grown-up turns it on; on in debug builds so it can be tried at once. */
    fun enabled(ctx: Context): Boolean =
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean("enabled", BuildConfig.DEBUG)

    fun gatewayToken(ctx: Context): String? =
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString("token", null)

    fun gatewayUrl(ctx: Context): String =
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString("url", "") ?: ""
}
