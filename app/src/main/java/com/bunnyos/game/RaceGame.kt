package com.bunnyos.game

import kotlin.math.abs
import kotlin.math.exp
import kotlin.random.Random

internal enum class CircuitPhase { HOME, PLAYING, CRASHED }

internal data class TrafficCar(val x: Float, val distance: Float, val theme: Int)

internal object RaceTrack {
    const val PLAYER_Y = 0.70f
    const val LEFT = 0.17f
    const val RIGHT = 0.83f
    const val CAR_WIDTH = 0.108f
    const val CAR_LENGTH = 0.208f
}

/** One run of the race. Positions and distance are screen-widths; traffic is fixed on the course. */
internal class RaceGame {
    var phase = CircuitPhase.HOME; private set
    var seed = 0L; private set
    var distance = 0f; private set
    var x = 0.5f; private set
    var targetX = x; private set
    var lean = 0f; private set
    var crashTime = 0f; private set
    val speed get() = 0.34f + 0.50f * (1f - exp(-distance / 14f))
    val score get() = (distance * 60f).toInt()
    val traffic: List<TrafficCar> get() = cars
    /** Debug only: stages a long screenshot run without ending it. */
    var ghost = false

    private val cars = ArrayList<TrafficCar>()
    private var random = Random(seed)
    private var gapOnLeft = false
    private var nextRow = 0f

    fun home() {
        phase = CircuitPhase.HOME
        cars.clear()
    }

    fun start(runSeed: Long = System.nanoTime()) {
        seed = runSeed
        random = Random(runSeed)
        phase = CircuitPhase.PLAYING
        distance = 0f
        x = 0.5f
        targetX = x
        lean = 0f
        crashTime = 0f
        nextRow = 0.98f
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
        distance += speed * dt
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
        while (nextRow < distance + 1.05f) {
            val gapLeft = gapOnLeft
            val blockX = if (gapLeft) 0.74f + (random.nextFloat() - 0.5f) * 0.04f else 0.26f + (random.nextFloat() - 0.5f) * 0.04f
            cars += TrafficCar(0.5f + (random.nextFloat() - 0.5f) * 0.03f, nextRow, random.nextInt(3))
            cars += TrafficCar(blockX, nextRow, random.nextInt(3))
            gapOnLeft = !gapOnLeft
            nextRow += 1.05f + random.nextFloat() * 0.28f
        }
    }

    /** Debug only: stages the crashed state without waiting for a collision. */
    fun forceCrash() {
        phase = CircuitPhase.CRASHED
        crashTime = 0f
    }
}
