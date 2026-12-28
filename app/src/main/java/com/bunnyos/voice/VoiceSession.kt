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
 * The last [MAX_TURNS] lines are remembered, in memory only ([conversation]), and sent with the next cloud question:
 * the cloud's turns, and the watch's own answers about the time and date, the weather, places and songs
 * ([RouteResult.Local.remember]), so "and tomorrow?" after the weather makes sense. Nothing else the watch answers leaves it.
 */
internal class VoiceSession(
    private val scope: CoroutineScope,
    private val face: FriendFaceController,
    private val recognizer: Recognizer,
    private val speaker: Speaker,
    private val route: suspend (String) -> RouteResult,
    private val friend: () -> String,
    private val talk: suspend (text: String, friend: String, context: List<Pair<String, String>>) -> GatewayReply,
    /** Does what [LocalEffect] asks and returns when it is done; a returned line is said instead of the usual reply (when it could not be done). */
    private val onEffect: suspend (LocalEffect) -> String? = { null },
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
    /** At most this long after the finger lifts, while the child is still talking or the microphone opened late. */
    private val tailMaxMs: Long = tailMs,
    private val moodMs: Long = MOOD_MS,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    /** The longest one hold may listen for, a safety so a stuck finger never leaves the microphone open. */
    private val holdMaxMs: Long = HOLD_MAX_MS,
    /** Called the moment a hold starts, so the network can be made ready while the child is still talking. */
    private val prepareNetwork: () -> Unit = {},
    /** Debug builds only: log how long each stage took. Always false in release. */
    private val logTimings: Boolean = false,
    /** The last few lines said; the page passes one that outlives it. */
    private val conversation: Conversation = Conversation(),
    /** True while she listens, thinks or speaks, false at rest: music keeps quiet in between. */
    private val onBusy: (Boolean) -> Unit = {},
    /** Finds the music the gateway understood the child to ask for, see [GatewayReply.play]. */
    private val song: suspend (String) -> RouteResult.Local = { RouteResult.Local(SongRequests.NOT_FOUND, null) },
    /** Finds the place the gateway understood the child to ask about, see [GatewayReply.place]. */
    private val place: suspend (String) -> RouteResult.Local = { RouteResult.Local(PlaceQuestions.UNKNOWN, null) },
    /** True for partial words that clearly miss their end ("set alarm for"), so the recogniser gets longer to finish them. */
    private val halfSaid: (String) -> Boolean = { false },
) {
    var state = VoiceState.IDLE
        private set(value) { field = value; android.util.Log.d("VoiceSession", "state=$value"); onBusy(value != VoiceState.IDLE); onState(value) }

    /** Called with every state change, for the page to show. */
    var onState: (VoiceState) -> Unit = {}

    /** When the words were heard (end of speech) and how long each stage took, logged as `timing ...` for the e2e script. */
    private var heardAt = 0L
    private var firstAudioFor = ""
    /** The next piece of a long reply, fetched as soon as the one before it is heard. */
    private var nextPiece: String? = null

    /** When the microphone opened for this phrase, or -1; whether a voice was heard at all, and whether it is still going. */
    private var openedAt = -1L
    private var voiceHeard = false
    private var voiceGoing = false

    init {
        speaker.onFirstAudio { onAudio() }
        recognizer.onEar(::onEar)
    }

    private fun onEar(ear: Ear) {
        when (ear) {
            Ear.OPEN -> {
                if (openedAt < 0) { openedAt = clock(); if (pressedAt > 0) android.util.Log.d("VoiceSession", "mic open +${openedAt - pressedAt}ms after press") }
                if (state == VoiceState.LISTENING) VoiceWorld.micOpen = true
            }
            Ear.VOICE -> { voiceHeard = true; voiceGoing = true }
            Ear.PAUSE -> voiceGoing = false
        }
    }

    private fun onAudio() {
        nextPiece?.let { nextPiece = null; speaker.preload(it) }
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

    private var run = 0
    private var job: Job? = null
    private var latest = ""

    private var holding = false
    private var pressedAt = 0L
    /** How often the recogniser was opened again during this hold. */
    private var reopened = 0
    /** How long the last hold lasted, or -1 when the phrase did not come from a hold. */
    private var heldMs = -1L

    /** Gets the recogniser ready ahead of a hold; harmless to repeat. */
    fun warm() { if (state == VoiceState.IDLE) runCatching { recognizer.warm() } }

    /** Lets the prepared recogniser go when the Friend is no longer on screen. */
    fun cool() { runCatching { recognizer.cool() } }

    /** A tap on the Friend: start talking when quiet, otherwise stop whatever is going on. Kept for the tools; the page uses [press] and [release]. */
    fun toggle() { if (state == VoiceState.IDLE) listen() else cancel() }

    /** The child holds the Friend: stop whatever she is doing and listen at once until [release] (or [holdMaxMs]). Nothing is ever said first. */
    fun press() {
        // a second touch-down of the same press must not restart the phrase
        if (holding && state == VoiceState.LISTENING) return
        val fresh = state == VoiceState.IDLE
        if (!fresh) cancel()
        holding = true
        reopened = 0
        pressedAt = clock()
        android.util.Log.d("VoiceSession", "press fresh=$fresh")
        runCatching { prepareNetwork() }
        startListening(holdMaxMs)
        sayHi(run)
    }

    /**
     * A quick "Hi!" in her own voice the moment the hold starts: she is listening, while the watch takes its second to
     * open the microphone, in the watch's own voice when her clip is not on the watch yet, so there is never a wait on a network. It is
     * usually over before the microphone opens; when it is not, its "hi" is taken off the front of what was heard.
     */
    private fun sayHi(mine: Int) {
        val kept = speaker.readyMs(HI)
        // not on the watch yet (a new Friend, or no network when her lines were fetched): the watch's own voice says it
        // now, and hers is fetched for the next time
        val own = kept <= 0 || kept > HI_MAX_MS
        val ms = if (own) HI_HERE_MS else kept
        android.util.Log.d("VoiceSession", "hi ${if (own) "in the watch's voice (kept=${kept}ms)" else "kept ${kept}ms"}")
        if (own) speaker.preload(HI)
        hiPlaying = true
        // the watch's own microphone, when bunnyOS holds it, hears silence while she says it
        hushed = recognizer.hush(ms + ECHO_MS)
        hiUntil = clock() + ms + ECHO_MS
        val done: () -> Unit = { scope.launch { hiPlaying = false; if (mine == run && state == VoiceState.LISTENING) face.setState(FaceState.LISTENING) } }
        try {
            if (own) speaker.speakHere(HI, face, done) else speaker.speak(HI, face, done)
        } catch (e: RuntimeException) { hiPlaying = false; hiUntil = 0L }
    }

    /** Her hello is still being said; until [hiUntil] on the [clock] it may still be heard by the microphone. */
    private var hiPlaying = false
    private var hiUntil = 0L
    /** The microphone heard silence for her hello, so nothing of it can be in the words. */
    private var hushed = false

    /**
     * The child lets go: think at once, keep hearing for [tailMs] so the last word is whole (longer, up to
     * [tailMaxMs], while a voice is still going or the microphone has only just opened), then wait for the words. However
     * short the hold was, what it caught is sent. On a watch the speech engine may still be loading, so its answer can take
     * seconds: partial words are used after [releaseGraceMs], silence and a sentence that is only [halfSaid] are believed after [releaseMaxMs].
     */
    fun release() {
        if (!holding) return
        holding = false
        if (state != VoiceState.LISTENING) return
        val mine = run
        job?.cancel()
        releasedAt = clock()
        heldMs = releasedAt - pressedAt
        VoiceWorld.micOpen = false
        if (hiPlaying) { hiPlaying = false; speaker.stop() }
        // thinking shows the moment the finger lifts, not when the words come back
        state = VoiceState.THINKING
        face.setState(FaceState.THINKING)
        android.util.Log.d("VoiceSession", "release after ${heldMs}ms held")
        job = scope.launch {
            delay(tailMs)
            val since = clock()
            // by the clock, not by counting steps: on the watch 1.8 s of steps took over 3 s
            while (mine == run && clock() - since < tailMaxMs - tailMs && stillTalking()) delay(TAIL_STEP_MS)
            if (mine != run) return@launch
            recognizer.stop()
            delay(releaseGraceMs)
            if (mine == run && (latest.isBlank() || halfSaid(latest))) delay(releaseMaxMs - releaseGraceMs)
            // the recognizer never answered: use what was caught, or give up
            if (mine == run) heard(mine, latest)
        }
    }

    /** The child is in the middle of a word, or the microphone opened so late that it has had no fair chance to hear one. */
    private fun stillTalking() = voiceGoing || !voiceHeard && (openedAt < 0 || clock() - openedAt < FAIR_MS)

    /**
     * Says hello to the child with the watch's own voice, so [line] is never sent anywhere. Only from quiet; a
     * press cuts it off and listens. [onSaid] runs when it was said to the end. Never part of the conversation.
     */
    fun greet(line: String, onSaid: () -> Unit) {
        if (state != VoiceState.IDLE) return
        val mine = ++run
        state = VoiceState.SPEAKING
        face.setState(FaceState.SPEAKING)
        try {
            speaker.speakHere(line, face) { scope.launch { if (mine == run) { onSaid(); after(mine, "happy") } } }
        } catch (e: RuntimeException) {
            fail()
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
        VoiceWorld.micOpen = true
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
        openedAt = -1L
        hiUntil = 0L
        hushed = false
        voiceHeard = false
        voiceGoing = false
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
        voiceGoing = false
        try {
            recognizer.start(
                onPartial = { if (mine == run) latest = it },
                onFinal = { text -> if (mine == run) heard(mine, text) },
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
            latest.isNotBlank() -> heard(mine, latest)
            trouble != null -> fail(trouble)
            !holding && neverListened() -> early()
            // the finger is still down, so she is still listening: open it again rather than give up on the child
            holding && state == VoiceState.LISTENING && reopened < MAX_REOPEN -> { reopened++; openRecognizer(mine) }
            why == NOTHING_HEARD -> nothing()
            else -> fail(conversation.stuckLine())
        }
    }

    /**
     * The hold is over and caught no words. A slip gets the silent hint. "I didn't hear you" is only for real silence: when a
     * voice was heard and the watch could not make words of it, she asks to hear it again instead.
     */
    private fun nothing() = if (neverListened()) early() else fail(when {
        voiceHeard -> if (conversation.muddled++ == 0) SAY_AGAIN else COME_CLOSER
        heldMs in 0 until SLIP_MS -> null
        else -> DID_NOT_HEAR
    })

    /** The finger lifted before the microphone was open: whatever the child said went nowhere, and it is not theirs to say again. */
    private fun neverListened() = openedAt < 0 || heldMs >= 0 && openedAt >= releasedAt

    /** Nothing aloud and no blame: the page shows to wait for the ring next time. */
    private fun early() {
        VoiceWorld.noticeNothing(early = true)
        fail(notice = false)
    }

    private fun heard(mine: Int, said: String) {
        if (mine != run) return
        job?.cancel()
        // the microphone opened while she was still saying hello, so it may have caught it
        val overheard = !hushed && hiUntil > 0 && openedAt in 0..hiUntil
        val text = (if (overheard) withoutHi(said) else said).trim().take(MAX_TEXT)
        if (text.isEmpty()) { nothing(); return }
        conversation.muddled = 0
        if (state != VoiceState.THINKING) state = VoiceState.THINKING
        face.setState(FaceState.THINKING)
        heardAt = clock()
        if (releasedAt == 0L || heardAt < releasedAt) releasedAt = heardAt
        timing("release_to_heard_ms=${heardAt - releasedAt}")
        job = scope.launch {
            try {
                val routed = route(text)
                if (mine != run) return@launch
                when (routed) {
                    is RouteResult.Local -> act(mine, routed, asked = text.takeIf { routed.remember })
                    RouteResult.Cloud -> {
                        val reply = talk(text, friend(), conversation.heard(text))
                        if (mine != run) return@launch
                        val found = reply.play?.let { song(it) } ?: reply.place?.let { place(it) }
                        if (found != null) {
                            // the question is in the chat already; what the watch said for it goes in too, so "another one" makes sense
                            if (mine == run) act(mine, found, answered = true)
                            return@launch
                        }
                        if (reply.fallback) VoiceWorld.troubled(reply.text) else conversation.answered(reply.text)
                        timing("release_to_answer_ms=${clock() - releasedAt} end_of_speech_to_answer_ms=${clock() - heardAt}")
                        say(mine, reply.text, reply.mood, kind = "cloud")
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

    /**
     * Does what the watch understood, then says so, or says why not. The line said goes into the chat after the child's
     * [asked] words, or after the question already there when it [answered] one sent to the cloud.
     */
    private suspend fun act(mine: Int, routed: RouteResult.Local, asked: String? = null, answered: Boolean = false) {
        val effect = routed.effect
        if (effect === LocalEffect.StopSpeaking) { cancel(); return }
        val instead = effect?.let {
            try { onEffect(it) } catch (e: CancellationException) { throw e } catch (e: Exception) { if (it is LocalEffect.PlaySong) throw e else null }
        }
        val line = instead ?: routed.reply
        if (line.isNotBlank() && (asked != null || answered)) {
            asked?.let { conversation.heard(it) }
            conversation.answered(line)
        }
        say(mine, line, "idle", if (instead == null) effect else null, kind = "local", whole = routed.whole)
    }

    /** Says [reply], a long one piece by piece with the next piece fetched while one is heard. */
    private fun say(mine: Int, reply: String, mood: String, arrive: LocalEffect? = null, kind: String = "", whole: Boolean = false) {
        if (mine != run) return
        state = VoiceState.SPEAKING
        firstAudioFor = kind
        sayPieces(mine, SpokenText.pieces(reply), mood, arrive, whole)
    }

    private fun sayPieces(mine: Int, pieces: List<String>, mood: String, arrive: LocalEffect?, whole: Boolean) {
        val rest = pieces.drop(1)
        nextPiece = rest.firstOrNull()
        try {
            val onDone: () -> Unit = {
                scope.launch {
                    if (mine != run) return@launch
                    if (rest.isEmpty()) after(mine, mood, arrive) else sayPieces(mine, rest, mood, arrive, whole)
                }
            }
            if (whole) speaker.speakWhole(pieces.first(), face, onDone) else speaker.speak(pieces.first(), face, onDone)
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

    /** Back to rest, ready for the next hold. With [trouble] she says what went wrong, aloud and on screen, instead of the "Hold and talk" shake. */
    private fun fail(trouble: String? = null, notice: Boolean = true) {
        if (trouble == null && notice) VoiceWorld.noticeNothing()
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
        heldMs = -1L
        nextPiece = null
        VoiceWorld.micOpen = false
        VoiceWorld.micLevel = 0f
        face.setState(FaceState.IDLE)
        state = VoiceState.IDLE
    }

    companion object {
        const val LISTEN_MS = 8_000L
        const val HOLD_MAX_MS = 15_000L
        /** A hold that caught nothing and lasted less than this was a slip: the hint shows how, nothing is said. */
        const val SLIP_MS = 300L
        /** Her hello at the start of a hold: short, so it is over before most children start talking. */
        const val HI = "Hi!"
        /** A kept clip longer than this is not a short hello; the watch's own voice says it instead. */
        const val HI_MAX_MS = 1_600L
        /** About how long the watch's own voice takes to say [HI]. */
        const val HI_HERE_MS = 700L
        /** How long the room still rings with her voice after the clip ends. */
        const val ECHO_MS = 150L

        private val hiFront = Regex("^\\s*(hi|hey|hiya)\\b[\\s,.!?]*", RegexOption.IGNORE_CASE)

        /** [said] without a "hi" at its very front, which would be her own hello caught by the microphone. */
        internal fun withoutHi(said: String): String = said.replaceFirst(hiFront, "")
        const val TAIL_MS = 400L
        const val TAIL_MAX_MS = 1_800L
        private const val TAIL_STEP_MS = 50L
        /** An open microphone that heard no voice for this long has had its chance. */
        const val FAIR_MS = 1_200L
        const val RELEASE_GRACE_MS = 1_500L
        /** The Pixel Watch 2 loads its speech engine anew for each phrase, about two seconds, before it answers. */
        const val RELEASE_MAX_MS = 6_000L
        const val MAX_REOPEN = 5
        const val GRACE_MS = 1_500L
        const val MOOD_MS = 1_400L
        const val MAX_TURNS = 6
        const val MAX_TEXT = 300
        const val MAX_SAY = 400
        const val CANNOT_HEAR = "I can't hear on this watch. Ask a grown-up to turn on speech."
        const val NO_MIC = "Microphone is off. Ask a grown-up."
        const val NOTHING_HEARD = "nothing heard"
        const val DID_NOT_HEAR = "I didn't hear you. Try again!"
        const val SAY_AGAIN = "Can you say that again?"
        /** Said instead when it happens again straight away: asking the same thing the same way does not help. */
        const val COME_CLOSER = "Hold me close and say it again."
        const val LANGUAGE_MISSING = "language missing"
        const val NO_WORDS = "I can't understand talking on this watch yet. Ask a grown-up."
        /** Listening broke and nobody knows why. Said in turn, so it is never the same line twice running. */
        val EARS_STUCK = listOf(
            "My ears got stuck. Try again!",
            "Oops, my ears went fuzzy. Once more?",
            "My ears fell asleep! Say it again?",
            "Silly me, I missed that. Try again!",
            "My ears need a wiggle. Ask me again!",
        )
        const val LOST_WORDS = "I lost my words. Try again!"

        /** The recognizer's error words that mean listening cannot work here at all, rather than a quiet child. */
        internal fun troubleFor(why: String): String? = when (why) {
            "unavailable", "microphone unavailable" -> CANNOT_HEAR
            "no microphone permission" -> NO_MIC
            LANGUAGE_MISSING -> NO_WORDS
            else -> null
        }
    }
}

/** What the Friend home page and the debug tools share. */
internal object VoiceWorld {
    /** The live session while the Friend page exists; null otherwise. */
    @Volatile var session: VoiceSession? = null

    /** The chat going on, kept while the page comes and goes with the screen. */
    val conversation = Conversation(clock = { android.os.SystemClock.elapsedRealtime() })

    /** Debug receiver only: the sentence a hold "hears" on a device with no recognizer. Always null in release. */
    @Volatile var heardInstead: String? = null

    /** The microphone loudness in 0..1 while she listens, for the ring on the page. Zero otherwise. */
    var micLevel by androidx.compose.runtime.mutableFloatStateOf(0f)

    /** True from the moment the microphone really is open until the finger lifts: the time to talk. */
    var micOpen by androidx.compose.runtime.mutableStateOf(false)

    /** Counts the holds that caught nothing, so the page can shake once and say "Hold and talk". */
    var nothingHeard by androidx.compose.runtime.mutableIntStateOf(0)
        private set
    /** The last of them ended before the microphone opened: the page says to wait for the ring instead. */
    var tooEarly = false
        private set

    fun noticeNothing(early: Boolean = false) { tooEarly = early; nothingHeard++ }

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
