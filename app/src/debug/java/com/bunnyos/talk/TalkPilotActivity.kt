package com.bunnyos.talk

import android.app.Activity
import android.os.Bundle
import android.media.MediaPlayer
import android.text.InputType
import android.view.View
import android.widget.*
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.Executors

/** Local synthetic developer probe. Not part of the release APK or the child pager.
 *  Use adb reverse tcp:8787 tcp:8787; this does NOT establish standalone Wi-Fi proof.
 */
class TalkPilotActivity : Activity() {
    private val executor = Executors.newSingleThreadExecutor()
    private val base = "http://127.0.0.1:8787/pilot/v1/"
    private lateinit var tokenInput: EditText
    private lateinit var status: TextView
    private lateinit var notes: LinearLayout
    private lateinit var buttons: List<Button>
    private var token: String? = null
    private var pending: Pair<String, String>? = null
    private var player: MediaPlayer? = null
    private var playingFile: File? = null
    private var generation = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 22, 24, 22)
        }
        val scroll = ScrollView(this).apply { addView(column) }
        column.addView(TextView(this).apply { text = "BunnyTalk\nTEST SOUND ONLY"; textSize = 16f })
        tokenInput = EditText(this).apply {
            hint = "Child test token"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            isSingleLine = true
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            setSaveEnabled(false)
        }
        column.addView(tokenInput)
        status = TextView(this).apply { text = "ADB reverse only" }
        val connect = button("Connect") {
            val value = tokenInput.text.toString()
            if (!Regex("^[a-f0-9]{64}$").matches(value)) { status.text = "Invalid token"; return@button }
            tokenInput.text.clear()
            token = value
            refresh()
        }
        val dad = button("Parent A") { send("parent-a") }
        val mum = button("Parent B") { send("parent-b") }
        val both = button("Both") { send("parent-a,parent-b") }
        val retry = button("Retry / inbox") {
            val item = pending
            if (item != null) send(item.second) else refresh()
        }
        buttons = listOf(connect,dad,mum,both,retry)
        buttons.forEach { column.addView(it) }
        column.addView(status)
        notes = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        column.addView(notes)
        setContentView(scroll)
    }

    private fun button(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        setOnClickListener { action() }
    }

    private fun request(secret: String, path: String, method: String = "GET",
                        headers: Map<String,String> = emptyMap(), body: ByteArray? = null): ByteArray {
        val connection = URL(base + path).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 7000
            connection.readTimeout = 10000
            connection.setRequestProperty("Authorization", "Bearer $secret")
            headers.forEach { (k,v) -> connection.setRequestProperty(k,v) }
            if (body != null) {
                connection.doOutput = true
                connection.setFixedLengthStreamingMode(body.size)
                connection.outputStream.use { it.write(body) }
            }
            if (connection.responseCode !in 200..299) throw IllegalStateException("HTTP ${connection.responseCode}")
            return connection.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(4096)
                while (true) {
                    val n = input.read(chunk)
                    if (n < 0) break
                    if (output.size() + n > 1024 * 1024) throw IllegalStateException("Response too large")
                    output.write(chunk,0,n)
                }
                output.toByteArray()
            }
        } finally { connection.disconnect() }
    }

    private fun work(label: String, operation: (String) -> Unit) {
        val secret = token ?: run { status.text = "Connect first"; return }
        val current = generation
        buttons.forEach { it.isEnabled = false }
        status.text = label
        executor.execute {
            try {
                val me = JSONObject(String(request(secret,"me"), Charsets.UTF_8))
                check(me.getString("member") == "child") { "Child test token required" }
                operation(secret)
            } catch (e: Exception) {
                runOnUiThread {
                    if (generation == current && !isFinishing) status.text = "Failed; retry. " + (e.message ?: "Network")
                }
            } finally {
                runOnUiThread {
                    if (generation == current && !isFinishing) buttons.forEach { it.isEnabled = true }
                }
            }
        }
    }

    private fun send(recipients: String) {
        if (pending != null && pending?.second != recipients) {
            status.text = "Retry pending note first"; return
        }
        val item = pending ?: (UUID.randomUUID().toString() to recipients).also { pending = it }
        work("Sending test tone…") { secret ->
            val fixture = request(secret,"fixture")
            request(secret,"messages","POST",mapOf("Content-Type" to "audio/wav",
                "X-Client-Id" to item.first,"X-Recipients" to item.second),fixture)
            runOnUiThread { if (!isFinishing) { pending = null; status.text = "Sent"; } }
            loadNotes(secret)
        }
    }

    private fun refresh() = work("Checking inbox…") { loadNotes(it) }
    private fun loadNotes(secret: String) {
        val result = JSONObject(String(request(secret,"messages"),Charsets.UTF_8)).getJSONArray("messages")
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            notes.removeAllViews()
            for (i in 0 until result.length()) {
                val note = result.getJSONObject(i)
                val id = note.getString("id")
                val sender = note.getString("sender")
                if (sender == "child") {
                    notes.addView(TextView(this).apply { text = "Sent → " + note.getJSONArray("recipients").toString() })
                } else {
                    notes.addView(button("Play $sender") { play(id) })
                }
            }
            status.text = "${result.length()} test notes"
        }
    }

    private fun play(id: String) {
        stopPlayer()
        work("Loading test sound…") { secret ->
            val bytes = request(secret,"messages/$id/audio")
            val file = File.createTempFile("bunny-pilot-",".wav",cacheDir)
            file.writeBytes(bytes)
            runOnUiThread {
                if (isFinishing || isDestroyed || !hasWindowFocus()) { file.delete(); return@runOnUiThread }
                stopPlayer()
                playingFile = file
                try {
                    val p = MediaPlayer()
                    player = p
                    p.setDataSource(file.absolutePath)
                    p.setOnCompletionListener {
                        stopPlayer()
                        work("Saving listened receipt…") { auth ->
                            request(auth,"messages/$id/receipt","PUT",mapOf("Content-Type" to "application/json"),
                                """{"state":"listened"}""".toByteArray())
                            loadNotes(auth)
                        }
                    }
                    p.setOnErrorListener { _,_,_ -> stopPlayer(); status.text = "Playback failed"; true }
                    p.setOnPreparedListener { if (player === it && hasWindowFocus()) it.start() else stopPlayer() }
                    p.prepareAsync()
                } catch (_: Exception) { stopPlayer(); status.text = "Playback failed" }
            }
        }
    }
    private fun stopPlayer() {
        player?.release()
        player = null
        playingFile?.delete()
        playingFile = null
    }
    override fun onStop() { stopPlayer(); super.onStop() }
    override fun onDestroy() {
        generation++
        stopPlayer()
        token = null
        pending = null
        executor.shutdownNow()
        super.onDestroy()
    }
}
