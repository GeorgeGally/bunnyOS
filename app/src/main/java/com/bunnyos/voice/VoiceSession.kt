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
    /** Does what [LocalEffect] asks, at once; a returned line is said instead of the usual reply (when it could not be done). */
    private val onEffect: (LocalEffect) -> String? = { null },
    /** Takes the child to the page the effect opens. Runs when the Friend has finished saying the reply. */
    private val onArrive: (LocalEffect) -> Unit = {},
    private val listenMs: Long = LISTEN_MS,
    private val graceMs: Long = GRACE_MS,
    /** After a release, how long to wait for the recogniser's own result before using the partial one. */
    private val releaseGraceMs: Long = graceMs,
    /** After a release with no words at all yet, how long to wait before believing nothing was said. */
    private val releaseMaxMs: Long = releaseGraceMs,
    /** How long the microphone stays open after the finger lifts, for the last word. */
    private val tailMs: Long = TAIL_MS,
    private val moodMs: Long = MOOD_MS,
    /** A cloud answer slower than this gets one short spoken "hmm, let me think" ([filler]); 0 turns it off. */
    private val fillerMs: Long = FILLER_MS,
    private val filler: () -> String? = { null },
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    /** The longest one hold may listen for, a safety so a stuck finger never leaves the microphone open. */
    private val holdMaxMs: Long = HOLD_MAX_MS,
    /** Called the moment a hold starts, so the network can be made ready while the child is still talking. */
    private val prepareNetwork: () -> Unit = {},
    /** Debug builds only: log how long each stage took. Always false in release. */
    private val logTimings: Boolean = false,
) {
    var state = VoiceState.IDLE
        private set(value) { field = value; android.util.Log.d("VoiceSession", "state=$value"); onState(value) }

    /** Called with every state change, for the page to show. */
    var onState: (VoiceState) -> Unit = {}

    /** When the words were heard (end of speech) and how long each stage took, logged as `timing ...` for the e2e script. */
    private var heardAt = 0L
    private var fillerPlaying = false
    private var afterFiller: (() -> Unit)? = null
    private var firstAudioFor = ""

    init {
        speaker.onFirstAudio { onAudio() }
    }

    private fun onAudio() {
        val what = firstAudioFor
        if (what.isEmpty() || heardAt == 0L) return
        firstAudioFor = ""
        timing("release_to_first_audio_ms=${clock() - releasedAt} end_of_speech_to_first_audio_ms=${clock() - heardAt} kind=$what")
    }

    /** A debug-only timing line, `timing ...`, for the e2e script; nothing in release. */
    private fun timing(line: String) { if (logTimings) android.util.Log.d("VoiceSession", "timing $line") }

    /** A network stage reached at [atMs] on the [clock]'s scale, logged relative to the release. */
    fun mark(stage: String, atMs: Long) = timing("release_to_${stage}_ms=${atMs - releasedAt}")

    private var releasedAt = 0L

    private val turns = ArrayDeque<Pair<String, String>>()
    private var run = 0
    private var job: Job? = null
    private var latest = ""

    private var holding = false
    private var pressedAt = 0L
    /** The recogniser is open for a press that is not yet known to be a hold. */
    private var armed = false
    /** How often the recogniser was opened again during this hold. */
    private var reopened = 0
    /** How long the last hold lasted, or -1 when the phrase did not come from a hold. */
    private var heldMs = -1L

    /** Gets the recogniser ready ahead of a hold; harmless to repeat. */
    fun warm() { if (state == VoiceState.IDLE && !armed) runCatching { recognizer.warm() } }

    /** Lets the prepared recogniser go when the Friend is no longer on screen. */
    fun cool() { runCatching { recognizer.cool() } }

    /** A tap on the Friend: start talking when quiet, otherwise stop whatever is going on. Kept for the tools; the page uses [press] and [release]. */
    fun toggle() { if (state == VoiceState.IDLE) listen() else cancel() }

    /**
     * The finger is down and may become a hold: open the recogniser now, showing nothing, so it already hears when the hold
     * is recognised. [disarm] throws it away when the finger turns out to be a tap or a swipe.
     */
    fun arm() {
        if (state != VoiceState.IDLE || armed) return
        armed = true
        runCatching { prepareNetwork() }
        openRecognizer(++run)
    }

    /** It was not a hold after all: close the microphone without a trace. */
    fun disarm() {
        if (!armed) return
        armed = false
        run++
        recognizer.cancel()
        warm()
    }

    /** The child holds the Friend: stop whatever she is doing and listen at once until [release] (or [holdMaxMs]). Nothing is ever said first. */
    fun press() {
        // a second touch-down of the same press must not restart the phrase
        if (holding && state == VoiceState.LISTENING) return
        val fresh = state == VoiceState.IDLE
        if (!fresh) cancel()
        holding = true
        reopened = 0
        pressedAt = clock()
        android.util.Log.d("VoiceSession", "press fresh=$fresh armed=$armed")
        if (armed) {
            armed = false
            showListening(run, holdMaxMs)
        } else {
            runCatching { prepareNetwork() }
            startListening(holdMaxMs)
        }
    }

    /**
     * The child lets go: think at once, keep hearing for [tailMs] so the last word is whole, then wait for the words. However
     * short the hold was, what it caught is sent. On a watch the speech engine may still be loading, so its answer can take
     * seconds: partial words are used after [releaseGraceMs], silence is only believed after [releaseMaxMs].
     */
    fun release() {
        if (!holding) return
        holding = false
        if (state != VoiceState.LISTENING) return
        val mine = run
        job?.cancel()
        releasedAt = clock()
        heldMs = releasedAt - pressedAt
        // thinking shows the moment the finger lifts, not when the words come back
        state = VoiceState.THINKING
        face.setState(FaceState.THINKING)
        android.util.Log.d("VoiceSession", "release after ${heldMs}ms held")
        job = scope.launch {
            delay(tailMs)
            if (mine != run) return@launch
            recognizer.stop()
            delay(releaseGraceMs)
            if (mine == run && latest.isBlank()) delay(releaseMaxMs - releaseGraceMs)
            // the recognizer never answered: use what was caught, or give up
            if (mine == run) heard(mine, latest)
        }
    }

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

    fun listen(maxMs: Long = listenMs) {
        if (state != VoiceState.IDLE) return
        startListening(maxMs)
    }

    private fun startListening(maxMs: Long) {
        val mine = ++run
        showListening(mine, maxMs)
        openRecognizer(mine)
    }

    /** The listening face and the time limit for phrase [mine]. */
    private fun showListening(mine: Int, maxMs: Long) {
        state = VoiceState.LISTENING
        face.setState(FaceState.LISTENING)
        job = scope.launch {
            delay(maxMs)
            if (mine != run) return@launch
            holding = false
            recognizer.stop()
            delay(graceMs)
            // the recognizer never answered: use what was caught, or give up
            if (mine == run) heard(mine, latest)
        }
    }

    private fun openRecognizer(mine: Int) {
        latest = ""
        try {
            recognizer.start(
                onPartial = { if (mine == run) latest = it },
                onFinal = { text -> if (mine == run) { if (armed) armed = false else heard(mine, text) } },
                onError = { why -> if (mine == run) lost(mine, why) },
            )
        } catch (e: RuntimeException) {
            if (mine == run) lost(mine, "unavailable")
        }
    }

    /** The recogniser ended phrase [mine] without a result. */
    private fun lost(mine: Int, why: String) {
        android.util.Log.w("VoiceSession", "recogniser ended: $why")
        val trouble = troubleFor(why)
        when {
            // only getting ready: the hold, if it comes, starts afresh and reports for itself
            armed -> armed = false
            latest.isNotBlank() -> heard(mine, latest)
            trouble != null -> fail(trouble)
            // the finger is still down, so she is still listening: open it again rather than give up on the child
            holding && state == VoiceState.LISTENING && reopened < MAX_REOPEN -> { reopened++; openRecognizer(mine) }
            why == NOTHING_HEARD -> nothing()
            else -> fail(EARS_STUCK)
        }
    }

    /** The hold is over and caught no words: a slip gets the silent hint, a real try is told so. */
    private fun nothing() = fail(if (heldMs in 0 until SLIP_MS) null else DID_NOT_HEAR)

    private fun heard(mine: Int, said: String) {
        if (mine != run) return
        job?.cancel()
        val text = said.trim().take(MAX_TEXT)
        if (text.isEmpty()) { nothing(); return }
        if (state != VoiceState.THINKING) state = VoiceState.THINKING
        face.setState(FaceState.THINKING)
        heardAt = clock()
        if (releasedAt == 0L || heardAt < releasedAt) releasedAt = heardAt
        timing("release_to_heard_ms=${heardAt - releasedAt}")
        fillerPlaying = false
        afterFiller = null
        job = scope.launch {
            try {
                val routed = route(text)
                if (mine != run) return@launch
                when (routed) {
                    is RouteResult.Local -> {
                        val effect = routed.effect
                        if (effect === LocalEffect.StopSpeaking) { cancel(); return@launch }
                        val instead = effect?.let { runCatching { onEffect(it) }.getOrNull() }
                        say(mine, instead ?: routed.reply, "idle", if (instead == null) effect else null, kind = "local")
                    }
                    RouteResult.Cloud -> {
                        val cue = if (fillerMs > 0) launch { delay(fillerMs); if (mine == run) startFiller(mine) } else null
                        val reply = try { talk(text, friend(), turns.toList()) } finally { cue?.cancel() }
                        if (mine != run) return@launch
                        if (reply.fallback) VoiceWorld.troubled(reply.text) else remember(text, reply.text)
                        timing("release_to_answer_ms=${clock() - releasedAt} end_of_speech_to_answer_ms=${clock() - heardAt}")
                        // the answer came while the filler was still being said: let it finish, then answer
                        if (fillerPlaying) {
                            speaker.preload(reply.text)
                            afterFiller = { say(mine, reply.text, reply.mood, kind = "cloud") }
                        }
                        else say(mine, reply.text, reply.mood, kind = "cloud")
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("VoiceSession", "answer failed: ${e.javaClass.simpleName}")
                if (mine == run) fail(LOST_WORDS)
            }
        }
    }

    /** Once per turn, when the cloud is slow: a short authored "hmm, let me think" so the child is never left in silence. */
    private fun startFiller(mine: Int) {
        if (mine != run || state != VoiceState.THINKING || fillerPlaying) return
        val line = filler() ?: return
        fillerPlaying = true
        firstAudioFor = "filler"
        try {
            speaker.speak(line, face) {
                scope.launch {
                    if (mine != run) return@launch
                    fillerPlaying = false
                    val next = afterFiller
                    afterFiller = null
                    if (next != null) next() else face.setState(FaceState.THINKING)
                }
            }
        } catch (e: RuntimeException) {
            fillerPlaying = false
            firstAudioFor = ""
        }
    }

    private fun say(mine: Int, reply: String, mood: String, arrive: LocalEffect? = null, kind: String = "") {
        if (mine != run) return
        state = VoiceState.SPEAKING
        firstAudioFor = kind
        try {
            speaker.speak(reply, face) { scope.launch { if (mine == run) after(mine, mood, arrive) } }
        } catch (e: RuntimeException) {
            fail()
        }
    }

    /** Speech is over: go where the effect says, a happy or surprised face for a moment, then rest. */
    private fun after(mine: Int, mood: String, arrive: LocalEffect? = null) {
        arrive?.let { runCatching { onArrive(it) } }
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

    /** Back to rest, ready for the next hold. With [trouble] she says what went wrong, aloud and on screen, instead of the "Hold and talk" shake. */
    private fun fail(trouble: String? = null) {
        if (trouble == null) VoiceWorld.noticeNothing()
        run++
        job?.cancel()
        job = null
        recognizer.cancel()
        speaker.stop()
        rest()
        if (trouble != null) {
            android.util.Log.w("VoiceSession", "trouble: $trouble")
            VoiceWorld.troubled(trouble)
            speakAloud(trouble)
        }
    }

    private fun rest() {
        holding = false
        armed = false
        heldMs = -1L
        VoiceWorld.micLevel = 0f
        face.setState(FaceState.IDLE)
        state = VoiceState.IDLE
    }

    companion object {
        const val LISTEN_MS = 8_000L
        const val HOLD_MAX_MS = 15_000L
        /** A hold that caught nothing and lasted less than this was a slip: the hint shows how, nothing is said. */
        const val SLIP_MS = 300L
        const val TAIL_MS = 400L
        const val RELEASE_GRACE_MS = 1_500L
        /** The Pixel Watch 2 loads its speech engine anew for each phrase, about two seconds, before it answers. */
        const val RELEASE_MAX_MS = 6_000L
        const val MAX_REOPEN = 5
        const val GRACE_MS = 1_500L
        const val MOOD_MS = 1_400L
        const val FILLER_MS = 1_200L
        const val MAX_TURNS = 6
        const val MAX_TEXT = 300
        const val MAX_SAY = 400
        const val CANNOT_HEAR = "I can't hear on this watch. Ask a grown-up to turn on speech."
        const val NO_MIC = "Microphone is off. Allow it in watch Settings."
        const val NOTHING_HEARD = "nothing heard"
        const val DID_NOT_HEAR = "I didn't hear you. Try again!"
        const val EARS_STUCK = "My ears got stuck. Try again!"
        const val LOST_WORDS = "I lost my words. Try again!"

        /** The recognizer's error words that mean listening cannot work here at all, rather than a quiet child. */
        internal fun troubleFor(why: String): String? = when (why) {
            "unavailable", "microphone unavailable" -> CANNOT_HEAR
            "no microphone permission" -> NO_MIC
            else -> null
        }
    }
}

/** What the Friend home page and the debug tools share. */
internal object VoiceWorld {
    /** The live session while the Friend page exists; null otherwise. */
    @Volatile var session: VoiceSession? = null

    /** Debug receiver only: the sentence a hold "hears" on a device with no recognizer. Always null in release. */
    @Volatile var heardInstead: String? = null

    /** The microphone loudness in 0..1 while she listens, for the ring on the page. Zero otherwise. */
    var micLevel by androidx.compose.runtime.mutableFloatStateOf(0f)

    /** Counts the holds that caught nothing, so the page can shake once and say "Hold and talk". */
    var nothingHeard by androidx.compose.runtime.mutableIntStateOf(0)
        private set

    fun noticeNothing() { nothingHeard++ }

    /** Why talking cannot work right now, for the page to show in plain words; [Trouble.seq] counts each time. */
    data class Trouble(val seq: Int, val line: String)

    var trouble by androidx.compose.runtime.mutableStateOf(Trouble(0, ""))
        private set

    fun troubled(line: String) { trouble = Trouble(trouble.seq + 1, line) }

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
