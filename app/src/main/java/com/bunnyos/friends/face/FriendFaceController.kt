package com.bunnyos.friends.face

import com.bunnyos.friends.Ch
import com.bunnyos.friends.FriendBrain
import com.bunnyos.friends.Mood
import com.bunnyos.friends.Part
import com.bunnyos.friends.Rig
import com.bunnyos.friends.ToyMesh
import com.bunnyos.voice.MouthPose
import com.bunnyos.voice.SpeechEnvelope
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/** What the friend's face is doing. Angles are radians, distances model units. */
internal enum class FaceState(
    val mouth: Viseme = Viseme.REST,
    eyeTall: Float = 1f, eyeWide: Float = 1f, gazeX: Float = 0f, gazeY: Float = 0f, arc: Float = 0f,
    roll: Float = 0f, pitch: Float = 0f, yaw: Float = 0f, lean: Float = 0f, ears: Float = 0f,
) {
    IDLE,
    /** Taller eyes, ears up, head cocked, leaning in. */
    LISTENING(eyeTall = 1.38f, eyeWide = 1.08f, roll = .1f, pitch = .03f, lean = -.12f, ears = .14f),
    /** A small "o", eyes up and to the side. */
    THINKING(Viseme.U, gazeX = .032f, gazeY = -.036f, roll = -.07f, pitch = .07f, yaw = .1f),
    SPEAKING(eyeTall = 1.04f, lean = -.02f),
    HAPPY(Viseme.SMILE, arc = 1f, roll = .05f, pitch = .05f, ears = .06f),
    SURPRISED(Viseme.O, eyeTall = 1.32f, eyeWide = 1.12f, pitch = .06f, lean = .06f, ears = .16f),
    /** Heavy lids, head down, ears low: cannot talk right now. */
    SLEEPY(eyeTall = .42f, roll = -.05f, pitch = .1f, lean = .04f, ears = -.1f);

    val pose = floatArrayOf(eyeTall, eyeWide, gazeX, gazeY, arc, roll, pitch, yaw, lean, ears)

    companion object {
        const val EYE_TALL = 0
        const val EYE_WIDE = 1
        const val GAZE_X = 2
        const val GAZE_Y = 3
        const val ARC = 4
        const val ROLL = 5
        const val PITCH = 6
        const val YAW = 7
        const val LEAN = 8
        const val EARS = 9
        const val COUNT = 10
    }
}

/** Eases a mouth towards its target, never faster than a full opening in [FULL_MS]. */
internal class MouthSmoother {
    val now = Viseme.REST.shape.copyOf()
    var moving = false
        private set

    fun step(target: FloatArray, dtMs: Float) {
        val ease = 1f - exp(-dtMs / TAU_MS)
        moving = false
        for (c in now.indices) {
            val limit = Mouth.range[c] * dtMs / FULL_MS
            val left = target[c] - now[c]
            // land exactly, so the resting face is the sculpted one
            if (abs(left) <= Mouth.range[c] * .004f) { now[c] = target[c]; continue }
            now[c] += (left * ease).coerceIn(-limit, limit)
            moving = true
        }
    }

    fun rest() { Viseme.REST.shape.copyInto(now); moving = false }

    companion object {
        const val TAU_MS = 18f
        const val FULL_MS = 60f
    }
}

/**
 * Everything a friend's face does, on top of the idle life in [brain] (blinks, breathing, looking
 * around, loose ears and tail). One thread drives it: [update] once a frame, then [apply] writes
 * the bones and [shape] the mesh. Neither allocates, and nothing here knows about Android.
 *
 * Speaking needs a clock tied to the real player. The mouth closes by itself when the sound ends,
 * and rests while the sound is paused or starved.
 */
internal class FriendFaceController(val brain: FriendBrain = FriendBrain()) {
    var state = FaceState.IDLE
        private set
    val speaking get() = timeline != null || level != null

    private var timeline: VisemeTimeline? = null
    private var level: SpeechLevel? = null
    private var rate = 0
    private var clock = NOT_STARTED
    private var heard = -1L
    private var stalled = 0f

    private val pose = FaceState.IDLE.pose.copyOf()
    private val target = FloatArray(Mouth.COUNT)
    private val smoother = MouthSmoother()
    private var posing = false
    private var voice = 0f
    private var energy = 0f
    private var time = 0f
    private var thinkFor = 0f
    /** How far into the thinking pose, 0..1: eases in over ~150 ms and back out when thinking ends. */
    private var thinkAmount = 0f
    private val loop = ThinkingLoop()

    /** The mouth as it is drawn now, in [Mouth] channels. */
    val mouth: FloatArray get() = smoother.now

    /** How often the page needs to draw. */
    val mood: Mood
        get() = when {
            speaking || posing || smoother.moving || voice > .01f -> Mood.BUSY
            state != FaceState.IDLE && brain.mood == Mood.ASLEEP -> Mood.IDLE
            else -> brain.mood
        }

    /** Any state but SPEAKING ends the speech in progress. */
    fun setState(next: FaceState) {
        if (next != FaceState.SPEAKING) silence()
        if (next == FaceState.THINKING && state != FaceState.THINKING) thinkFor = 0f
        state = next
        brain.engaged = next != FaceState.IDLE
    }

    /** Follow a viseme timeline. Calling again mid-speech swaps the timeline without a jump. */
    fun speak(timeline: VisemeTimeline, clock: PlaybackClock) = begin(timeline, null, 0, clock)

    /** Follow a clip's loudness when it has no timeline. */
    fun speak(envelope: SpeechEnvelope, rate: Int, clock: PlaybackClock) = speak(SpeechLevel(envelope::at), rate, clock)

    /** Follow any loudness source; it lasts until [stopSpeaking]. */
    fun speak(level: SpeechLevel, rate: Int, clock: PlaybackClock) = begin(null, level, rate, clock)

    private fun begin(timeline: VisemeTimeline?, level: SpeechLevel?, rate: Int, clock: PlaybackClock) {
        setState(FaceState.SPEAKING)
        this.timeline = timeline
        this.level = level
        this.rate = rate
        this.clock = clock
        heard = -1L
        stalled = 0f
    }

    fun stopSpeaking() {
        silence()
        if (state == FaceState.SPEAKING) setState(FaceState.IDLE)
    }

    private fun silence() { timeline = null; level = null; clock = NOT_STARTED }

    /** The page is leaving or the watch is going ambient: stop at once, mouth closed, nothing moving. */
    fun settle() {
        setState(FaceState.IDLE)
        state.pose.copyInto(pose)
        smoother.rest()
        voice = 0f
        energy = 0f
        posing = false
        brain.settle()
    }

    fun update(dtMs: Float) {
        val ms = dtMs.coerceIn(0f, 100f)
        brain.update(ms / 1000f)
        time += ms / 1000f
        val thinking = state == FaceState.THINKING
        thinkAmount += ((if (thinking) 1f else 0f) - thinkAmount) * (1f - exp(-ms / THINK_MS))
        if (!thinking && thinkAmount < .01f) thinkAmount = 0f
        // the motion keeps its clock while it eases out, so leaving is as smooth as arriving
        thinkFor = if (thinking || thinkAmount > 0f) thinkFor + ms / 1000f else 0f

        aimMouth(ms)
        smoother.step(target, ms)

        val ease = 1f - exp(-ms / POSE_MS)
        posing = false
        val goal = goal().pose
        if (thinkAmount > 0f) posing = true
        for (c in pose.indices) {
            val left = goal[c] - pose[c]
            if (abs(left) < 1e-3f) pose[c] = goal[c] else { pose[c] += left * ease; posing = true }
        }
        val talking = speaking && stalled < STALL_MS
        voice += ((if (talking) 1f else 0f) - voice) * ease
        if (!talking && voice < .01f) voice = 0f
        energy += (min(1f, mouth[Mouth.OPEN] / Viseme.A.shape[Mouth.OPEN]) - energy) * (1f - exp(-ms / 150f))
    }

    /** Walking along makes the resting face smile; a voice conversation keeps its own. */
    private fun goal() = if (state == FaceState.IDLE && brain.walkAmount > .4f) FaceState.HAPPY else state

    private fun aimMouth(ms: Float) {
        goal().mouth.shape.copyInto(target)
        if (!speaking) return
        val at = clock.positionMs()
        if (at != heard) { heard = at; stalled = 0f } else stalled += ms
        val script = timeline
        if (script != null && (at >= script.durationMs || at >= script.durationMs - END_SLACK_MS && stalled >= STALL_MS)) {
            stopSpeaking()
            return
        }
        // not started, paused or starved: there is no sound, so there is no speech
        if (at < 0 || stalled >= STALL_MS) return
        if (script != null) script.sample(at, target)
        else level?.let { loud(it.at((at + VisemeTimeline.LEAD_MS) * rate / 1000, true)) }
    }

    /** Loudness alone: part the lips, then drop the jaw, rounding towards O when asked. */
    private fun loud(sound: MouthPose) {
        val openness = sound.openness
        val part = min(1f, openness / PARTED)
        val drop = ((openness - PARTED) / (1f - PARTED)).coerceIn(0f, 1f)
        val round = sound.roundness.coerceIn(0f, 1f)
        for (c in target.indices) {
            val small = Viseme.I.shape[c] + (Viseme.U.shape[c] - Viseme.I.shape[c]) * round
            val large = Viseme.A.shape[c] + (Viseme.O.shape[c] - Viseme.A.shape[c]) * round
            val rest = Viseme.REST.shape[c]
            target[c] = if (openness < PARTED) rest + (small - rest) * part else small + (large - small) * drop
        }
    }

    /** Write the whole pose: the brain's, then the face's on top. */
    fun apply(rig: Rig) {
        brain.apply(rig)
        val arc = pose[FaceState.ARC]
        // curved eyes are already shut, so a blink must not flatten them
        val lids = brain.eyeOpen + (1f - brain.eyeOpen) * arc
        for (eye in Part.EYE_L..Part.EYE_R) {
            rig[eye, Ch.SY] = lids * (pose[FaceState.EYE_TALL] + (1f - pose[FaceState.EYE_TALL]) * arc)
            rig[eye, Ch.SX] = pose[FaceState.EYE_WIDE] + brain.eyeWide
            rig[eye, Ch.TX] = pose[FaceState.GAZE_X] + brain.eyeGazeX
            rig[eye, Ch.TY] = pose[FaceState.GAZE_Y] + brain.eyeGazeY
        }
        // small and slow while talking, with a dip of the head on loud syllables
        val sway = voice * sin(time * 1.7f)
        val turn = voice * sin(time * 1.1f + 1f)
        val think = loop.at(if (thinkAmount > 0f) thinkFor else 0f)
        val w = thinkAmount
        for (eye in Part.EYE_L..Part.EYE_R) {
            rig[eye, Ch.TX] += think.gazeX * w
            rig[eye, Ch.TY] += think.gazeY * w
            rig[eye, Ch.SY] *= 1f - think.blink * w
        }
        rig[Part.HEAD, Ch.RZ] += pose[FaceState.ROLL] + .03f * sway + think.roll * w
        rig[Part.HEAD, Ch.RX] += pose[FaceState.PITCH] - .05f * energy * voice + think.pitch * w
        rig[Part.HEAD, Ch.RY] += pose[FaceState.YAW] + .05f * turn + think.yaw * w
        rig[Part.HEAD, Ch.TY] += think.bob * w
        rig[Part.BODY, Ch.RX] += pose[FaceState.LEAN]
        rig[Part.EAR_L, Ch.RZ] += pose[FaceState.EARS] + think.earL * w
        rig[Part.EAR_R, Ch.RZ] -= pose[FaceState.EARS] + think.earR * w
        if (w > 0f) {
            // the arm that is free: the fox holds a wand in its left, the sprout waves its right
            val right = rig.armSwingR >= rig.armSwingL
            val arm = if (right) Part.ARM_R else Part.ARM_L
            // blended, not added: a wave or a shake in progress gives way to the pose instead of stacking on it
            val side = if (right) 1f else -1f
            fun hold(channel: Int, goal: Float) { rig[arm, channel] += (goal - rig[arm, channel]) * w }
            hold(Ch.RX, think.armX)
            hold(Ch.RZ, think.armZ * side)
            hold(Ch.TY, think.armLift)
            hold(Ch.TZ, think.armOut)
        }
        rig.solve()
    }

    /** Shape the mouth and eyes of [toy]. Safe off the main thread while no [update] is running. */
    fun shape(toy: ToyMesh) { toy.face?.pose(mouth, pose[FaceState.ARC]) }

    companion object {
        /** A clock that has not moved for this long has no sound behind it. */
        const val STALL_MS = 180f
        /** Players often stop reporting just short of the end. */
        const val END_SLACK_MS = 250L
        private const val POSE_MS = 110f
        private const val THINK_MS = 50f
        private const val PARTED = .3f
        private val NOT_STARTED = PlaybackClock { -1L }
    }
}
