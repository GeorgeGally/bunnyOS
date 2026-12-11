package com.bunnyos.game

import kotlin.math.abs
import kotlin.math.exp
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
    const val PLAYER_Y = 0.70f
    const val LEFT = 0.19f
    const val RIGHT = 0.81f
    const val CAR_WIDTH = 0.134f
    const val CAR_LENGTH = 0.208f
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
    val speed get() = 0.36f + 0.50f * (1f - exp(-distance / 18f))
    val score get() = (distance * 60f).toInt()
    val traffic: List<TrafficCar> get() = cars
    /** Debug only: stages a long screenshot run without ending it. */
    var ghost = false

    private val cars = ArrayList<TrafficCar>()
    private var random = Random(seed)
    private var gapOnLeft = false
    private var distanceToNextPair = 0f
    private var rowIndex = 0

    fun home() {
        phase = CircuitPhase.HOME
        cars.clear()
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
        distanceToNextPair = 1.10f
        rowIndex = 0
        gapOnLeft = random.nextBoolean()
        cars.clear()
        fillRoad()
    }

    fun steerTo(fraction: Float) {
        if (phase == CircuitPhase.PLAYING) targetX = fraction.coerceIn(RaceTrack.LEFT, RaceTrack.RIGHT)
    }

    fun nudge(direction: Int) = steerTo(targetX + direction * 0.05f)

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
        val travel = speed * dt
        distance += travel
        cars.removeAll { it.distance < distance - 0.40f }
        fillRoad()
        if (ghost) return
        for (car in cars) {
            val dx = abs(car.x - x) / (RaceTrack.CAR_WIDTH * 0.86f)
            val dy = abs(car.distance - distance) / (RaceTrack.CAR_LENGTH * 0.86f)
            if (dx < 1f && dy < 1f && dx + dy < 1.64f) {
                phase = CircuitPhase.CRASHED
                return
            }
        }
    }

    private fun fillRoad() {
        while (distanceToNextPair < distance + 1.45f) {
            // one rival a row, moving between the middle and the two edges
            val lane = when (rowIndex % 3) { 0 -> 0.5f; 1 -> 0.33f; else -> 0.67f }
            rowIndex++
            cars += TrafficCar(lane + (random.nextFloat() - 0.5f) * 0.05f, distanceToNextPair, random.nextInt(3), 0f)
            distanceToNextPair += 1.20f + random.nextFloat() * 0.30f
        }
    }

    /** Debug only: stages the crashed state without waiting for a collision. */
    fun forceCrash() {
        phase = CircuitPhase.CRASHED
        crashTime = 0f
    }
}
