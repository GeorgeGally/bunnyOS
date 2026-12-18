package com.bunnyos.steps

/** Where a reward is worn. */
enum class RewardKind { OUTFIT, FRIEND }

/**
 * What the badges unlock, in the order they usually arrive. Every badge day counts towards the
 * outfits in Outfit of the Day; silver and gold days bring the Friend's extra things.
 * A reward is for keeps: nothing ever locks again.
 */
enum class Reward(val label: String, val kind: RewardKind, val badge: Badge, val days: Int) {
    SKYE("Skye's outfit", RewardKind.OUTFIT, Badge.BRONZE, 1),
    SPORT_BAND("Sports band", RewardKind.FRIEND, Badge.SILVER, 1),
    STAR_MEDAL("Star medal", RewardKind.FRIEND, Badge.GOLD, 1),
    JUNO("Juno's outfit", RewardKind.OUTFIT, Badge.BRONZE, 3),
    BALLOON("Balloon", RewardKind.FRIEND, Badge.SILVER, 3),
    THREE_D("3D glasses", RewardKind.FRIEND, Badge.GOLD, 2),
    PEPPER("Pepper's outfit", RewardKind.OUTFIT, Badge.BRONZE, 6),
    FLOWER_CROWN("Flower crown", RewardKind.FRIEND, Badge.GOLD, 3),
    COMET("Comet's outfit", RewardKind.OUTFIT, Badge.BRONZE, 10),
    HERO_CAPE("Hero cape", RewardKind.FRIEND, Badge.GOLD, 5),
    GOLDIE("Goldie's outfit", RewardKind.OUTFIT, Badge.BRONZE, 15);

    fun unlocked(tally: BadgeTally): Boolean = tally.days(badge) >= days

    /** What is still needed, said plainly for a screen reader. */
    fun need(): String {
        val what = if (badge == Badge.BRONZE) "badge" else "${badge.label.lowercase()} badge"
        return if (days == 1) "Needs 1 $what" else "Needs $days ${what}s"
    }

    companion object {
        fun unlocked(tally: BadgeTally): Set<Reward> = entries.filterTo(LinkedHashSet()) { it.unlocked(tally) }

        /** Unlocked rewards that have not had their "You unlocked" moment yet, in ladder order. */
        fun toCelebrate(tally: BadgeTally, celebrated: Set<String>): List<Reward> =
            entries.filter { it.unlocked(tally) && it.name !in celebrated }
    }
}
