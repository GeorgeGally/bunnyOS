package com.bunnyos.voice

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * `POST {baseUrl}/v1/speak` with {text, friend}: only the Friend's reply text and a character id leave
 * the watch, never what the child said. Returns WAV bytes. Blocking; call off the main thread.
 */
internal class SpeakClient(private val baseUrl: String, private val token: String) {

    fun fetch(text: String, friend: String): ByteArray {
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
            c.setRequestProperty("Accept", "audio/wav")
            c.setFixedLengthStreamingMode(body.size)
            c.outputStream.use { it.write(body) }
            val status = c.responseCode
            if (status !in 200..299) throw IOException("speak status $status")
            return readLimited(c.inputStream)
        } finally {
            c.disconnect()
        }
    }

    private fun readLimited(input: java.io.InputStream): ByteArray = input.use {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val n = it.read(buffer)
            if (n < 0) break
            if (out.size() + n > MAX_AUDIO_BYTES) throw IOException("audio too large")
            out.write(buffer, 0, n)
        }
        out.toByteArray()
    }

    companion object {
        const val TIMEOUT_MS = 8_000
        const val MAX_AUDIO_BYTES = 4 * 1024 * 1024

        internal fun requestBody(text: String, friend: String): ByteArray =
            JSONObject().put("text", text).put("friend", friend).toString().toByteArray(Charsets.UTF_8)
    }
}
