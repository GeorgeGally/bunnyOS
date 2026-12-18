package com.bunnyos.zoo

import kotlin.math.floor
import kotlin.math.max
import kotlin.random.Random

/**
 * The game rules, carried over from the original Processing sketch (tama_class.pde) by way of web/pet.js.
 * One tick is one "digest" step: about 17 seconds by day, about 4 minutes by night.
 */
enum class Animal(val title: String, val maxAge: Double, val startWeight: Double, val maxWeight: Double) {
    LION("Lion", 22.0, 1.5, 30.0),
    LEOPARD("Leopard", 23.0, 0.5, 90.0),
    RHINO("Rhino", 45.0, 50.0, 2200.0),
    ELEPHANT("Elephant", 70.0, 100.0, 6000.0),
    BUFFALO("Buffalo", 18.0, 20.0, 880.0),
}

enum class Act { FEED, PLAY, LOVE, MEDICINE }

enum class Seen { EAT, PLAY, LOVE, MEDICINE, SCOOP, GRUMPY, ANGRY, FULL, POO, WAKE, SLEEP, HAPPY, DEAD }

const val DAY_TICK = 200.0 / 12 // seconds
const val NIGHT_TICK = 3000.0 / 12
private const val POO_TIME = 1100.0

/** How many messes can lie around at once, each in its own spot. */
const val SPOTS = 4

/** [count] messes filling the spots from the first. */
fun firstSpots(count: Int) = (1 shl count.coerceIn(0, SPOTS)) - 1

private const val AGE_RATE = 0.0013
private const val CAL_PER_TICK = 0.002

fun isNight(hour: Int) = hour >= 22 || hour < 8

data class Pet(
    val kind: Animal,
    var alive: Boolean = true,
    var sleeping: Boolean = false,
    var health: Double = 30.0,
    var healthRate: Double = 2.0,
    var happy: Double = 50.0,
    // The sketch started at 150, which made the very first meal "too full".
    var calories: Double = 70.0,
    /** Which spots have a mess in them, one bit each. */
    var mess: Int = 0,
    var pooWait: Double = 0.0,
    var sleep: Double = 0.0,
    var piggy: Int = 0,
    var age: Double = 0.1,
    var weight: Double = kind.startWeight,
) {
    /** How many messes are lying around. */
    val poo: Int get() = mess.countOneBits()

    fun messAt(spot: Int) = mess shr spot and 1 == 1

    private fun settle() {
        happy = happy.coerceIn(0.0, 100.0)
        health = health.coerceIn(0.0, 100.0)
        healthRate = healthRate.coerceIn(-100.0, 50.0)
        calories = calories.coerceIn(0.0, 160.0)
    }

    private fun checkHappiness() {
        val h = floor(happy).toInt()
        when {
            happy < 0 -> healthRate -= 4
            h in 11..19 -> healthRate -= 3
            h in 21..29 -> healthRate -= 2
            h in 31..39 -> healthRate -= 0.5
            h in 71..79 -> healthRate += 0.05
            h > 80 -> healthRate += 0.06
        }
    }

    private fun makeHappy(amount: Double, rate: Double) {
        pooWait += 20
        happy += amount
        healthRate += rate
        health += 1
        checkHappiness()
        settle()
    }

    private fun angry(amount: Double, rate: Double, out: MutableList<Seen>) {
        happy -= amount
        healthRate -= rate
        checkHappiness()
        settle()
        out += Seen.ANGRY
    }

    private fun grumpy(rng: Random, out: MutableList<Seen>) {
        if (rng.nextInt(40) == 20) return angry(rng.nextDouble() * 40, rng.nextDouble() * 25, out)
        happy -= rng.nextDouble() * 30
        healthRate -= rng.nextDouble() * 30
        checkHappiness()
        settle()
        out += Seen.GRUMPY
    }

    private fun disturb() {
        sleeping = false
        sleep = 0.0
    }

    private fun gluttony(out: MutableList<Seen>) {
        if (calories > 100) {
            healthRate -= 25
            calories = 100.0
            out += Seen.FULL
        }
    }

    /** A player action. Returns what the animal should be seen doing. */
    fun act(what: Act, rng: Random = Random.Default): List<Seen> {
        val out = mutableListOf<Seen>()
        if (!alive) return listOf(Seen.DEAD)
        when (what) {
            Act.FEED -> if (sleeping || poo > 2) {
                healthRate -= 3
                health -= 3
                if (sleeping) disturb()
                grumpy(rng, out)
            } else {
                piggy += 1
                if (piggy >= 3) {
                    health -= 5
                    out += Seen.FULL
                }
                if (piggy >= 5) piggy = 0
                makeHappy(3.0, 8.0)
                out += Seen.EAT
                weight += 0.3
                sleep += 7
                calories += 5
                pooWait += rng.nextInt(300) + 150
                gluttony(out)
            }
            Act.PLAY -> if (sleeping) {
                disturb()
                sleep = -20.0
                grumpy(rng, out)
            } else if (calories < 30 || rng.nextInt(12) == 6) {
                grumpy(rng, out)
            } else {
                calories -= 4
                out += Seen.PLAY
                makeHappy(15.0, 2.0)
                pooWait += 40
            }
            Act.LOVE -> {
                out += Seen.LOVE
                health += 1
                makeHappy(5.0, 10.0)
            }
            Act.MEDICINE -> {
                out += Seen.MEDICINE
                grumpy(rng, out)
                healthRate += 25
                health += 10
                happy -= 10
            }
        }
        settle()
        return out
    }

    /** Picks up the one mess at [spot], leaving the others where they lie. */
    fun scoop(spot: Int, rng: Random = Random.Default): List<Seen> {
        val out = mutableListOf<Seen>()
        if (!alive || !messAt(spot)) return out
        mess = mess and (1 shl spot).inv()
        out += Seen.SCOOP
        makeHappy(2.0, 0.02)
        // a whole clean-up carries the one chance of a grump, however many taps it takes
        if (poo == 0 && rng.nextInt(25) == 15) grumpy(rng, out)
        return out
    }

    /** One digest step. */
    fun tick(night: Boolean, rng: Random = Random.Default): List<Seen> {
        val out = mutableListOf<Seen>()
        if (!alive) return listOf(Seen.DEAD)
        val sleepTime = if (night) 5.0 else 260.0
        val sleepLength = if (night) 500.0 else 15.0

        pooWait += 1
        if (pooWait > POO_TIME && !sleeping) {
            makeHappy(1.0, 4.0)
            // into the first empty spot
            mess = mess or (mess + 1) and firstSpots(SPOTS)
            pooWait = 0.0
            out += Seen.POO
        }
        if (poo == 2 && pooWait > POO_TIME / 2) grumpy(rng, out)
        else if (poo == 3) {
            healthRate -= 2
            grumpy(rng, out)
        } else if (poo > 3) angry(10.0, 10.0, out)

        sleep += 0.2
        if (sleeping) {
            if (sleep >= sleepTime + sleepLength) {
                health += 4
                disturb()
                pooWait += rng.nextInt(50)
                if (rng.nextInt(40) == 10) grumpy(rng, out)
                else {
                    makeHappy(2.0, 2.0)
                    out += Seen.WAKE
                }
            }
        } else if (sleep > sleepTime) {
            sleeping = true
            makeHappy(0.2, 0.002)
            out += Seen.SLEEP
        }

        calories -= CAL_PER_TICK
        if (calories < 10) {
            healthRate -= 8
            grumpy(rng, out)
        } else if (calories < 15) angry(20.0, 5.0, out)
        else if (calories < 20) {
            healthRate -= 3
            grumpy(rng, out)
        } else if (calories < 30) {
            healthRate -= 1
            grumpy(rng, out)
        }

        pooWait += 0.5
        health += healthRate / 1000
        age += if (age > kind.maxAge * 0.8) 0.00007 else AGE_RATE
        weight = max(weight, kind.startWeight + age / kind.maxAge * (kind.maxWeight - kind.startWeight))
        settle()

        if (health <= 0 || calories <= 0) {
            alive = false
            sleeping = false
            out += Seen.DEAD
        } else if (health < 25 && !sleeping) out += Seen.GRUMPY
        return out
    }
}

/** Runs the ticks missed while the app was closed, capped so a long absence is survivable. */
fun Pet.catchUp(from: Long, to: Long, hourAt: (Long) -> Int, rng: Random = Random.Default, capHours: Int = 12) {
    var t = max(from, to - capHours * 3_600_000L)
    while (alive) {
        val night = isNight(hourAt(t))
        val step = ((if (night) NIGHT_TICK else DAY_TICK) * 1000).toLong()
        if (t + step > to) break
        t += step
        tick(night, rng)
    }
}
