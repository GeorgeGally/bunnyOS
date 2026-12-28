package com.bunnyos.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class NoughtsGameTest {
    /** Plays one round to the end: she picks with [her], the watch with its own head. */
    private fun round(game: NoughtsGame, her: (NoughtsGame) -> Int) {
        game.newRound()
        while (game.phase != NoughtsPhase.OVER) {
            if (game.phase == NoughtsPhase.HER_TURN) assertTrue(game.play(her(game))) else assertTrue(game.watchMove() >= 0)
        }
    }

    private fun free(game: NoughtsGame) = (0..8).filter { game.board[it] == Mark.NONE }

    /** A perfect player for her, by looking at every way the round can go. */
    private fun perfect(game: NoughtsGame): Int {
        fun won(who: Mark) = NoughtsGame.LINES.any { l -> l.all { game.board[it] == who } }
        fun score(turn: Mark): Int {
            if (won(Mark.HER)) return 1
            if (won(Mark.WATCH)) return -1
            val open = free(game)
            if (open.isEmpty()) return 0
            val scores = open.map { sq -> game.board[sq] = turn; val v = score(if (turn == Mark.HER) Mark.WATCH else Mark.HER); game.board[sq] = Mark.NONE; v }
            return if (turn == Mark.HER) scores.max() else scores.min()
        }
        return free(game).maxBy { sq -> game.board[sq] = Mark.HER; val v = score(Mark.WATCH); game.board[sq] = Mark.NONE; v }
    }

    @Test
    fun aLineWinsAFullBoardDrawsAndTakenSquaresAreRefused() {
        val game = NoughtsGame(Random(1))
        game.newRound()
        assertEquals(NoughtsPhase.HER_TURN, game.phase)
        assertTrue(game.play(0))
        assertFalse("not her turn", game.play(1))
        assertFalse("taken", game.watchMove(at = 0) == 0)
        game.newRound()
        assertEquals("the watch starts the second round", NoughtsPhase.WATCH_TURN, game.phase)
        game.watchMove(at = 4)
        assertFalse(game.play(4))
        game.play(0); game.watchMove(at = 8); game.play(1); game.watchMove(at = 6); game.play(2)
        assertEquals(NoughtsPhase.OVER, game.phase)
        assertEquals(Mark.HER, game.winner)
        assertEquals(listOf(0, 1, 2), game.line!!.toList())
        assertEquals(1, game.herWins)
        assertEquals("a win of hers sharpens the watch", 1, game.level)
    }

    @Test
    fun theWatchNeverStealsAMoveOrPlaysOutOfTurn() {
        val r = Random(7)
        val game = NoughtsGame(Random(3))
        repeat(300) {
            round(game) { free(it).random(r) }
            val crosses = game.board.count { it == Mark.HER }
            val noughts = game.board.count { it == Mark.WATCH }
            assertTrue("turns alternate: $crosses vs $noughts", kotlin.math.abs(crosses - noughts) <= 1)
        }
        assertEquals(300, game.herWins + game.watchWins + game.draws)
    }

    @Test
    fun evenAtItsSharpestShePlayingWellCanStillBeatIt() {
        val game = NoughtsGame(Random(11))
        game.restore(0, 0, 0, NoughtsGame.TOP)
        var wins = 0
        repeat(200) {
            round(game, ::perfect)
            if (game.winner == Mark.HER) wins++
            // keep it at its sharpest: a loss of hers would ease it off
            game.restore(game.herWins, game.watchWins, game.draws, NoughtsGame.TOP)
        }
        assertEquals("a perfect player never loses", 0, game.watchWins)
        assertTrue("the sharpest watch still slips: $wins wins in 200", wins >= 10)
    }

    @Test
    fun itGetsSharperAfterHerWinsAndKinderAfterHerLosses() {
        // a child picking squares at random: the kindest watch lets her win more often than the sharpest
        fun herShare(level: Int): Float {
            val r = Random(5)
            val game = NoughtsGame(Random(9))
            var wins = 0
            repeat(600) {
                game.restore(0, 0, 0, level)
                round(game) { free(it).random(r) }
                if (game.winner == Mark.HER) wins++
            }
            return wins / 600f
        }
        val kind = herShare(0)
        val sharp = herShare(NoughtsGame.TOP)
        assertTrue("kind $kind > sharp $sharp", kind > sharp + .1f)
        assertTrue("she can win at random even at its sharpest: $sharp", sharp > 0f)

        val game = NoughtsGame(Random(2))
        game.restore(0, 0, 0, 2)
        game.newRound(); game.play(0); game.watchMove(at = 4); game.play(1); game.watchMove(at = 2); game.play(8); game.watchMove(at = 6)
        assertEquals(Mark.WATCH, game.winner)
        assertEquals("a loss of hers eases it off", 1, game.level)
    }

    @Test
    fun squaresAreFingerSizedAndClearOfTheEdgeAndItsSwipeStrips() {
        val strip = 37f / 384f * NoughtsDial.SIZE
        assertTrue(NoughtsDial.GRID_LEFT > strip && NoughtsDial.GRID_LEFT + 3 * NoughtsDial.CELL < NoughtsDial.SIZE - strip)
        // 48 dp on a 384 px dial at about 2 px per dp is 96 px: a square is about 74 px, a third of the row
        assertTrue(NoughtsDial.CELL / NoughtsDial.SIZE * 384f >= 70f)
        for (corner in listOf(0f to 0f, 3f to 0f, 0f to 3f, 3f to 3f)) {
            val x = NoughtsDial.GRID_LEFT + corner.first * NoughtsDial.CELL - 200f
            val y = NoughtsDial.GRID_TOP + corner.second * NoughtsDial.CELL - 200f
            assertTrue("grid corner inside the round screen", kotlin.math.hypot(x, y) < 196f)
        }
        assertEquals(4, NoughtsDial.square(200f, 200f))
        assertEquals(0, NoughtsDial.square(NoughtsDial.GRID_LEFT + 2f, NoughtsDial.GRID_TOP + 2f))
        assertEquals(-1, NoughtsDial.square(20f, 200f))
        assertEquals(-1, NoughtsDial.square(200f, 90f))
        // the button clears the grid's last row's words and sits whole on the dial
        assertTrue(NoughtsDial.again(200f, AgainButton.CENTER_Y * 400f))
        assertFalse(NoughtsDial.again(200f, 200f))
    }
}
