package com.bunnyos.game

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Plays whole races against the computer with scripted players and checks the race is fair. */
class MoonshotBalanceTest {
    /** A player who thinks [seconds] per question (give or take a third) and gets [accuracy] of first taps right. */
    private class Player(val seconds: Float, val accuracy: Float)

    private class Result(val won: Boolean, val seconds: Float)

    private fun race(level: MoonshotLevel, seed: Int, player: Player): Result {
        val random = Random(seed * 17 + level.ordinal)
        fun think() = (player.seconds * (1f + (random.nextFloat() + random.nextFloat() - 1f) * 0.66f)).coerceAtLeast(0.7f)
        MoonshotWorld.debugRace(level.ordinal, seed)
        MoonshotWorld.update(3f)
        var clock = 0f
        var nextTap = think()
        while (MoonshotWorld.racing) {
            MoonshotWorld.update(STEP)
            clock += STEP
            if (clock < nextTap || !MoonshotWorld.racing) continue
            val question = checkNotNull(MoonshotWorld.question())
            val right = random.nextFloat() < player.accuracy
            val choice = if (right) question.choices.indexOf(question.answer) else question.choices.indexOfFirst { it != question.answer }
            MoonshotWorld.pick(choice)
            nextTap = clock + if (right) think() else MoonshotWorld.WRONG_PAUSE_SECONDS + 0.5f
        }
        return Result(MoonshotWorld.run.phase == RacePhase.WON, clock)
    }

    private fun winRate(player: Player, levels: List<MoonshotLevel> = MoonshotLevel.entries): Float {
        val results = levels.flatMap { level -> (1..RACES).map { race(level, it, player) } }
        return results.count { it.won }.toFloat() / results.size
    }

    private fun perLevel(player: Player) = MoonshotLevel.entries.map { winRate(player, listOf(it)) }

    @Test
    fun aSteadyPlayerWinsAboutSixRacesInTen() {
        try {
            val steady = Player(5.5f, 0.92f)
            val overall = winRate(steady)
            assertTrue("steady overall $overall ${perLevel(steady)}", overall in 0.55f..0.65f)
            for (rate in perLevel(steady)) assertTrue("steady level rate $rate", rate in 0.45f..0.70f)
        } finally {
            MoonshotWorld.debugStage("ready")
        }
    }

    @Test
    fun aQuickPlayerUsuallyWinsButNotAlways() {
        try {
            val quick = winRate(Player(4f, 0.95f))
            assertTrue("quick $quick", quick in 0.75f..0.95f)
        } finally {
            MoonshotWorld.debugStage("ready")
        }
    }

    @Test
    fun aSlowOrSloppyPlayerUsuallyLoses() {
        try {
            val slow = winRate(Player(9f, 0.92f))
            assertTrue("slow $slow", slow < 0.10f)
            val sloppy = winRate(Player(5.5f, 0.55f))
            assertTrue("sloppy $sloppy", sloppy < 0.25f)
        } finally {
            MoonshotWorld.debugStage("ready")
        }
    }

    @Test
    fun nobodyWinsInUnderTwentySeconds() {
        try {
            val flawless = Player(0.7f, 1f)
            val fastest = (1..RACES).minOf { race(MoonshotLevel.ADD, it, flawless).seconds }
            assertTrue("fastest $fastest", fastest >= 20f)
        } finally {
            MoonshotWorld.debugStage("ready")
        }
    }

    private companion object {
        const val STEP = 0.05f
        const val RACES = 300
    }
}
