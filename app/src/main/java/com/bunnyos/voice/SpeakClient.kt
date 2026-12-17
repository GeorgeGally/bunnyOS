package com.bunnyos.voice

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * `POST {baseUrl}/v1/speak` with {text, friend}: only the Friend's reply text and a character id leave
 * the watch, never what the child said. Streams raw PCM. Blocking; call off the main thread.
 */
internal class SpeakClient(private val baseUrl: String, private val token: String) {

    /** Open the connection ahead of the first sentence (TLS and all) so that sentence starts sooner. Best effort. */
    fun warm() {
        val base = baseUrl.trim().trimEnd('/')
        if (!base.startsWith("https://") && !base.startsWith("http://")) return
        runCatching {
            val c = URL("$base/healthz").openConnection() as HttpURLConnection
            try {
                c.connectTimeout = TIMEOUT_MS; c.readTimeout = TIMEOUT_MS; c.useCaches = false
                c.inputStream.use { it.readBytes() }
            } finally { c.disconnect() }
        }
    }

    /**
     * Streams the audio: [onRate] once with the sample rate, then [onChunk] with raw 16-bit little-endian
     * mono PCM bytes as they arrive. Stops quietly when [cancelled] turns true. Throws IOException on failure.
     */
    fun stream(text: String, friend: String, cancelled: () -> Boolean, onRate: (Int) -> Unit, onChunk: (ByteArray) -> Unit) {
        val base = baseUrl.trim().trimEnd('/')
        if (!base.startsWith("https://") && !base.startsWith("http://")) throw IOException("not set up")
        val c = URL("$base/v1/speak").openConnection() as HttpURLConnection
        try {
            val body = requestBody(text, friend)
            c.requestMethod = "POST"
            c.instanceFollowRedirects = false
            c.useCaches = false
            c.connectTimeout = TIMEOUT_MS
            c.readTimeout = TIMEOUT_MS
            c.doOutput = true
            c.setRequestProperty("Authorization", "Bearer $token")
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("Accept", "audio/pcm")
            c.setFixedLengthStreamingMode(body.size)
            c.outputStream.use { it.write(body) }
            val status = c.responseCode
            if (status !in 200..299) throw IOException("speak status $status")
            val rate = rateOf(c.contentType)
            onRate(rate)
            var total = 0
            c.inputStream.use { input ->
                val buffer = ByteArray(4096)
                while (!cancelled()) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    total += n
                    if (total > MAX_AUDIO_BYTES) throw IOException("audio too large")
                    onChunk(buffer.copyOf(n))
                }
            }
        } finally {
            c.disconnect()
        }
    }

    companion object {
        const val TIMEOUT_MS = 8_000
        const val MAX_AUDIO_BYTES = 4 * 1024 * 1024

        const val DEFAULT_RATE = 24_000

        /** `audio/pcm; rate=24000` gives 24000; anything unreadable or odd means the gateway's own 24000. */
        internal fun rateOf(contentType: String?): Int {
            val r = Regex("rate=(\\d{4,6})").find(contentType.orEmpty())?.groupValues?.get(1)?.toIntOrNull()
            return r?.takeIf { it in 8_000..48_000 } ?: DEFAULT_RATE
        }

        internal fun requestBody(text: String, friend: String): ByteArray =
            JSONObject().put("text", text).put("friend", friend).toString().toByteArray(Charsets.UTF_8)
    }
}
