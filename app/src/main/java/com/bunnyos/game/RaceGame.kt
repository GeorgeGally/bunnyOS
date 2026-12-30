package com.bunnyos.game

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.random.Random

internal enum class CircuitPhase { HOME, PLAYING, CRASHED }

internal data class TrafficCar(
    val x: Float,
    var distance: Float,
    val theme: Int,
    private val pace: Float,
) {
    fun advance(playerTravel: Float) {
        distance += playerTravel * pace
    }
}

internal object RaceTrack {
    const val METRES_PER_SCREEN = 25f
    const val METRES_PER_POINT = 10f
    const val PLAYER_Y = 0.58f
    const val LEFT = 0.19f
    const val RIGHT = 0.81f
    const val CAR_WIDTH = 0.134f
    const val CAR_LENGTH = 0.208f
    /** How far behind the player a passed car is clear of the bottom edge. */
    const val OUT_OF_SIGHT = 1f - PLAYER_Y + CAR_LENGTH / 2f
    /** Screens a second at the start, gained each second, and the most. */
    const val START_SPEED = 0.68f
    const val SPEED_GAIN = 0.03f
    const val TOP_SPEED = 2.6f
    /** Open road after a pass before the next car, at the start and at the closest, in screens. */
    const val GAP_START = 1.65f
    const val GAP_LEAST = 0.85f
    const val GAP_SHRINK = 0.025f
}

/** One run of the race. Positions and distances are measured in screen widths. */
internal class RaceGame {
    var phase = CircuitPhase.HOME; private set
    var seed = 0L; private set
    var distance = 0f; private set
    var x = 0.5f; private set
    var targetX = x; private set
    var lean = 0f; private set
    var crashTime = 0f; private set
    /** Seconds on the road this run. */
    var time = 0f; private set
    /**
     * The captain: "it should go faster and faster". Speed climbs the whole run, by about twice the start speed after
     * 25 s and on up to [RaceTrack.TOP_SPEED].
     */
    val speed get() = (RaceTrack.START_SPEED + RaceTrack.SPEED_GAIN * time).coerceAtMost(RaceTrack.TOP_SPEED)
    val speedKmh get() = if (phase == CircuitPhase.PLAYING) (speed * RaceTrack.METRES_PER_SCREEN * 3.6f).roundToInt() else 0
    val score get() = (distance * RaceTrack.METRES_PER_SCREEN / RaceTrack.METRES_PER_POINT).toInt()
    var rival: TrafficCar? = null; private set
    /** Debug only: stages a long screenshot run without ending it. */
    var ghost = false

    private var random = Random(seed)
    private var rowIndex = 0

    fun home() {
        phase = CircuitPhase.HOME
        distance = 0f
        rival = null
    }

    fun start(runSeed: Long = System.nanoTime()) {
        ghost = false
        seed = runSeed
        random = Random(runSeed)
        phase = CircuitPhase.PLAYING
        distance = 0f
        x = 0.5f
        targetX = x
        lean = 0f
        crashTime = 0f
        time = 0f
        rowIndex = 0
        rival = spawnRival(0.98f)
    }

    fun steerTo(fraction: Float) {
        if (phase == CircuitPhase.PLAYING) targetX = fraction.coerceIn(RaceTrack.LEFT, RaceTrack.RIGHT)
    }

    fun nudge(direction: Int) = steerTo(targetX + direction * 0.05f)

    /** A sideways lean of the watch, held for [dt] seconds. */
    fun tilt(pull: Float, dt: Float) = steerTo(targetX + tiltSteer(pull, dt))

    fun update(elapsed: Float) {
        val dt = elapsed.coerceIn(0f, 0.05f)
        if (phase == CircuitPhase.CRASHED) {
            crashTime = (crashTime + dt).coerceAtMost(0.6f)
            return
        }
        if (phase != CircuitPhase.PLAYING || dt == 0f) return
        val before = x
        x += (targetX - x) * (1f - exp(-12f * dt))
        lean = ((x - before) / dt).coerceIn(-1f, 1f)
        time += dt
        val travel = speed * dt
        distance += travel
        val car = checkNotNull(rival)
        car.advance(travel)
        if (car.distance < distance - RaceTrack.OUT_OF_SIGHT) {
            // Leave some open road after the pass before the next driver comes into view.
            // and the traffic comes closer together the longer she lasts
            rival = spawnRival(distance + gap() + random.nextFloat() * 0.30f)
            return
        }
        if (ghost) return
        val dx = abs(car.x - x) / (RaceTrack.CAR_WIDTH * 0.86f)
        val dy = abs(car.distance - distance) / (RaceTrack.CAR_LENGTH * 0.86f)
        if (dx < 1f && dy < 1f && dx + dy < 1.64f) phase = CircuitPhase.CRASHED
    }

    /** Open road before the next car: less and less as the run goes on. */
    fun gap() = (RaceTrack.GAP_START - RaceTrack.GAP_SHRINK * time).coerceAtLeast(RaceTrack.GAP_LEAST)

    /** Leaving mid-run (a swipe up or down, or the crown pressed): the run ends where it is, back to the start. */
    fun quit() {
        if (phase != CircuitPhase.HOME) home()
    }

    private fun spawnRival(atDistance: Float): TrafficCar {
        val lane = when (rowIndex++ % 3) {
            0 -> 0.5f
            1 -> 0.33f
            else -> 0.67f
        }
        val x = lane + (random.nextFloat() - 0.5f) * 0.05f
        return TrafficCar(x, atDistance, random.nextInt(3), 0.38f + random.nextFloat() * 0.14f)
    }

    /** Debug only: stages the crashed state without waiting for a collision. */
    fun forceCrash() {
        phase = CircuitPhase.CRASHED
        crashTime = 0f
    }
}
