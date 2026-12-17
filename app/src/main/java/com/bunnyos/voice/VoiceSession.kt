package com.bunnyos.voice

import android.content.Context
import com.bunnyos.friends.face.FaceState
import com.bunnyos.friends.face.FriendFaceController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

internal enum class VoiceState { IDLE, LISTENING, THINKING, SPEAKING }

/**
 * One conversation with the Friend: Idle, Listening, Thinking, Speaking, Idle. Everything runs on
 * the main thread through [scope]. Words go to [route] first and only a [RouteResult.Cloud] goes
 * to [talk]. Every failure, cancel and timeout lands back in Idle with the face at rest.
 *
 * Only cloud turns are remembered (the last [MAX_TURNS] lines), because those are the only words
 * the gateway ever sees; whatever the watch answers itself never leaves it.
 */
internal class VoiceSession(
    private val scope: CoroutineScope,
    private val face: FriendFaceController,
    private val recognizer: Recognizer,
    private val speaker: Speaker,
    private val route: (String) -> RouteResult,
    private val friend: () -> String,
    private val talk: suspend (text: String, friend: String, context: List<Pair<String, String>>) -> GatewayReply,
    private val onEffect: (LocalEffect) -> Unit = {},
    private val listenMs: Long = LISTEN_MS,
    private val graceMs: Long = GRACE_MS,
    private val moodMs: Long = MOOD_MS,
) {
    var state = VoiceState.IDLE
        private set(value) { field = value; android.util.Log.d("VoiceSession", "state=$value"); onState(value) }

    /** Called with every state change, for the page to show. */
    var onState: (VoiceState) -> Unit = {}

    private val turns = ArrayDeque<Pair<String, String>>()
    private var run = 0
    private var job: Job? = null
    private var latest = ""

    /** A tap on the Friend: start talking when quiet, otherwise stop whatever is going on. */
    fun toggle() { if (state == VoiceState.IDLE) listen() else cancel() }

    /** Skip the microphone and say [text], for the emulator and tests. */
    fun inject(text: String) {
        if (state != VoiceState.IDLE) cancel()
        val mine = ++run
        state = VoiceState.LISTENING
        face.setState(FaceState.LISTENING)
        heard(mine, text)
    }

    /** Say exactly [text] aloud with the mouth moving; no microphone, no gateway. For the adb `say` tool. */
    fun speakAloud(text: String) {
        if (state != VoiceState.IDLE) cancel()
        val clean = text.trim().take(MAX_SAY)
        if (clean.isEmpty()) return
        val mine = ++run
        state = VoiceState.SPEAKING
        face.setState(FaceState.SPEAKING)
        say(mine, clean, "happy")
    }

    /** For the debug receiver: show the listening face for [ms] without a microphone, then rest. */
    internal fun holdListening(ms: Long) {
        if (state != VoiceState.IDLE) cancel()
        val mine = ++run
        state = VoiceState.LISTENING
        face.setState(FaceState.LISTENING)
        job = scope.launch { delay(ms); if (mine == run) rest() }
    }

    /** Stop everything now: tap, screen off, page left. Safe when already idle. */
    fun cancel() {
        run++
        job?.cancel()
        job = null
        recognizer.cancel()
        speaker.stop()
        rest()
    }

    fun listen() {
        if (state != VoiceState.IDLE) return
        val mine = ++run
        latest = ""
        state = VoiceState.LISTENING
        face.setState(FaceState.LISTENING)
        job = scope.launch {
            delay(listenMs)
            if (mine != run) return@launch
            recognizer.stop()
            delay(graceMs)
            // the recognizer never answered: use what was caught, or give up
            if (mine == run) heard(mine, latest)
        }
        try {
            recognizer.start(
                onPartial = { if (mine == run) latest = it },
                onFinal = { text -> if (mine == run) heard(mine, text) },
                onError = { if (mine == run) { if (latest.isNotBlank()) heard(mine, latest) else fail() } },
            )
        } catch (e: RuntimeException) {
            if (mine == run) fail()
        }
    }

    private fun heard(mine: Int, said: String) {
        if (mine != run) return
        job?.cancel()
        val text = said.trim().take(MAX_TEXT)
        if (text.isEmpty()) { fail(); return }
        state = VoiceState.THINKING
        face.setState(FaceState.THINKING)
        job = scope.launch {
            try {
                val routed = route(text)
                if (mine != run) return@launch
                when (routed) {
                    is RouteResult.Local -> {
                        routed.effect?.let { effect -> runCatching { onEffect(effect) } }
                        say(mine, routed.reply, "idle")
                    }
                    RouteResult.Cloud -> {
                        val reply = talk(text, friend(), turns.toList())
                        if (mine != run) return@launch
                        if (!reply.fallback) remember(text, reply.text)
                        say(mine, reply.text, reply.mood)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (mine == run) fail()
            }
        }
    }

    private fun say(mine: Int, reply: String, mood: String) {
        if (mine != run) return
        state = VoiceState.SPEAKING
        try {
            speaker.speak(reply, face) { scope.launch { if (mine == run) after(mine, mood) } }
        } catch (e: RuntimeException) {
            fail()
        }
    }

    /** Speech is over: a happy or surprised face for a moment, then rest. */
    private fun after(mine: Int, mood: String) {
        val feel = when (mood) { "happy" -> FaceState.HAPPY; "surprised" -> FaceState.SURPRISED; else -> null }
        if (feel == null) { rest(); return }
        face.setState(feel)
        job = scope.launch {
            delay(moodMs)
            if (mine == run) rest()
        }
    }

    private fun remember(user: String, assistant: String) {
        turns.addLast("user" to user)
        turns.addLast("assistant" to assistant)
        while (turns.size > MAX_TURNS) turns.removeFirst()
    }

    private fun fail() {
        run++
        job?.cancel()
        job = null
        recognizer.cancel()
        speaker.stop()
        rest()
    }

    private fun rest() {
        face.setState(FaceState.IDLE)
        state = VoiceState.IDLE
    }

    companion object {
        const val LISTEN_MS = 8_000L
        const val GRACE_MS = 1_500L
        const val MOOD_MS = 1_400L
        const val MAX_TURNS = 6
        const val MAX_TEXT = 300
        const val MAX_SAY = 400
    }
}

/** What the Friend home page and the debug tools share. */
internal object VoiceWorld {
    /** The live session while the Friend page exists; null otherwise. */
    @Volatile var session: VoiceSession? = null

    /** A slug for the gateway: lowercase letters and digits only, never a name. */
    fun slug(animal: String): String = animal.lowercase().filter { it in 'a'..'z' || it in '0'..'9' }.ifEmpty { "friend" }.take(32)

    fun enabled(context: Context) = VoiceSettings.enabled(context)

    /** A request from the adb `say` extra: the Friend page speaks [text] once it is the live page. */
    data class SayRequest(val seq: Long, val text: String)

    var sayRequest by androidx.compose.runtime.mutableStateOf(SayRequest(0, ""))
        private set
    private var said = 0L

    fun requestSay(text: String) { sayRequest = SayRequest(sayRequest.seq + 1, text) }

    /** Hands the pending request to the page once, so a recomposition never repeats a line. */
    fun takeSay(): String? {
        val r = sayRequest
        if (r.seq == said) return null
        said = r.seq
        return r.text
    }
}
