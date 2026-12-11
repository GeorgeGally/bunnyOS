package com.bunnyos.game

import kotlin.math.abs

enum class Phase { HOME, READY, PLAYING, PAUSED, DONE }

enum class Kind(val points: Int) { SEED(1), STAR(3), CLOUD(0) }

enum class Fate { FALLING, CAUGHT, BONKED, MISSED }

/** One falling thing. `t` counts seconds since its fate was decided; y is a fraction of the screen. */
class Item(val id: Int, val kind: Kind, val lane: Int, var y: Float, var fate: Fate = Fate.FALLING, var t: Float = 0f)

/** What the scene reacts to: a catch, a bump, the count-in ticking, the round starting or ending. */
sealed class GameEvent {
    data class Caught(val kind: Kind, val lane: Int) : GameEvent()
    data class Bonked(val lane: Int) : GameEvent()
    data class Missed(val kind: Kind, val lane: Int) : GameEvent()
    data class Count(val n: Int) : GameEvent()
    data object Go : GameEvent()
    data object Finished : GameEvent()
    data class LaneMoved(val lane: Int) : GameEvent()
}

/** The numbers that define the round. Positions are fractions of the screen edge. */
object Tuning {
    const val ROUND_SECONDS = 45f
    const val READY_SECONDS = 3f
    const val LANES = 3
    const val LANE_W = 0.24f
    const val SPAWN_Y = 0.20f
    const val CATCH_Y = 0.545f
    const val GROUND_Y = 0.80f
    /** How far from the basket's centre (screen fraction) an item still lands in it. */
    const val HIT = 0.15f
    const val FOCUS_COMMIT = 0.4f
    const val WOBBLE_SECONDS = 0.7f

    fun laneX(lane: Int) = 0.5f + (lane - 1) * LANE_W

    /** Which lane a tap at screen fraction x belongs to; the outer lanes reach to the screen edge. */
    fun laneAt(x: Float) = when {
        x < 0.5f - LANE_W / 2f -> 0
        x > 0.5f + LANE_W / 2f -> 2
        else -> 1
    }

    /** Seconds an item takes from spawn to the basket: calm, and a touch quicker as the round goes on. */
    fun fallSeconds(elapsed: Float) = 2.3f - 0.5f * (elapsed / ROUND_SECONDS).coerceIn(0f, 1f)
}

/**
 * The Star Garden round, free of any Android type so it can be tested and saved.
 *
 * The item order is a pure function of [seed] and the spawn index, so a saved round is a few
 * numbers plus the items currently in the air.
 */
class StarGardenGame(var seed: Long = System.nanoTime()) {
    var phase = Phase.HOME; private set
    var elapsed = 0f; private set
    var readyLeft = Tuning.READY_SECONDS; private set
    var points = 0; private set
    var stars = 0; private set
    val items = ArrayList<Item>()
    val events = ArrayList<GameEvent>()

    /** The lane the basket is heading for, the lane the crown points at, and the basket itself. */
    var lane = 1; private set
    var focus = 1; private set
    private var focusAge = -1f
    var basketX = Tuning.laneX(1); private set
    private var basketV = 0f
    var wobble = 0f; private set

    private var spawnIndex = 0
    private var nextSpawnAt = 1.0f
    private var lastLane = 1
    private var lastKind = Kind.SEED
    private var nextId = 1
    private var lastCount = 4

    val roundLeft get() = (Tuning.ROUND_SECONDS - elapsed).coerceAtLeast(0f)
    val focusPending get() = focusAge >= 0f && focus != lane

    // ------------------------------------------------------------------ controls

    fun startReady(newSeed: Long = System.nanoTime()) {
        seed = newSeed
        elapsed = 0f; readyLeft = Tuning.READY_SECONDS; points = 0; stars = 0
        items.clear(); events.clear()
        spawnIndex = 0; nextSpawnAt = 1.0f; lastLane = 1; lastKind = Kind.SEED; nextId = 1; lastCount = 4
        lane = 1; focus = 1; focusAge = -1f; basketX = Tuning.laneX(1); basketV = 0f; wobble = 0f
        phase = Phase.READY
    }

    fun goHome() {
        items.clear(); events.clear()
        phase = Phase.HOME
    }

    /** Called whenever the player leaves: the count-in is cancelled, a round in play is held. */
    fun pause() {
        when (phase) {
            Phase.PLAYING -> phase = Phase.PAUSED
            Phase.READY -> goHome()
            else -> {}
        }
    }

    fun resume() { if (phase == Phase.PAUSED) phase = Phase.PLAYING }

    /** Ends the round now; whatever was caught still counts. */
    fun finishEarly() {
        if (phase == Phase.PAUSED || phase == Phase.PLAYING) finish()
    }

    /** Tap on a lane: the basket goes there now. */
    fun tapLane(l: Int) {
        if (phase != Phase.PLAYING && phase != Phase.READY) return
        focusAge = -1f
        moveTo(l.coerceIn(0, Tuning.LANES - 1))
    }

    /** Crown detent: the focus marker steps one lane; the basket follows shortly, or on a tap. */
    fun stepFocus(dir: Int) {
        if (phase != Phase.PLAYING && phase != Phase.READY) return
        focus = (focus + dir).coerceIn(0, Tuning.LANES - 1)
        focusAge = 0f
        if (focus == lane) focusAge = -1f
    }

    /** A tap while the crown's choice is waiting confirms it. Returns true if it did. */
    fun confirmFocus(): Boolean {
        if (!focusPending) return false
        moveTo(focus)
        focusAge = -1f
        return true
    }

    private fun moveTo(l: Int) {
        if (l == lane) { focus = l; return }
        lane = l
        focus = l
        events.add(GameEvent.LaneMoved(l))
    }

    // ------------------------------------------------------------------ simulation

    fun update(rawDt: Float) {
        val dt = rawDt.coerceIn(0f, 0.05f)
        when (phase) {
            Phase.READY -> {
                stepBasket(dt)
                readyLeft -= dt
                val n = kotlin.math.ceil(readyLeft.toDouble()).toInt().coerceAtLeast(1)
                if (readyLeft > 0f && n < lastCount) { lastCount = n; events.add(GameEvent.Count(n)) }
                if (readyLeft <= 0f) { phase = Phase.PLAYING; events.add(GameEvent.Go) }
            }
            Phase.PLAYING -> playStep(dt)
            else -> {}
        }
    }

    private fun stepBasket(dt: Float) {
        if (focusAge >= 0f) {
            focusAge += dt
            if (focusAge >= Tuning.FOCUS_COMMIT) { moveTo(focus); focusAge = -1f }
        }
        if (wobble > 0f) wobble = (wobble - dt).coerceAtLeast(0f)
        // a spring toward the lane; a wobbling basket is a little slower to shift
        val k = if (wobble > 0f) 170f else 420f
        val z = 0.9f
        val target = Tuning.laneX(lane)
        var rem = dt
        while (rem > 0f) {
            val st = minOf(rem, 1f / 240f)
            basketV += (k * (target - basketX) - 2f * z * kotlin.math.sqrt(k) * basketV) * st
            basketX += basketV * st
            rem -= st
        }
    }

    val basketVelocity get() = basketV

    private fun playStep(dt: Float) {
        stepBasket(dt)
        elapsed += dt
        while (elapsed >= nextSpawnAt && elapsed < Tuning.ROUND_SECONDS - 2.2f) spawn()
        val speed = (Tuning.CATCH_Y - Tuning.SPAWN_Y) / Tuning.fallSeconds(elapsed)
        val it = items.iterator()
        while (it.hasNext()) {
            val item = it.next()
            when (item.fate) {
                Fate.FALLING -> {
                    val before = item.y
                    item.y += speed * dt
                    if (before < Tuning.CATCH_Y && item.y >= Tuning.CATCH_Y) resolve(item)
                }
                Fate.MISSED -> {
                    item.y += speed * dt
                    item.t += dt
                    if (item.y >= Tuning.GROUND_Y + 0.02f || item.t > 1.4f) it.remove()
                }
                Fate.CAUGHT, Fate.BONKED -> {
                    item.t += dt
                    if (item.t > 0.5f) it.remove()
                }
            }
        }
        if (elapsed >= Tuning.ROUND_SECONDS) finish()
    }

    private fun resolve(item: Item) {
        val dx = abs(Tuning.laneX(item.lane) - basketX)
        if (dx <= Tuning.HIT) {
            item.y = Tuning.CATCH_Y
            if (item.kind == Kind.CLOUD) {
                item.fate = Fate.BONKED
                wobble = Tuning.WOBBLE_SECONDS
                events.add(GameEvent.Bonked(item.lane))
            } else {
                item.fate = Fate.CAUGHT
                points += item.kind.points
                if (item.kind == Kind.STAR) stars++
                events.add(GameEvent.Caught(item.kind, item.lane))
            }
        } else {
            item.fate = Fate.MISSED
            events.add(GameEvent.Missed(item.kind, item.lane))
        }
    }

    private fun finish() {
        phase = Phase.DONE
        items.clear()
        focusAge = -1f
        events.add(GameEvent.Finished)
    }

    private fun spawn() {
        val i = spawnIndex++
        val r1 = mix(seed, i, 1)
        val r2 = mix(seed, i, 2)
        val r3 = mix(seed, i, 3)
        var kind = when (r1 % 100) {
            in 0..61 -> Kind.SEED
            in 62..74 -> Kind.STAR
            else -> Kind.CLOUD
        }
        // never two clouds in a row, and the very first thing is always a seed
        if (i == 0 || (kind == Kind.CLOUD && lastKind == Kind.CLOUD)) kind = Kind.SEED
        var l = if (i == 0) 1 else r2 % Tuning.LANES
        // lanes change often enough to keep a thumb moving, but never feel forced
        if (i > 0 && l == lastLane && r3 % 100 < 55) l = (l + 1 + r3 % 2) % Tuning.LANES
        val far = abs(l - lastLane) == 2
        val gap = 0.72f + 0.55f * ((r3 / 100) % 100) / 100f + (if (far) 0.25f else 0f)
        items.add(Item(nextId++, kind, l, Tuning.SPAWN_Y))
        lastLane = l; lastKind = kind
        nextSpawnAt += gap
    }

    // ------------------------------------------------------------------ saving

    /** One line holding everything needed to put a round back exactly as it was, or "" when there is nothing to save. */
    fun snapshot(): String {
        if (phase != Phase.PLAYING && phase != Phase.PAUSED) return ""
        val sb = StringBuilder("v1|")
        sb.append(seed).append('|').append(elapsed).append('|').append(spawnIndex).append('|').append(nextSpawnAt).append('|')
            .append(lastLane).append('|').append(lastKind.ordinal).append('|').append(lane).append('|')
            .append(points).append('|').append(stars).append('|').append(nextId).append('|')
        items.filter { it.fate == Fate.FALLING }.joinTo(sb, ";") { "${it.id},${it.kind.ordinal},${it.lane},${it.y}" }
        return sb.toString()
    }

    /** Puts a saved round back as a paused round. Returns false (and changes nothing) if the text is not a snapshot. */
    fun restore(text: String): Boolean {
        return try {
            val p = text.split('|')
            if (p.size < 12 || p[0] != "v1") return false
            val parsed = ArrayList<Item>()
            if (p[11].isNotEmpty()) for (s in p[11].split(';')) {
                val f = s.split(',')
                parsed.add(Item(f[0].toInt(), Kind.entries[f[1].toInt()], f[2].toInt().coerceIn(0, Tuning.LANES - 1), f[3].toFloat()))
            }
            seed = p[1].toLong(); elapsed = p[2].toFloat(); spawnIndex = p[3].toInt(); nextSpawnAt = p[4].toFloat()
            lastLane = p[5].toInt(); lastKind = Kind.entries[p[6].toInt()]; lane = p[7].toInt().coerceIn(0, Tuning.LANES - 1)
            points = p[8].toInt(); stars = p[9].toInt(); nextId = p[10].toInt()
            items.clear(); items.addAll(parsed); events.clear()
            focus = lane; focusAge = -1f; basketX = Tuning.laneX(lane); basketV = 0f; wobble = 0f
            phase = Phase.PAUSED
            true
        } catch (e: Exception) {
            false
        }
    }

    companion object {
        /** A small stateless hash (splitmix64) so the n-th spawn never depends on the ones before it. */
        fun mix(seed: Long, index: Int, salt: Int): Int {
            var z = seed + (index * 4 + salt) * -0x61c8864680b583ebL
            z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
            z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
            z = z xor (z ushr 31)
            return (z ushr 33).toInt()
        }
    }
}

/** The garden the seeds grow: seven plants, each ripening on [SEEDS_PER_PLANT] seeds, then the colours turn over. */
object Garden {
    const val PLANTS = 7
    const val SEEDS_PER_PLANT = 20
    const val CYCLE = PLANTS * SEEDS_PER_PLANT
    const val COLOURS = 3

    class Look(val growth: Float, val colour: Int)

    /** How far plant [p] has grown (0 to 1) and which colour it wears after [total] seeds. */
    fun look(total: Float, p: Int): Look {
        val cycle = (total / CYCLE).toInt()
        val rem = total - cycle * CYCLE
        val lo = p * SEEDS_PER_PLANT
        return when {
            rem >= lo + SEEDS_PER_PLANT -> Look(1f, cycle % COLOURS)
            rem > lo -> Look((rem - lo) / SEEDS_PER_PLANT, cycle % COLOURS)
            cycle == 0 -> Look(0f, 0)
            else -> Look(1f, (cycle - 1) % COLOURS)
        }
    }

    /** Progress through the current garden, 0 to 1, for the ring. */
    fun cycleFraction(total: Float): Float = (total % CYCLE) / CYCLE
}
