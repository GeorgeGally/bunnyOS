package com.bunnyos.ootd

import com.bunnyos.steps.Reward
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The captain: "hide some behind locked steps awards" — earned ones open at once, and nothing she has is ever locked. */
class ItemLocksTest {
    private fun wear(id: String) = Option.Wear(Item(id, "dress", 62, 2, 0, 0, false, emptyList(), "$id.shade.webp", null, intArrayOf(0, 0, 1, 1)))

    @Test fun aNewPieceWaitsForItsRewardAndOpensTheMomentItIsEarned() {
        assertEquals(Reward.JUNO, ItemLocks.lockedBy(wear("dress_tutu_01"), emptySet()))
        assertNull(ItemLocks.lockedBy(wear("dress_tutu_01"), setOf(Reward.SKYE, Reward.JUNO)))
    }

    @Test fun piecesWithNoRewardAndPiecesSheOwnsAreNeverLocked() {
        assertNull("a piece with no reward", ItemLocks.lockedBy(wear("dress_pinafore_01"), emptySet()))
        assertNull("already on her or in her closet", ItemLocks.lockedBy(wear("dress_tutu_01"), emptySet(), owned = setOf("dress_tutu_01")))
        assertNull("nothing", ItemLocks.lockedBy(Option.None, emptySet()))
    }

    @Test fun everyLockIsAnOutfitRewardAndSomeWaitLonger() {
        for ((id, reward) in ItemLocks.rewards) assertEquals("$id", com.bunnyos.steps.RewardKind.OUTFIT, reward.kind)
        assertEquals("more than one goal", true, ItemLocks.rewards.values.toSet().size > 1)
    }
}
