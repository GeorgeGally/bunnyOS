package com.bunnyos.voice

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.bunnyos.talk.TalkApi
import com.bunnyos.talk.TalkStore
import org.json.JSONObject
import java.net.URI

/** What a parent has allowed. Off unless the server says on and hands over a token. */
internal data class VoiceConfig(
    val enabled: Boolean,
    val gatewayUrl: String?,
    val gatewayToken: String?,
    /** What the parent lets the Friend call the child; only ever spoken by the greeting, never sent to the chat model. */
    val names: List<String> = emptyList(),
) {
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

        private val nameShape = Regex("^\\p{L}[\\p{L} '\u2019-]{0,23}$")
        const val MAX_NAMES = 3

        /** At most [MAX_NAMES] plain short names; anything odd is dropped. */
        fun cleanNames(raw: List<String>): List<String> =
            raw.map { it.trim() }.filter { nameShape.matches(it) }.distinctBy { it.lowercase() }.take(MAX_NAMES)

        private fun namesOf(j: JSONObject): List<String> {
            val a = j.optJSONArray("names") ?: return emptyList()
            return cleanNames((0 until a.length()).mapNotNull { a.optString(it, "").takeIf { s -> s.isNotEmpty() } })
        }

        /** Parses the BunnyTalk `GET voice` reply for the watch. Any doubt means off. */
        fun parse(raw: String): VoiceConfig = runCatching {
            val j = JSONObject(raw)
            if (!j.optBoolean("enabled", false)) return OFF
            val token = j.optString("gatewayToken", "")
            if (!tokenShape.matches(token)) return OFF
            VoiceConfig(true, cleanUrl(j.optString("gatewayUrl", "")), token, namesOf(j))
        }.getOrDefault(OFF)

        fun encode(c: VoiceConfig): String =
            JSONObject().put("enabled", c.enabled).put("url", c.gatewayUrl ?: JSONObject.NULL).put("token", c.gatewayToken ?: JSONObject.NULL)
                .put("names", org.json.JSONArray(c.names)).toString()

        fun decode(raw: String?): VoiceConfig = runCatching {
            val j = JSONObject(raw ?: return OFF)
            val token = j.optString("token", "")
            if (!j.optBoolean("enabled", false) || !tokenShape.matches(token)) OFF
            else VoiceConfig(true, cleanUrl(j.optString("url", "")), token, namesOf(j))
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

    /** When [sync] last ran (elapsed realtime), 0 before the first. */
    @Volatile var lastSyncAt = 0L
        private set

    /** True when a paired watch could learn something new from the server (never for debug overrides). */
    fun pairedForSync(ctx: Context): Boolean = debugOverride == null && TalkStore(ctx).identity() != null

    private fun config(ctx: Context): VoiceConfig =
        debugOverride ?: if (TalkStore(ctx).identity() == null) VoiceConfig.OFF else VoiceConfig.decode(TalkStore(ctx).voice())

    /** True only while a parent has switched Friend voice on for a paired watch. The microphone must not start otherwise. */
    fun enabled(ctx: Context): Boolean = config(ctx).enabled

    const val UNPAIRED_LINE = "Pair this watch in BunnyTalk so I can talk"
    const val REPAIR_LINE = "Pair this watch again in BunnyTalk"

    /** The pairing changed outside [sync]; a page showing the talk affordance asks again. */
    fun changed() { revision++ }

    /** True when voice cannot work until the watch is paired (again) in BunnyTalk, so a press should open its pairing screen. */
    fun needsPairing(ctx: Context): Boolean = debugOverride == null && TalkStore(ctx).identity() == null
    const val OFF_LINE = "Voice is off. Turn on Friend voice in BunnyTalk"
    const val NO_CONNECTION_LINE = "No connection. Connect the watch to Wi-Fi or your phone, then try again."

    /** True when the last check could not reach BunnyTalk at all; cleared by any real answer. Never changes the stored switch. */
    var unreachable by androidx.compose.runtime.mutableStateOf(false)
        private set

    /** Why the Friend cannot talk, in plain words for the screen, or null while voice is on. */
    fun offReason(ctx: Context): String? = when {
        enabled(ctx) -> null
        debugOverride == null && TalkStore(ctx).needsRepair() -> REPAIR_LINE
        debugOverride == null && TalkStore(ctx).identity() == null -> UNPAIRED_LINE
        else -> VoiceRecheck.offLine(unreachable)
    }

    /** The names the parent set for the greeting; empty while voice is off. */
    fun names(ctx: Context): List<String> = config(ctx).takeIf { it.enabled }?.names.orEmpty()

    fun gatewayToken(ctx: Context): String? = config(ctx).gatewayToken

    fun gatewayUrl(ctx: Context): String = config(ctx).gatewayUrl ?: VoiceConfig.DEFAULT_URL

    /**
     * Fetches the parent's switch from BunnyTalk and stores it. Blocking; call off the main thread.
     * Offline or server errors keep the last known answer; an explicit "off" turns voice off. A rejected credential (401) is a
     * lost pairing, never "voice off": the pairing is forgotten (unsent notes kept) so the watch asks to be paired again.
     */
    fun sync(ctx: Context) {
        val store = TalkStore(ctx)
        val who = store.identity() ?: return
        lastSyncAt = android.os.SystemClock.elapsedRealtime()
        try {
            val raw = String(TalkApi.request("voice", who.token), Charsets.UTF_8)
            store.setVoice(VoiceConfig.encode(VoiceConfig.parse(raw)), who.id)
            unreachable = false
            revision++
        } catch (e: com.bunnyos.talk.TalkHttp) {
            unreachable = false
            when (VoiceRecheck.answer(e.status)) {
                VoiceRecheck.Answer.PAIRING_LOST -> if (store.forget(who.id)) { com.bunnyos.talk.TalkSignals.changed(); revision++ }
                VoiceRecheck.Answer.OFF -> { store.setVoice(VoiceConfig.encode(VoiceConfig.OFF), who.id); revision++ }
                VoiceRecheck.Answer.KEEP -> {}
            }
        } catch (e: Exception) {
            if (VoiceRecheck.isUnreachable(e)) { unreachable = true; revision++ }
        }
    }
}
