package com.bunnyos.ootd

import com.bunnyos.steps.Reward

/**
 * The captain: "add more shirts and dresses. and hide some behind locked steps awards". A few of the new pieces come
 * with a step reward: until its badges are earned the piece shows on the strip greyed, with a padlock and the badges
 * it takes. Earned rewards unlock at once (they are read from the badges every time), and nothing she already has on
 * or keeps in her closet is ever locked.
 */
internal object ItemLocks {
    val rewards: Map<String, Reward> = mapOf(
        "top_puff_01" to Reward.SKYE,
        "dress_tutu_01" to Reward.JUNO,
        "shoes_skates_01" to Reward.PEPPER,
        "shoes_ballet_01" to Reward.SKYE,
        "shoes_cowboy_01" to Reward.COMET,
        "top_jumper_cloud_01" to Reward.PEPPER,
        "bottom_skirt_bubble_01" to Reward.JUNO,
        "bottom_skirt_maxi_01" to Reward.COMET,
        "bag_heart_01" to Reward.SKYE,
        "bag_bunny_01" to Reward.COMET,
        // two pieces from before, until her badges reach them (never while she has them on or keeps them)
        "outer_cardigan_01" to Reward.JUNO,
        "bottom_trousers_wide_01" to Reward.PEPPER,
    )

    /** The reward [opt] still waits for, or null when she may wear it. [owned]: item ids she has on or keeps. */
    fun lockedBy(opt: Option, unlocked: Set<Reward>, owned: Set<String> = emptySet()): Reward? {
        val id = (opt as? Option.Wear)?.item?.id ?: return null
        if (id in owned) return null
        return rewards[id]?.takeUnless { it in unlocked }
    }
}
