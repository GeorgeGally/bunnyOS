package com.bunnyos.game

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import com.bunnyos.face.rememberFrames
import com.bunnyos.pages.PageContext
import kotlin.math.hypot
import kotlin.math.sqrt

internal const val MATHS_CHAMPION_TITLE = "Maths Champion"

internal object MoonshotWorld {
    private const val COUNTDOWN_SECONDS = 3
    /** Fastest the bunny runs while answers are queued, in laps per second: a lap takes at least 1/this seconds. */
    private const val CRUISE_SPEED = 0.031f
    /** Top speed of the short sprint after the last answer. */
    private const val FINISH_BOOST_SPEED = 0.042f
    /** After a wrong tap, taps are ignored for this long. */
    const val WRONG_PAUSE_SECONDS = 0.6f
    private const val FINISH_BOOST_SECONDS = 1.65f
    private var finishBoostTime = 0f
    private const val ACCELERATION = 0.17f
    private const val HOP_SECONDS = 0.36f
    const val CELEBRATION_SECONDS = 1.6f
    private var hopElapsed = HOP_SECONDS
    private var waitingHops = 0
    private var playerSpeed = 0f
    var run = MoonshotRun(); private set
    val racing get() = run.phase == RacePhase.RACING
    val currentLap get() = (playerPosition.toInt() + 1).coerceAtMost(run.level.lapCount)

    var introTime = 0f; private set
    val countdownNumber get() = (COUNTDOWN_SECONDS - introTime.toInt()).coerceAtLeast(1)
    var playerPosition = 0f; private set
    var celebrationTime = 0f; private set
    val playerLean get() = 4f * playerSpeed / CRUISE_SPEED
    val playerHop: Float
        get() {
            val t = hopElapsed / HOP_SECONDS
            return 4f * t * (1f - t)
        }
    private var wrongChoice: Int? = null
    private var wrongReaction = 0f
    private var wrongPause = 0f

    fun wrongReactionFor(choice: Int): Float = if (choice == wrongChoice) wrongReaction else 0f
    private var questions: List<MoonshotQuestion> = emptyList()
    private var questionsFor = -1 to 0

    fun question(): MoonshotQuestion? {
        if (run.phase != RacePhase.RACING) return null
        val bank = run.questionIndex / run.level.questionCount
        val seed = run.seed xor (bank * 0x9E3779B9.toInt())
        val key = run.levelIndex to seed
        if (key != questionsFor) {
            questions = run.level.questions(seed)
            questionsFor = key
        }
        return questions[run.questionIndex % run.level.questionCount]
    }

    fun update(dt: Float) {
        if (run.phase == RacePhase.READY) {
            introTime += dt
            if (introTime >= COUNTDOWN_SECONDS) run = run.start()
            return
        }
        wrongPause = (wrongPause - dt).coerceAtLeast(0f)
        if (racing) {
            run = run.tick((dt * 1_000f).toLong())
            if (racing) {
                updatePlayer(dt)
                if (playerPosition >= run.level.lapCount) {
                    run = run.finish()
                    waitingHops += 2
                }
            } else {
                playerSpeed = 0f
            }
        }
        hopElapsed = (hopElapsed + dt).coerceAtMost(HOP_SECONDS)
        if (hopElapsed == HOP_SECONDS && waitingHops > 0) {
            waitingHops--
            hopElapsed = 0f
        }
        if (run.phase == RacePhase.WON) {
            celebrationTime = (celebrationTime + dt).coerceAtMost(CELEBRATION_SECONDS)
        }
        wrongReaction = (wrongReaction - dt * 2.5f).coerceAtLeast(0f)
    }

    private fun updatePlayer(dt: Float) {
        val destination = run.playerLaps
        val remaining = destination - playerPosition
        // Only ease off when nearing the end of the distance earned by correct answers.
        val speedLimit = if (finishBoostTime > 0f) FINISH_BOOST_SPEED else CRUISE_SPEED
        val targetSpeed = minOf(speedLimit, sqrt(2f * ACCELERATION * remaining))
        finishBoostTime = (finishBoostTime - dt).coerceAtLeast(0f)
        val speedChange = ACCELERATION * dt
        val nextSpeed = playerSpeed + (targetSpeed - playerSpeed).coerceIn(-speedChange, speedChange)
        val travelled = (playerSpeed + nextSpeed) * dt / 2f
        playerPosition = (playerPosition + travelled).coerceAtMost(destination)
        playerSpeed = if (playerPosition == destination) 0f else nextSpeed
    }

    /** The splash is showing; the race stays put until it is over. */
    var atSplash by mutableStateOf(true); private set

    /** The splash is over: the countdown begins. */
    fun begin() {
        atSplash = false
        introTime = 0f
    }

    /** Ends the race, under way or not: the next visit opens on the splash. */
    fun close() {
        stage(MoonshotRun(levelIndex = run.levelIndex))
        atSplash = true
    }

    /** Off the page with no race under way: the next visit opens on the splash again. */
    fun leave() {
        if (racing || atSplash) return
        stage(MoonshotRun(levelIndex = run.levelIndex))
        atSplash = true
    }

    fun nextRound() {
        if (run.phase != RacePhase.WON && run.phase != RacePhase.LOST) return
        stage(run.start().copy(phase = RacePhase.READY))
    }

    /** Answers the question with [choice]: [Answer.RIGHT] or [Answer.WRONG], or null when no answer is taken now. */
    fun pick(choice: Int): Answer? {
        if (!racing || wrongPause > 0f) return null
        val q = question() ?: return null
        if (choice !in q.choices.indices) return null
        val before = run
        run = run.pick(run.questionIndex, choice, q)
        if (run.questionIndex > before.questionIndex) {
            wrongChoice = null
            wrongReaction = 0f
            if (hopElapsed == HOP_SECONDS) hopElapsed = 0f else waitingHops++
            if (before.questionIndex >= run.level.questionCount) finishBoostTime = FINISH_BOOST_SECONDS
            return Answer.RIGHT
        }
        wrongChoice = choice
        wrongReaction = 1f
        wrongPause = WRONG_PAUSE_SECONDS
        return Answer.WRONG
    }

    fun debugStage(name: String) {
        atSplash = false
        val base = MoonshotRun(seed = 7, levelIndex = when (name) {
            "fractions" -> 3
            "racing", "won", "lost" -> 1
            else -> 0
        })
        stage(when (name) {
            "racing" -> base.start().copy(questionIndex = base.level.questionCount - 2, elapsedMillis = 12_000)
            "fractions" -> base.start().copy(elapsedMillis = 7_000)
            "won" -> base.start().copy(questionIndex = base.level.questionCount, elapsedMillis = 30_000, phase = RacePhase.WON)
            "lost" -> base.start().let { it.copy(questionIndex = 2, elapsedMillis = it.raceMillis, phase = RacePhase.LOST) }
            else -> base
        })
    }

    private fun stage(next: MoonshotRun) {
        run = next
        introTime = 0f
        playerPosition = next.playerLaps
        playerSpeed = 0f
        finishBoostTime = 0f
        hopElapsed = HOP_SECONDS
        waitingHops = if (next.phase == RacePhase.WON) 2 else 0
        celebrationTime = 0f
        wrongChoice = null
        wrongReaction = 0f
        wrongPause = 0f
    }

    /** Test only: a fresh race on [levelIndex] with the countdown already begun. */
    internal fun debugRace(levelIndex: Int, seed: Int) {
        atSplash = false
        stage(MoonshotRun(seed = seed, levelIndex = levelIndex))
    }
}

@Composable
internal fun MoonshotPage(ctx: PageContext) {
    val context = LocalContext.current
    val look = com.bunnyos.friends.FriendStore.get(context).look
    val scene = remember(context.assets, look) { MoonshotScene(context.assets) { com.bunnyos.friends.friendHeadBitmap(context) } }
    val frame = rememberFrames(ctx.active) { MoonshotWorld.update(it) }
    val controls = moonshotControls()
    val description = moonshotDescription()
    Canvas(
        Modifier.fillMaxSize()
            .semantics {
                contentDescription = description
                customActions = controls.map { control ->
                    CustomAccessibilityAction(control.label) { buzz(context, control.activate()); true }
                }
            }
            .pointerInput(ctx.active) {
                if (!ctx.active) return@pointerInput
                detectTapGestures(onPress = { pos ->
                    val s = minOf(size.width, size.height).toFloat()
                    val x = (pos.x - (size.width - s) / 2f) / s
                    val y = (pos.y - (size.height - s) / 2f) / s
                    val control = moonshotControls().firstOrNull {
                        hypot(x - it.x, y - it.y) <= it.hitRadius
                    }
                    scene.pressed = control?.id
                    try {
                        if (tryAwaitRelease() && control != null) {
                            // Check that the race still has the same controls after a held press.
                            val current = moonshotControls().firstOrNull { it.id == control.id }
                            if (current == control) buzz(context, control.activate())
                        }
                    } finally {
                        scene.pressed = null
                    }
                })
            }
    ) {
        @Suppress("UNUSED_EXPRESSION") frame
        val s = size.minDimension
        drawIntoCanvas { c ->
            val canvas = c.nativeCanvas
            canvas.save()
            canvas.translate((size.width - s) / 2f, (size.height - s) / 2f)
            scene.draw(canvas, s, controls)
            canvas.restore()
        }
    }
}

/** How an answer went, and how it feels on the wrist: one short buzz when right, two long ones when wrong. */
internal enum class Answer(val buzz: LongArray) {
    RIGHT(longArrayOf(0, 45)),
    WRONG(longArrayOf(0, 280, 120, 280)),
}

private fun buzz(context: android.content.Context, answer: Answer?) {
    answer ?: return
    context.getSystemService(android.os.Vibrator::class.java)
        ?.vibrate(android.os.VibrationEffect.createWaveform(answer.buzz, -1))
}

internal data class MoonshotControl(
    val id: Int,
    val x: Float,
    val y: Float,
    val radius: Float,
    val label: String,
    val missed: Boolean = false,
    val question: Int? = null,
) {
    val hitRadius get() = maxOf(radius, if (question == null) 0.105f else 0.085f)

    /** Presses the control; for an answer, says whether it was right or wrong (null if not taken). */
    fun activate(): Answer? = when (id) {
        NEXT -> { MoonshotWorld.nextRound(); null }
        else -> MoonshotWorld.pick(id - ANSWER)
    }

    companion object {
        const val NEXT = 0
        const val ANSWER = 1
    }
}

internal fun moonshotControls(): List<MoonshotControl> {
    val world = MoonshotWorld
    val run = world.run
    return when {
        run.phase == RacePhase.READY -> emptyList()
        run.phase == RacePhase.RACING -> {
            val q = world.question() ?: return emptyList()
            q.choices.mapIndexed { i, answer ->
                MoonshotControl(
                    MoonshotControl.ANSWER + i, 0.5f + (i - 1) * 0.172f, 0.569f, 0.075f, answer,
                    run.missedChoices and (1 shl i) != 0, run.questionIndex
                )
            }
        }
        else -> {
            val action = when {
                run.phase == RacePhase.LOST -> "Try again"
                run.finalLevel -> "Race again"
                else -> "Next round"
            }
            val y = if (run.phase == RacePhase.LOST) AgainButton.CENTER_Y - .05f else 0.62f
            // touched anywhere on the big button, which is half the dial wide
            listOf(MoonshotControl(MoonshotControl.NEXT, 0.5f, y, AgainButton.WIDTH / 2f, action))
        }
    }
}

internal fun moonshotDescription(): String = when {
    MoonshotWorld.run.phase == RacePhase.READY -> "$MATHS_CHAMPION_TITLE. ${MoonshotWorld.run.level.title}. Starting in ${MoonshotWorld.countdownNumber}. You are the cream bunny."
    MoonshotWorld.run.phase == RacePhase.WON -> if (MoonshotWorld.run.finalLevel) "Maths champion!" else "You win!"
    MoonshotWorld.run.phase == RacePhase.LOST -> "Computer wins"
    else -> MoonshotWorld.question()?.let { question ->
        val p = question.prompt
        val prompt = if (p is MoonshotPrompt.Shaded) "${p.shaded} of ${p.total} parts are shaded" else p.equation()
        "Lap ${MoonshotWorld.currentLap} of ${MoonshotWorld.run.level.lapCount}. $prompt. Answers ${question.choices.joinToString(", ")}"
    }.orEmpty()
}

internal fun MoonshotPrompt.equation(): String = when (this) {
    is MoonshotPrompt.Equation -> "$left $sign $right = ?"
    is MoonshotPrompt.FractionOf -> "$numerator/$denominator of $total = ?"
    is MoonshotPrompt.FractionSum -> "$left/$denominator + $right/$denominator = ?"
    is MoonshotPrompt.Shaded -> "What fraction is shaded?"
}
