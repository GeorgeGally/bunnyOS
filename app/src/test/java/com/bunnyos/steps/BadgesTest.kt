package com.bunnyos.steps

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BadgesTest {
    private val goals = StepGoals.DEFAULT
    private val today = LocalDate.parse("2026-12-19")
    private fun steps(vararg counts: Pair<String, Long>): StepHistory =
        counts.associate { (day, n) -> LocalDate.parse(day) to DailySteps(1, n) }

    @Test fun theDefaultGoalsSuitAChild() {
        assertEquals(StepGoals(3000, 6000, 10000), goals)
    }

    @Test fun eachBadgeStartsExactlyAtItsGoal() {
        assertEquals(Badge.NONE, goals.badge(0))
        assertEquals(Badge.NONE, goals.badge(2999))
        assertEquals(Badge.BRONZE, goals.badge(3000))
        assertEquals(Badge.BRONZE, goals.badge(5999))
        assertEquals(Badge.SILVER, goals.badge(6000))
        assertEquals(Badge.SILVER, goals.badge(9999))
        assertEquals(Badge.GOLD, goals.badge(10000))
        assertEquals(Badge.GOLD, goals.badge(250_000))
    }

    @Test fun aParentsGoalsMoveTheBoundaries() {
        val easy = StepGoals(1000, 2000, 3000)
        assertEquals(Badge.NONE, easy.badge(999))
        assertEquals(Badge.BRONZE, easy.badge(1000))
        assertEquals(Badge.GOLD, easy.badge(3000))
    }

    @Test fun theRingFillsFromTheBadgeHeldToTheNextOne() {
        assertEquals(0f, goals.progress(0), 0f)
        assertEquals(.5f, goals.progress(1500), 1e-6f)
        assertEquals(0f, goals.progress(3000), 0f)
        assertEquals(.5f, goals.progress(4500), 1e-6f)
        assertEquals(.25f, goals.progress(7000), 1e-6f)
        assertEquals(1f, goals.progress(10000), 0f)
        assertEquals(1f, goals.progress(40000), 0f)
    }

    @Test fun onlySensibleGoalsAreAccepted() {
        assertEquals(StepGoals(500, 501, 50000), StepGoals.clean(500, 501, 50000))
        assertNull(StepGoals.clean(499, 6000, 10000))
        assertNull(StepGoals.clean(3000, 6000, 50001))
        assertNull(StepGoals.clean(3000, 3000, 10000))
        assertNull(StepGoals.clean(6000, 3000, 10000))
        assertNull(StepGoals.clean(3000, 10000, 10000))
    }

    @Test fun goalsSurviveBeingWrittenDownAndOddAnswersAreRefused() {
        val set = StepGoals(2000, 5000, 8000)
        assertEquals(set, StepGoals.parse(set.encode()))
        assertEquals(goals, StepGoals.parse("""{"bronze":3000,"silver":6000,"gold":10000,"extra":true}"""))
        for (bad in listOf(null, "", "nonsense", "[]", """{"bronze":3000,"silver":6000}""",
            """{"bronze":"3000","silver":6000,"gold":10000,"x":{}""", """{"bronze":3000.5,"silver":6000,"gold":10000}""",
            """{"bronze":6000,"silver":3000,"gold":10000}""", """{"bronze":1,"silver":2,"gold":3}""")) {
            assertNull(bad, StepGoals.parse(bad))
        }
    }

    @Test fun aDayEarnsTheBadgeItsStepsReach() {
        val badges = emptyMap<LocalDate, Badge>().withSteps(
            steps("2026-12-15" to 2999, "2026-12-16" to 3000, "2026-12-17" to 6500, "2026-12-18" to 12000), goals)
        assertEquals(mapOf(
            LocalDate.parse("2026-12-16") to Badge.BRONZE,
            LocalDate.parse("2026-12-17") to Badge.SILVER,
            LocalDate.parse("2026-12-18") to Badge.GOLD,
        ), badges)
    }

    @Test fun aBadgeIsNeverTakenBack() {
        val earned = mapOf(LocalDate.parse("2026-12-18") to Badge.GOLD, LocalDate.parse("2026-11-01") to Badge.SILVER)
        // the parent raises the goals, the count for the day is corrected down, and an old day has left the step history
        val after = earned.withSteps(steps("2026-12-18" to 4000), StepGoals(5000, 9000, 20000))
        assertEquals(earned, after)
        // lower goals only add
        val kinder = earned.withSteps(steps("2026-12-17" to 1200), StepGoals(1000, 9000, 20000))
        assertEquals(earned + (LocalDate.parse("2026-12-17") to Badge.BRONZE), kinder)
    }

    @Test fun theRowIsTodayAndTheSixDaysBeforeOldestFirst() {
        val history = steps("2026-12-12" to 9000, "2026-12-13" to 3400, "2026-12-15" to 100, "2026-12-17" to 11000, "2026-12-19" to 4500)
        val badges = emptyMap<LocalDate, Badge>().withSteps(history, goals)
        val row = prizeRow(badges, history, goals, today)
        assertEquals((13..19).map { LocalDate.parse("2026-12-$it") }, row.map { it.date })
        assertEquals(listOf(Badge.BRONZE, Badge.NONE, Badge.NONE, Badge.NONE, Badge.GOLD, Badge.NONE, Badge.BRONZE), row.map { it.badge })
        assertEquals(listOf(false, false, false, false, false, false, true), row.map { it.today })
        // only today shows progress, and it runs towards the next badge
        assertTrue(row.dropLast(1).all { it.progress == null })
        assertEquals(.5f, row.last().progress!!, 1e-6f)
    }

    @Test fun theRowCrossesAMonthAndKeepsBadgesTheStepHistoryForgot() {
        val day = LocalDate.parse("2027-01-02")
        val badges = mapOf(LocalDate.parse("2026-12-28") to Badge.SILVER)
        val row = prizeRow(badges, emptyMap(), goals, day)
        assertEquals(LocalDate.parse("2026-12-27"), row.first().date)
        assertEquals(Badge.SILVER, row[1].badge)
        assertEquals(0f, row.last().progress!!, 0f)
        assertEquals(Badge.NONE, row.last().badge)
    }

    @Test fun badgesAreKeptOneLinePerDayAndReadBack() {
        val before = mapOf(LocalDate.parse("2026-12-16") to Badge.BRONZE)
        val after = before + (LocalDate.parse("2026-12-16") to Badge.SILVER) + (LocalDate.parse("2026-12-18") to Badge.GOLD)
        val lines = BadgeKeep.changes(before, after)
        assertEquals(mapOf("badge/2026-12-16" to "SILVER", "badge/2026-12-18" to "GOLD"), lines)
        assertTrue(BadgeKeep.changes(after, after).isEmpty())
        // read back among the step counts and other settings stored beside them
        val stored: Map<String, Any?> = lines + mapOf(
            "time/2026-12-18" to 5L, "count/2026-12-18" to 12000L, "goals" to "{}", "celebrated" to setOf("SKYE"),
            "badge/nonsense" to "GOLD", "badge/2026-12-01" to "PLATINUM", "badge/2026-12-02" to "NONE", "badge/2026-12-03" to 3)
        assertEquals(after, BadgeKeep.load(stored))
    }

    @Test fun theTallyCountsDaysAtOrAboveEachBadge() {
        val tally = BadgeTally.of(mapOf(
            LocalDate.parse("2026-12-10") to Badge.BRONZE, LocalDate.parse("2026-12-11") to Badge.GOLD,
            LocalDate.parse("2026-12-12") to Badge.SILVER, LocalDate.parse("2026-12-13") to Badge.GOLD))
        assertEquals(BadgeTally(bronze = 4, silver = 3, gold = 2), tally)
        assertEquals(0, tally.days(Badge.NONE))
        assertEquals(BadgeTally(), BadgeTally.of(emptyMap()))
    }
}

class RewardsTest {
    private fun tally(bronze: Int = 0, silver: Int = 0, gold: Int = 0) = BadgeTally(bronze + silver + gold, silver + gold, gold)

    @Test fun nothingIsUnlockedBeforeTheFirstBadge() {
        assertTrue(Reward.unlocked(BadgeTally()).isEmpty())
    }

    @Test fun theFirstBronzeUnlocksTheFirstOutfitAndNothingElse() {
        assertEquals(setOf(Reward.SKYE), Reward.unlocked(tally(bronze = 1)))
    }

    @Test fun theLadderHasAtLeastFourOutfitsAndSixThingsForTheFriend() {
        assertTrue(Reward.entries.count { it.kind == RewardKind.OUTFIT } >= 4)
        assertTrue(Reward.entries.count { it.kind == RewardKind.FRIEND } >= 6)
        assertEquals(Reward.entries.size, Reward.entries.map { it.label }.toSet().size)
        assertTrue(Reward.entries.all { it.badge != Badge.NONE && it.days >= 1 })
    }

    @Test fun outfitsComeFromAnyBadgeAndTheFriendsThingsFromSilverAndGoldDays() {
        assertTrue(Reward.entries.filter { it.kind == RewardKind.OUTFIT }.all { it.badge == Badge.BRONZE })
        assertTrue(Reward.entries.filter { it.kind == RewardKind.FRIEND }.all { it.badge >= Badge.SILVER })
    }

    @Test fun eachRewardOpensExactlyWhenItsDaysAreReached() {
        for (reward in Reward.entries) {
            fun days(n: Int) = when (reward.badge) {
                Badge.GOLD -> tally(gold = n)
                Badge.SILVER -> tally(silver = n)
                else -> tally(bronze = n)
            }
            assertFalse(reward.name, reward.unlocked(days(reward.days - 1)))
            assertTrue(reward.name, reward.unlocked(days(reward.days)))
            assertTrue(reward.name, reward.unlocked(days(reward.days + 30)))
        }
    }

    @Test fun aGoldDayCountsAsASilverAndABronzeDayToo() {
        val one = tally(gold = 1)
        assertEquals(setOf(Reward.SKYE, Reward.SPORT_BAND, Reward.STAR_MEDAL), Reward.unlocked(one))
        // five gold days: every gold reward, the three-silver balloon, and the outfits up to three badges
        assertEquals(Reward.entries.filter { it.badge == Badge.GOLD }.toSet() + Reward.SKYE + Reward.JUNO + Reward.SPORT_BAND + Reward.BALLOON,
            Reward.unlocked(tally(gold = 5)))
    }

    @Test fun fifteenBadgeDaysOfBronzeOpenEveryOutfitButNoneOfTheFriendsThings() {
        assertEquals(Reward.entries.filter { it.kind == RewardKind.OUTFIT }.toSet(), Reward.unlocked(tally(bronze = 15)))
    }

    @Test fun eachRewardIsCelebratedOnceInLadderOrder() {
        val now = tally(gold = 2)
        assertEquals(listOf(Reward.SKYE, Reward.SPORT_BAND, Reward.STAR_MEDAL, Reward.THREE_D), Reward.toCelebrate(now, emptySet()))
        assertEquals(listOf(Reward.SPORT_BAND, Reward.THREE_D), Reward.toCelebrate(now, setOf("SKYE", "STAR_MEDAL")))
        assertTrue(Reward.toCelebrate(now, Reward.entries.map { it.name }.toSet()).isEmpty())
        // a name the watch no longer knows is ignored
        assertEquals(listOf(Reward.SKYE), Reward.toCelebrate(tally(bronze = 1), setOf("OLD_REWARD")))
    }

    @Test fun whatALockedRewardNeedsIsSaidPlainly() {
        assertEquals("Needs 1 badge", Reward.SKYE.need())
        assertEquals("Needs 3 badges", Reward.JUNO.need())
        assertEquals("Needs 1 silver badge", Reward.SPORT_BAND.need())
        assertEquals("Needs 5 gold badges", Reward.HERO_CAPE.need())
    }
}
