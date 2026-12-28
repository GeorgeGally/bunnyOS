package com.bunnyos.zoo

import kotlin.math.max
import kotlin.math.min

/** The five animals in the Zoo. */
enum class Animal(val title: String) {
    LION("Lion"),
    LEOPARD("Leopard"),
    RHINO("Rhino"),
    ELEPHANT("Elephant"),
    BUFFALO("Buffalo"),
}

/** What an animal needs, each from 0 (wants it now) to 1 (all done). */
enum class Need(val word: String) { FOOD("Food"), CLEAN("Clean"), PLAY("Play"), REST("Sleep") }

/** The care a child can give. */
enum class Act { FEED, WASH, PLAY, SLEEP, CUDDLE }

/** What the animal is seen doing for a moment after something happens. */
enum class Seen { EAT, WASH, PLAY, LOVE, SCOOP, SLEEP, WAKE, POO, GROW, FULL, SLEEPY }

/** How big it has grown with days of care. It never grows back down. */
enum class Stage(val word: String, val from: Int, val size: Float) {
    BABY("Baby", 0, 0.74f),
    LITTLE("Little", 2, 0.84f),
    BIG("Big", 5, 0.93f),
    GROWN("Grown", 9, 1f),
    ;

    val next: Stage? get() = entries.getOrNull(ordinal + 1)

    companion object {
        fun of(days: Int) = entries.last { days >= it.from }
    }
}

/** How many messes can lie around at once, each in its own spot. */
const val SPOTS = 2

/** [count] messes filling the spots from the first. */
fun firstSpots(count: Int) = (1 shl count.coerceIn(0, SPOTS)) - 1

/** How much each need falls in an hour awake, and asleep (rest fills up instead). */
private val AWAKE = mapOf(Need.FOOD to 1 / 9.0, Need.CLEAN to 1 / 14.0, Need.PLAY to 1 / 7.0, Need.REST to 1 / 15.0)
private val ASLEEP = mapOf(Need.FOOD to 1 / 24.0, Need.CLEAN to 1 / 40.0, Need.PLAY to 0.0, Need.REST to -1 / 4.0)

/** Hours awake before the next mess, and how much a meal brings it closer. */
const val MESS_HOURS = 3.0
private const val MEAL_MESS = 0.75

/** Below this a need shows over the animal's head. */
const val WANTS = 0.35

/** A child who wakes an animal at night is not overruled for this long. */
private const val WOKEN_MS = 30 * 60_000L

/** Different kinds of care in one day that make it a day of care. */
const val CARE_KINDS = 3

fun isNight(hour: Int) = hour >= 20 || hour < 7

/** The day number of [time] where the watch is. */
fun dayOf(time: Long): Long = java.util.Calendar.getInstance().run {
    timeInMillis = time
    // days since a fixed local midnight, so a day changes at midnight on the watch
    (get(java.util.Calendar.YEAR) * 400L + get(java.util.Calendar.DAY_OF_YEAR))
}

/**
 * One animal. Its needs change with real time, awake or asleep, while the Zoo is open or not.
 * Nothing bad happens when they run low: the animal shows what it wants, droops a little, and cheers up with care.
 */
data class Pet(
    val kind: Animal,
    var food: Double = 0.7,
    var clean: Double = 0.8,
    var play: Double = 0.6,
    var rest: Double = 0.8,
    var sleeping: Boolean = false,
    /** Which spots have a mess in them, one bit each. */
    var mess: Int = 0,
    var messWait: Double = 0.0,
    /** Days with enough care in them; growth follows them. */
    var careDays: Int = 0,
    /** The day [cared] is for, and the kinds of care given on it, one bit per [Act]. */
    var day: Long = 0,
    var cared: Int = 0,
    var wokeAt: Long = 0,
) {
    val poo: Int get() = mess.countOneBits()

    fun messAt(spot: Int) = mess shr spot and 1 == 1

    val stage: Stage get() = Stage.of(careDays)

    fun level(need: Need) = when (need) {
        Need.FOOD -> food
        Need.CLEAN -> clean
        Need.PLAY -> play
        Need.REST -> rest
    }

    private fun set(need: Need, value: Double) {
        val v = value.coerceIn(0.0, 1.0)
        when (need) {
            Need.FOOD -> food = v
            Need.CLEAN -> clean = v
            Need.PLAY -> play = v
            Need.REST -> rest = v
        }
    }

    /** The need it most wants seen to, if any is low. A sleeping animal wants nothing. */
    val wants: Need? get() = if (sleeping) null else Need.entries.filter { level(it) < WANTS }.minByOrNull(::level)

    /** Everything is well looked after. */
    val content: Boolean get() = Need.entries.all { level(it) >= 0.7 }

    /** Very low on something: it droops until looked after. */
    val low: Boolean get() = !sleeping && Need.entries.any { level(it) < 0.15 }

    /** Time passing: [hours] of it, ending at [now]. */
    fun live(hours: Double, night: Boolean, now: Long): List<Seen> {
        val out = mutableListOf<Seen>()
        val rates = if (sleeping) ASLEEP else AWAKE
        for (need in Need.entries) set(need, level(need) - rates.getValue(need) * hours)
        if (!sleeping) {
            messWait += hours
            if (messWait >= MESS_HOURS) {
                messWait = 0.0
                if (poo < SPOTS) {
                    // into the first empty spot
                    mess = mess or (mess + 1) and firstSpots(SPOTS)
                    clean = max(0.0, clean - 0.2)
                    out += Seen.POO
                }
            }
        }
        when {
            sleeping && rest >= 1.0 && !night -> { sleeping = false; out += Seen.WAKE }
            !sleeping && night && now - wokeAt > WOKEN_MS -> { sleeping = true; out += Seen.SLEEP }
            !sleeping && rest <= 0.02 -> { sleeping = true; out += Seen.SLEEP }
        }
        return out
    }

    /** Care from a child at [now]. Returns what the animal should be seen doing. */
    fun act(what: Act, now: Long): List<Seen> {
        val out = mutableListOf<Seen>()
        // anything but a cuddle wakes a sleeping animal, gently, and is done as well
        if (sleeping && what != Act.CUDDLE) {
            sleeping = false
            wokeAt = now
            if (what == Act.SLEEP) return out.apply { add(Seen.WAKE); cared(Act.SLEEP, now, this) }
        }
        when (what) {
            Act.FEED -> if (food >= 0.95) return listOf(Seen.FULL) else {
                food = min(1.0, food + 0.35)
                messWait += MEAL_MESS
                out += Seen.EAT
            }
            Act.WASH -> {
                clean = 1.0
                mess = 0
                out += Seen.WASH
            }
            Act.PLAY -> if (rest < 0.15) return listOf(Seen.SLEEPY) else {
                play = min(1.0, play + 0.35)
                rest = max(0.0, rest - 0.04)
                food = max(0.0, food - 0.03)
                out += Seen.PLAY
            }
            Act.SLEEP -> {
                sleeping = true
                out += Seen.SLEEP
            }
            Act.CUDDLE -> {
                play = min(1.0, play + 0.08)
                out += Seen.LOVE
            }
        }
        cared(what, now, out)
        return out
    }

    /** Picks up the one mess at [spot], leaving the others where they lie. */
    fun scoop(spot: Int, now: Long): List<Seen> {
        if (!messAt(spot)) return emptyList()
        mess = mess and (1 shl spot).inv()
        clean = min(1.0, clean + 0.2)
        return mutableListOf(Seen.SCOOP).also { cared(Act.WASH, now, it) }
    }

    /** Counts the kind of care toward today, and the day toward growing. */
    private fun cared(what: Act, now: Long, out: MutableList<Seen>) {
        val today = dayOf(now)
        if (today != day) {
            day = today
            cared = 0
        }
        val before = cared.countOneBits()
        cared = cared or (1 shl what.ordinal)
        if (before < CARE_KINDS && cared.countOneBits() >= CARE_KINDS) {
            val was = stage
            careDays++
            if (stage != was) out += Seen.GROW
        }
    }
}

/** Lives through the time between [from] and [to], night and day as they fell. */
fun Pet.catchUp(from: Long, to: Long, hourAt: (Long) -> Int) {
    // past two weeks every need has long since run as low as it goes
    var t = max(from, to - 14 * 24 * 3_600_000L)
    while (t < to) {
        val step = min(STEP_MS, to - t)
        t += step
        live(step / 3_600_000.0, isNight(hourAt(t)), t)
    }
}

private const val STEP_MS = 10 * 60_000L
