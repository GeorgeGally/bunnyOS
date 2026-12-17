package com.bunnyos.voice

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.bunnyos.talk.TalkApi
import com.bunnyos.talk.TalkStore
import org.json.JSONObject
import java.net.URI

/** What a parent has allowed. Off unless the server says on and hands over a token. */
internal data class VoiceConfig(val enabled: Boolean, val gatewayUrl: String?, val gatewayToken: String?) {
    companion object {
        const val DEFAULT_URL = "https://bunnyvoice.example.invalid"
        val OFF = VoiceConfig(false, null, null)
        private val tokenShape = Regex("^[A-Za-z0-9._~+/=-]{16,512}$")

        /** Gateway URLs must be plain https origins; anything else falls back to the default. */
        fun cleanUrl(raw: String?): String? {
            val u = runCatching { URI(raw ?: return null) }.getOrNull() ?: return null
            if (u.scheme != "https" || u.host.isNullOrBlank() || u.userInfo != null || u.query != null || u.fragment != null) return null
            if (!(u.path.isNullOrEmpty() || u.path == "/")) return null
            return "https://" + u.authority
        }

        /** Parses the BunnyTalk `GET voice` reply for the watch. Any doubt means off. */
        fun parse(raw: String): VoiceConfig = runCatching {
            val j = JSONObject(raw)
            if (!j.optBoolean("enabled", false)) return OFF
            val token = j.optString("gatewayToken", "")
            if (!tokenShape.matches(token)) return OFF
            VoiceConfig(true, cleanUrl(j.optString("gatewayUrl", "")), token)
        }.getOrDefault(OFF)

        fun encode(c: VoiceConfig): String =
            JSONObject().put("enabled", c.enabled).put("url", c.gatewayUrl ?: JSONObject.NULL).put("token", c.gatewayToken ?: JSONObject.NULL).toString()

        fun decode(raw: String?): VoiceConfig = runCatching {
            val j = JSONObject(raw ?: return OFF)
            val token = j.optString("token", "")
            if (!j.optBoolean("enabled", false) || !tokenShape.matches(token)) OFF
            else VoiceConfig(true, cleanUrl(j.optString("url", "")), token)
        }.getOrDefault(OFF)
    }
}

/**
 * Watch-side Friend voice settings. The switch and the gateway token come from the parent through BunnyTalk and are kept
 * in the same encrypted store as the watch's BunnyTalk credential, so unpairing the watch removes them too.
 */
object VoiceSettings {
    const val OFF_MESSAGE = "Ask a grown-up to turn on talking"

    /** Debug builds only: set by the adb `voiceurl`/`voicetoken`/`voiceoff` extras so the emulator can test without pairing. Never set in a release build. */
    @Volatile internal var debugOverride: VoiceConfig? = null
        set(value) { field = value; revision++ }

    /** Changes whenever the stored answer may have changed, so a page that shows the talk affordance recomposes. */
    var revision by androidx.compose.runtime.mutableIntStateOf(0)
        private set

    private fun config(ctx: Context): VoiceConfig =
        debugOverride ?: if (TalkStore(ctx).identity() == null) VoiceConfig.OFF else VoiceConfig.decode(TalkStore(ctx).voice())

    /** True only while a parent has switched Friend voice on for a paired watch. The microphone must not start otherwise. */
    fun enabled(ctx: Context): Boolean = config(ctx).enabled

    fun gatewayToken(ctx: Context): String? = config(ctx).gatewayToken

    fun gatewayUrl(ctx: Context): String = config(ctx).gatewayUrl ?: VoiceConfig.DEFAULT_URL

    /**
     * Fetches the parent's switch from BunnyTalk and stores it. Blocking; call off the main thread.
     * Offline or server errors keep the last known answer; a rejected credential or an explicit "off" turns voice off.
     */
    fun sync(ctx: Context) {
        val store = TalkStore(ctx)
        val who = store.identity() ?: return
        try {
            val raw = String(TalkApi.request("voice", who.token), Charsets.UTF_8)
            store.setVoice(VoiceConfig.encode(VoiceConfig.parse(raw)), who.id)
            revision++
        } catch (e: com.bunnyos.talk.TalkHttp) {
            if (e.status == 401 || e.status == 403 || e.status == 404) { store.setVoice(VoiceConfig.encode(VoiceConfig.OFF), who.id); revision++ }
        } catch (_: Exception) {
        }
    }
}
