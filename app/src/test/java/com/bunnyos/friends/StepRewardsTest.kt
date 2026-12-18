package com.bunnyos.friends

import com.bunnyos.steps.Reward
import com.bunnyos.steps.RewardKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StepRewardsTest {
    private val wardrobe = Wardrobe.load { null }
    private fun rewards(picker: Picker) = (0 until picker.count).mapNotNull { picker.reward(it) }

    @Test fun everyFriendRewardIsExactlyOneThingToWear() {
        val worn = listOf(Picker.HAT, Picker.GLASSES, Picker.EXTRA).flatMap(::rewards)
        assertEquals(Reward.entries.filter { it.kind == RewardKind.FRIEND }.sortedBy { it.name }, worn.sortedBy { it.name })
        assertTrue(rewards(Picker.FRIEND).isEmpty() && rewards(Picker.COLOR).isEmpty())
    }

    @Test fun everythingTheFriendAlreadyHadStaysFree() {
        // the twelve of each that came before the step rewards, none of them locked
        for (picker in listOf(Picker.HAT, Picker.GLASSES, Picker.EXTRA)) {
            assertTrue(picker.name, (0 until 12).all { picker.open(it, emptySet()) })
        }
    }

    @Test fun aLockedRewardCannotBeTappedOnAndOpensOnceEarned() {
        val cape = Accessory.HERO_CAPE.ordinal
        assertEquals(wardrobe, wardrobe.tap(Picker.EXTRA, cape, emptySet()))
        assertEquals(Accessory.HERO_CAPE, wardrobe.tap(Picker.EXTRA, cape, setOf(Reward.HERO_CAPE)).look.accessory)
        // one reward earned does not open another
        assertEquals(wardrobe, wardrobe.tap(Picker.EXTRA, Accessory.BALLOON.ordinal, setOf(Reward.HERO_CAPE)))
    }

    @Test fun theCrownPassesOverLockedRewardsInBothDirections() {
        for (picker in listOf(Picker.HAT, Picker.GLASSES, Picker.EXTRA)) {
            var forward = wardrobe
            var back = wardrobe
            repeat(picker.count * 2) {
                forward = forward.step(picker, 1, emptySet())
                back = back.step(picker, -1, emptySet())
                assertTrue(picker.open(forward.selected(picker), emptySet()))
                assertTrue(picker.open(back.selected(picker), emptySet()))
            }
            // twelve free choices (None included) come round again after twelve steps
            var w = wardrobe
            repeat(12) { w = w.step(picker, 1, emptySet()) }
            assertEquals(wardrobe.selected(picker), w.selected(picker))
        }
    }

    @Test fun theCrownReachesAnEarnedRewardAndStillSkipsTheOthers() {
        var w = wardrobe
        val seen = mutableSetOf<Hat>()
        repeat(Picker.HAT.count) { w = w.step(Picker.HAT, 1, setOf(Reward.FLOWER_CROWN)); seen += w.look.hat }
        assertTrue(Hat.FLOWER_CROWN in seen)
        assertFalse(Hat.SPORT_BAND in seen)
    }

    @Test fun aRewardAlreadyWornIsKeptWhenSavedAndLoaded() {
        val stored = mutableMapOf<String, String>()
        wardrobe.tap(Picker.HAT, Hat.FLOWER_CROWN.ordinal).tap(Picker.GLASSES, Glasses.THREE_D.ordinal)
            .tap(Picker.EXTRA, Accessory.STAR_MEDAL.ordinal).save { key, value -> stored[key] = value }
        val look = Wardrobe.load(stored::get).look
        assertEquals(Hat.FLOWER_CROWN, look.hat)
        assertEquals(Glasses.THREE_D, look.glasses)
        assertEquals(Accessory.STAR_MEDAL, look.accessory)
    }

    @Test fun everyRewardIsModelledOnEveryFriend() {
        for (animal in Animal.entries) {
            val bare = FriendModel(Look(animal, 0xf26a2e)).build().render(0f)
            for (look in listOf(
                Look(animal, 0xf26a2e, hat = Hat.SPORT_BAND), Look(animal, 0xf26a2e, hat = Hat.FLOWER_CROWN),
                Look(animal, 0xf26a2e, glasses = Glasses.THREE_D), Look(animal, 0xf26a2e, accessory = Accessory.STAR_MEDAL),
                Look(animal, 0xf26a2e, accessory = Accessory.BALLOON), Look(animal, 0xf26a2e, accessory = Accessory.HERO_CAPE),
            )) {
                val dressed = FriendModel(look).build().render(0f)
                val changed = bare.indices.count { bare[it] != dressed[it] }
                assertTrue("$animal $look changed $changed pixels", changed > 150)
            }
        }
    }

    private fun ToyMesh.render(yaw: Float): IntArray {
        val side = 160
        val pixels = IntArray(side * side)
        render(yaw, side, pixels, FloatArray(side * side))
        return pixels
    }
}
