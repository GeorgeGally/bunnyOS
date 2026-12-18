package com.bunnyos.voice

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/**
 * What the Friend says back, and the face it says it with: idle, happy, surprised or thinking. [play] is set when the child
 * asked for music: what to look for on the watch, blank for any song. [place] is set when the child asked where a place is:
 * its name, for the watch to find in its own table. With either the watch answers itself and [text] is not said.
 */
data class GatewayReply(val text: String, val mood: String, val fallback: Boolean, val play: String? = null, val place: String? = null)

/**
 * The only place a child's words leave the watch: `POST {baseUrl}/v1/talk` to the owner's gateway,
 * with a bearer token, today's date and what the parent lets the Friend call the child. Every failure becomes a spoken [GatewayReply.fallback] so the Friend never
 * goes silent; nothing here throws except cancellation.
 */
class GatewayClient(
    private val baseUrl: String,
    private val tokenProvider: () -> String?,
    /** Debug timing marks ("request_sent", "first_byte") as a monotonic millisecond clock; a no-op in release. */
    private val mark: (String, Long) -> Unit = { _, _ -> },
    /** Whether the watch has a network at this moment. */
    private val online: () -> Boolean = { true },
    /** What the parent lets the Friend call the child, main name first; read off the main thread. */
    private val names: () -> List<String> = { emptyList() },
    /** The watch's own date; sent with every question, as the model does not know what day it is. */
    private val today: () -> LocalDate = { LocalDate.now() },
    /** The special day the watch is dressed for, as its one word, or null; never a date, an age or a name. */
    private val occasion: () -> String? = { null },
) {

    suspend fun talk(text: String, friend: String, context: List<Pair<String, String>>): GatewayReply =
        withContext(Dispatchers.IO) {
            val token = tokenProvider()?.takeIf { it.isNotBlank() }
            val base = baseUrl.trim().trimEnd('/')
            if (token == null || !base.startsWith("https://") && !base.startsWith("http://")) {
                return@withContext fallback(Failure.NOT_SET_UP)
            }
            // the same id each time, so the gateway answers the question once however often it has to be asked
            val body = requestBody(text, friend, context, java.util.UUID.randomUUID().toString(), names(), today(), occasion = occasion())
            val waitMs = if (mayBeStory(text, context)) STORY_TIMEOUT_MS else TIMEOUT_MS
            val startedAt = nowMs()
            // the watch drops its Wi-Fi and is back a second or two later, often mid-question: wait for it quietly and ask again
            var tries = 0
            var giveUpAt = 0L
            while (true) {
                try {
                    return@withContext post("$base/v1/talk", token, body, waitMs)
                } catch (e: java.io.IOException) {
                    android.util.Log.w("GatewayClient", "talk failed: ${e.javaClass.simpleName} try=${++tries}")
                } catch (e: RuntimeException) {
                    return@withContext fallback(Failure.BROKEN)
                }
                if (tries == 1) giveUpAt = nowMs() + ASK_AGAIN_MS
                // a gateway that never answered has had its time
                if (nowMs() - startedAt >= waitMs) break
                do delay(ASK_AGAIN_GAP_MS * tries) while (!online() && nowMs() < giveUpAt)
                if (nowMs() >= giveUpAt) break
            }
            fallback(Failure.OFFLINE)
        }

    private fun post(url: String, token: String, body: ByteArray, waitMs: Int): GatewayReply {
        val c = URL(url).openConnection() as HttpURLConnection
        var failed = false
        try {
            c.requestMethod = "POST"
            c.instanceFollowRedirects = false
            c.useCaches = false
            c.connectTimeout = CONNECT_TIMEOUT_MS
            c.readTimeout = waitMs
            c.doOutput = true
            c.setRequestProperty("Authorization", "Bearer $token")
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("Accept", "application/json")
            c.setFixedLengthStreamingMode(body.size)
            c.outputStream.use { it.write(body) }
            mark("request_sent", nowMs())
            val status = c.responseCode
            mark("first_byte", nowMs())
            if (status !in 200..299) { failed = true; return fallback(failureFor(status)) }
            return parseReply(readLimited(c.inputStream))
        } catch (e: java.io.IOException) {
            failed = true
            throw e
        } finally {
            // a clean exchange leaves the socket in the pool so the next question skips DNS, TCP and TLS
            if (failed) c.disconnect()
        }
    }

    private fun readLimited(input: java.io.InputStream): String = input.use {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(2048)
        while (true) {
            val n = it.read(buffer)
            if (n < 0) break
            if (out.size() + n > MAX_REPLY_BYTES) throw java.io.IOException("reply too large")
            out.write(buffer, 0, n)
        }
        out.toString(Charsets.UTF_8.name())
    }

    internal enum class Failure(val line: String) {
        NOT_SET_UP("I need a grown-up to finish setting me up."),
        OFFLINE("I can't reach my friends in the clouds right now."),
        BUSY("I'm a little sleepy. Ask me again soon."),
        BROKEN("Hmm, I lost my words. Try again."),
    }

    companion object {
        const val TIMEOUT_MS = 10_000
        /** A whole bedtime story takes the gateway much longer to write and check than a short answer. */
        const val STORY_TIMEOUT_MS = 45_000
        private val STORY = Regex("\\b(?:story|stories|tales?|fairytales?)\\b", RegexOption.IGNORE_CASE)

        /** The answer may be a story: asked for now, or the turn before ("another one"). */
        internal fun mayBeStory(text: String, context: List<Pair<String, String>>) =
            STORY.containsMatchIn(text) || context.lastOrNull { it.first == "user" }?.let { STORY.containsMatchIn(it.second) } == true

        private const val CONNECT_TIMEOUT_MS = 5_000
        /** No new try later than this after the first one failed: the child is waiting. Wi-Fi was back within 3 s in most drops. */
        private const val ASK_AGAIN_MS = 6_000L
        private const val ASK_AGAIN_GAP_MS = 400L
        private const val WARM_TIMEOUT_MS = 4_000
        /** A pooled socket is good for a few minutes; warming again sooner than this does nothing useful. */
        const val WARM_EVERY_MS = 30_000L

        internal fun nowMs() = System.nanoTime() / 1_000_000L

        private val gate = WarmGate(WARM_EVERY_MS)

        /**
         * Opens (and pools) the connection to [baseUrl] ahead of a question, with the cheap unauthenticated health check,
         * so the real request skips DNS, TCP and TLS. Call it when the child's finger goes down; it returns at once, runs
         * on a background thread, never throws, and does nothing more often than every [WARM_EVERY_MS].
         */
        fun warm(baseUrl: String) {
            val base = baseUrl.trim().trimEnd('/')
            if (!base.startsWith("https://") && !base.startsWith("http://")) return
            if (!gate.allow(nowMs())) return
            Thread({
                runCatching {
                    val c = URL("$base/healthz").openConnection() as HttpURLConnection
                    c.instanceFollowRedirects = false
                    c.useCaches = false
                    c.connectTimeout = WARM_TIMEOUT_MS
                    c.readTimeout = WARM_TIMEOUT_MS
                    c.inputStream.use { it.readBytes() }
                }
            }, "gateway-warm").apply { isDaemon = true }.start()
        }

        private const val MAX_QUERY = 80
        private const val MAX_REPLY_BYTES = 16 * 1024
        private val MOODS = setOf("idle", "happy", "surprised", "thinking")

        internal fun failureFor(status: Int) = when (status) {
            401, 403 -> Failure.NOT_SET_UP
            429 -> Failure.BUSY
            else -> Failure.BROKEN
        }

        internal fun fallback(why: Failure) = GatewayReply(why.line, "idle", true)

        internal fun requestBody(text: String, friend: String, context: List<Pair<String, String>>, id: String? = null, names: List<String> = emptyList(), today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault(), occasion: String? = null): ByteArray {
            val turns = JSONArray()
            for ((role, said) in context) turns.put(JSONObject().put("role", role).put("text", said))
            return JSONObject().put("text", text).put("friend", friend).put("context", turns).putOpt("id", id)
                .putOpt("names", names.takeIf { it.isNotEmpty() }?.let { JSONArray(it) })
                .put("today", JSONObject().put("date", today.toString()).put("weekday", today.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)).put("timezone", zone.id))
                .putOpt("occasion", occasion)
                .toString().toByteArray(Charsets.UTF_8)
        }

        /** A reply with no usable text, or text that is not JSON, is a broken gateway, not a silent Friend. */
        internal fun parseReply(raw: String): GatewayReply {
            val json = try { JSONObject(raw) } catch (e: org.json.JSONException) { return fallback(Failure.BROKEN) }
            val text = json.optString("text").trim()
            // the only things the gateway may ask the watch to do; anything else is ignored, coordinates too
            val action = json.optJSONObject("action")
            val play = action?.takeIf { it.optString("type") == "play" }?.optString("query")?.trim()?.take(MAX_QUERY)
            val place = action?.takeIf { it.optString("type") == "show_place" }?.optString("place")?.trim()?.take(MAX_QUERY)?.ifEmpty { null }
            if (text.isEmpty() && play == null && place == null) return fallback(Failure.BROKEN)
            val mood = json.optString("mood").takeIf { it in MOODS } ?: "idle"
            return GatewayReply(text, mood, json.optBoolean("fallback", false), play, place)
        }
    }
}
