package com.bunnyos.friends

import com.bunnyos.friends.face.Viseme
import org.junit.Assert.assertTrue
import org.junit.Test

class ChampionGearTest {
    private fun render(animal: Animal, fur: Int): IntArray {
        val side = 160
        val toy = FriendModel(Look(animal, fur)).build(champion = true)
        val rig = Rig().also { it.fit(animal) }
        rig[Part.ARM_L, Ch.RZ] = 1.9f
        rig[Part.ARM_R, Ch.RZ] = -1.9f
        rig.solve()
        toy.face?.pose(Viseme.SMILE.shape.copyOf(), 0f)
        val rgb = IntArray(side * side)
        toy.render(rig, side, rgb, FloatArray(rgb.size), TOY_TOP - .3f, TOY_BOTTOM + .06f)
        return rgb
    }

    private fun count(pixels: IntArray, match: (Int, Int, Int) -> Boolean) =
        pixels.count { it != 0 && match(it shr 16 and 255, it shr 8 and 255, it and 255) }

    @Test fun everyFriendWearsAGoldMedal() {
        for (animal in Animal.entries) {
            val gold = count(render(animal, 0xF4C7A0)) { r, g, b -> r > 225 && g in 160..215 && b < 110 }
            assertTrue("$animal shows its medal ($gold gold pixels)", gold > 40)
        }
    }

    @Test fun theHeadbandStaysVisibleOnAnOrangeFriend() {
        // an orange Friend gets a deeper band, so a red-orange stripe must show against the fur
        val orange = 0xF26A2E
        val band = count(render(Animal.BUNNY, orange)) { r, g, b -> r in 170..240 && g in 40..110 && b in 30..90 && r - g > 100 }
        assertTrue("band pixels on an orange Friend: $band", band > 60)
    }

    @Test fun anotherColourKeepsTheOrangeBand() {
        val teal = 0x3FB8B0
        val band = count(render(Animal.BUNNY, teal)) { r, g, b -> r > 220 && g in 80..160 && b < 110 }
        assertTrue("orange band pixels on a teal Friend: $band", band > 60)
    }
}
