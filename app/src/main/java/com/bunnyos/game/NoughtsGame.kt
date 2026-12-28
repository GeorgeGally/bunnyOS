package com.bunnyos.game

import kotlin.random.Random

/** Who holds a square: nobody, her (the crosses) or the watch (the noughts). */
internal enum class Mark { NONE, HER, WATCH }

internal enum class NoughtsPhase { HER_TURN, WATCH_TURN, OVER }

/**
 * Noughts and crosses against the watch. She is the crosses; who goes first takes turns each round, and she starts the
 * first. The watch is a friendly player: it sometimes misses a move, so she can always beat it, and each win of hers
 * makes it a little sharper (each loss of hers a little kinder), but even at its sharpest it still slips now and then.
 */
internal class NoughtsGame(private val random: Random = Random.Default) {
    val board = Array(9) { Mark.NONE }
    var phase = NoughtsPhase.HER_TURN
        private set
    /** Who took the round, or [Mark.NONE] for a draw; only meaningful once [phase] is [NoughtsPhase.OVER]. */
    var winner = Mark.NONE
        private set
    /** The three squares that won, in order along the line, or null. */
    var line: IntArray? = null
        private set
    /** The square played last, for its little pop. */
    var last = -1
        private set
    var herWins = 0
    var watchWins = 0
    var draws = 0
    /** 0 (kindest) to [TOP]: how often the watch sees the best move. */
    var level = 0
        private set
    private var rounds = 0

    /** Starts a fresh board; the scores and the watch's sharpness carry on. */
    fun newRound() {
        board.fill(Mark.NONE)
        winner = Mark.NONE
        line = null
        last = -1
        phase = if (rounds % 2 == 0) NoughtsPhase.HER_TURN else NoughtsPhase.WATCH_TURN
        rounds++
    }

    /** Puts her cross on [square]. False if it is not her turn or the square is taken. */
    fun play(square: Int): Boolean {
        if (phase != NoughtsPhase.HER_TURN || square !in 0..8 || board[square] != Mark.NONE) return false
        place(square, Mark.HER)
        return true
    }

    /** The watch takes its turn ([at] picks the square, for staging). Returns the square it chose, or -1 if it was not its turn. */
    fun watchMove(at: Int? = null): Int {
        if (phase != NoughtsPhase.WATCH_TURN) return -1
        val square = at?.takeIf { it in 0..8 && board[it] == Mark.NONE } ?: choose()
        place(square, Mark.WATCH)
        return square
    }

    /** Restores counts and sharpness kept from an earlier visit. */
    fun restore(her: Int, watch: Int, drawn: Int, sharp: Int) {
        herWins = her.coerceAtLeast(0); watchWins = watch.coerceAtLeast(0); draws = drawn.coerceAtLeast(0)
        level = sharp.coerceIn(0, TOP)
    }

    private fun place(square: Int, who: Mark) {
        board[square] = who
        last = square
        val won = LINES.firstOrNull { l -> l.all { board[it] == who } }
        when {
            won != null -> finish(who, won)
            board.none { it == Mark.NONE } -> finish(Mark.NONE, null)
            else -> phase = if (who == Mark.HER) NoughtsPhase.WATCH_TURN else NoughtsPhase.HER_TURN
        }
    }

    private fun finish(who: Mark, won: IntArray?) {
        phase = NoughtsPhase.OVER
        winner = who
        line = won
        when (who) {
            Mark.HER -> { herWins++; level = (level + 1).coerceAtMost(TOP) }
            Mark.WATCH -> { watchWins++; level = (level - 1).coerceAtLeast(0) }
            Mark.NONE -> draws++
        }
    }

    private fun choose(): Int {
        val free = (0..8).filter { board[it] == Mark.NONE }
        // a slip: any free square, which can miss a win or leave her one
        if (random.nextFloat() < SLIP[level]) return free.random(random)
        winningSquare(Mark.WATCH)?.let { return it }
        winningSquare(Mark.HER)?.let { return it }
        // only the sharpest watch looks further ahead than the next move
        if (level == TOP) return best(free)
        if (board[4] == Mark.NONE) return 4
        val corners = free.filter { it in CORNERS }
        return (corners.ifEmpty { free }).random(random)
    }

    private fun winningSquare(who: Mark): Int? = LINES.firstNotNullOfOrNull { l ->
        val mine = l.count { board[it] == who }
        val empty = l.filter { board[it] == Mark.NONE }
        if (mine == 2 && empty.size == 1) empty[0] else null
    }

    /** The move a perfect player makes, the ties picked at random. */
    private fun best(free: List<Int>): Int {
        var top = Int.MIN_VALUE
        val picks = mutableListOf<Int>()
        for (sq in free) {
            board[sq] = Mark.WATCH
            val score = minimax(Mark.HER, 1)
            board[sq] = Mark.NONE
            if (score > top) { top = score; picks.clear() }
            if (score == top) picks += sq
        }
        return picks.random(random)
    }

    private fun minimax(turn: Mark, depth: Int): Int {
        LINES.forEach { l ->
            if (l.all { board[it] == Mark.WATCH }) return 10 - depth
            if (l.all { board[it] == Mark.HER }) return depth - 10
        }
        if (board.none { it == Mark.NONE }) return 0
        var best = if (turn == Mark.WATCH) Int.MIN_VALUE else Int.MAX_VALUE
        for (sq in 0..8) {
            if (board[sq] != Mark.NONE) continue
            board[sq] = turn
            val s = minimax(if (turn == Mark.WATCH) Mark.HER else Mark.WATCH, depth + 1)
            board[sq] = Mark.NONE
            best = if (turn == Mark.WATCH) maxOf(best, s) else minOf(best, s)
        }
        return best
    }

    companion object {
        const val TOP = 3
        /** The chance of a slip on each move, by [level]. Never zero, so the watch is never unbeatable. */
        val SLIP = floatArrayOf(.45f, .32f, .22f, .14f)
        private val CORNERS = setOf(0, 2, 6, 8)
        val LINES = arrayOf(
            intArrayOf(0, 1, 2), intArrayOf(3, 4, 5), intArrayOf(6, 7, 8),
            intArrayOf(0, 3, 6), intArrayOf(1, 4, 7), intArrayOf(2, 5, 8),
            intArrayOf(0, 4, 8), intArrayOf(2, 4, 6),
        )
    }
}
