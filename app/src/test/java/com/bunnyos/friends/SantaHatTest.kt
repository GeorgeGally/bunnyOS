package com.bunnyos.friends

import com.bunnyos.occasions.Occasion
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.random.Random

class SantaHatTest {
    private val green = 0x2fae5b
    private val side = 240
    private val from = TOY_TOP - .3f
    private val to = TOY_BOTTOM + .06f

    private fun look(animal: Animal) = Look(animal, green, occasion = Occasion.FESTIVE)

    private fun render(look: Look, pose: (Rig) -> Unit = {}): IntArray {
        val toy = FriendModel(look).build()
        val rig = Rig().also { it.fit(look) }
        pose(rig)
        rig.solve()
        val rgb = IntArray(side * side)
        toy.render(rig, side, rgb, FloatArray(rgb.size), from, to)
        return rgb
    }

    private fun row(y: Float) = (side * .5f + (y - (from + to) * .5f) * .94f * side / (to - from)).toInt()

    private fun red(p: Int) = p != 0 && (p shr 16 and 255) > 110 && (p shr 8 and 255) < 90 && (p and 255) < 120
    private fun white(p: Int) = minOf(p shr 16 and 255, p shr 8 and 255, p and 255) > 130
    private fun fur(p: Int) = p != 0 && (p shr 8 and 255) > (p shr 16 and 255) + 40

    @Test fun theHeadMeshIsTheShapeTheHatIsFittedTo() {
        for (animal in Animal.entries.filter { it != Animal.WOLF }) { // the wolf's cheek tufts stick out, well below the hat
            val head = FriendModel(Look(animal, green)).build().surfaces(Part.HEAD).first()
            for (p in head.vertices) if (abs(p.y) < .78f) {
                assertEquals("$animal at ${p.y}", 1f, hypot(p.x / HeadShape.halfWidth(p.y), p.z / HeadShape.halfDepth(p.y)), .01f)
            }
        }
    }

    @Test fun theConeStartsInsideTheBandAllTheWayRound() {
        for (i in 0 until 72) {
            val a = i * 2f * PI_F / 72f
            val p = SantaFit.cone(0f, kotlin.math.cos(a), kotlin.math.sin(a), 0)
            val around = kotlin.math.atan2(p.x, p.z)
            val off = (0..720).minOf { k ->
                val b = around + (k - 360) * .001f
                hypot(hypot(p.x - SantaFit.bandX(b), p.y - SantaFit.bandY(b)), p.z - SantaFit.bandZ(b))
            }
            assertTrue("$off off the band at $around", off < SantaFit.BAND * .5f)
        }
    }

    @Test fun fromEverySideTheHatRunsIntoItsBandAndTheBandIntoTheHead() {
        // the Sprout has no ears to look past
        for (turn in 0 until 12) {
            val picture = render(look(Animal.SPROUT)) { it[Part.ROOT, Ch.RY] = turn * PI_F / 6f }
            for (x in side / 2 - 12..side / 2 + 12) {
                val column = (row(TOY_TOP - .1f)..row(-.35f)).map { picture[it * side + x] }.dropWhile { it == 0 }
                assertTrue("turn $turn: hat on top", red(column.first()))
                assertTrue("turn $turn: no daylight under the hat", column.none { it == 0 })
                val band = column.indexOfFirst(::white)
                val head = column.indexOfFirst(::fur)
                assertTrue("turn $turn: band at $band, head at $head", band in 1 until head)
            }
        }
    }

    @Test fun bothEarsShowBesideTheHatOnEveryFriendThatHasThem() {
        for (animal in Animal.entries.filter { it != Animal.SPROUT }) {
            val picture = render(look(animal))
            val above = (0 until row(-.75f)).flatMap { y -> (0 until side).filter { fur(picture[y * side + it]) } }
            val left = above.count { it < side / 2 }
            val right = above.count { it >= side / 2 }
            if (animal != Animal.CALICO) assertTrue("$animal: left ear $left", left > 25) // the calico's left ear is brown
            assertTrue("$animal: right ear $right", right > 25)
        }
    }

    @Test fun noEarsSwingThroughTheHat() {
        for (animal in Animal.entries) for (reaction in Reaction.entries) {
            val brain = FriendBrain(Random(7))
            val rig = Rig().also { it.fit(look(animal)) }
            brain.play(reaction)
            repeat((reaction.seconds * 60).toInt()) {
                brain.update(1f / 60f)
                brain.apply(rig)
                for ((ear, inward) in listOf(Part.EAR_L to 1f, Part.EAR_R to -1f)) {
                    // a squash or stretch of the whole toy bends the angle a hair
                    val swung = inward * relativeRoll(rig, ear)
                    assertTrue("$animal $reaction: ear in by $swung", swung <= SantaFit.EAR_INWARD + .02f)
                }
            }
        }
    }

    /** The roll of an ear against the head it hangs from, read back from the solved matrices. */
    private fun relativeRoll(rig: Rig, ear: Int): Float {
        val h = Part.HEAD * 12
        val e = ear * 12
        fun dot(a: Int, b: Int) = (0..2).sumOf { (rig.world[h + it * 4 + a] * rig.world[e + it * 4 + b]).toDouble() }.toFloat()
        val xx = (0..2).sumOf { (rig.world[h + it * 4] * rig.world[h + it * 4]).toDouble() }.toFloat()
        val yy = (0..2).sumOf { (rig.world[h + it * 4 + 1] * rig.world[h + it * 4 + 1]).toDouble() }.toFloat()
        return kotlin.math.atan2(dot(1, 0) / yy, dot(0, 0) / xx)
    }

    @Test fun withoutTheHatTheEarsKeepTheirFullSwing() {
        val rig = Rig().also { it.fit(look(Animal.BUNNY)); it.fit(Look(Animal.BUNNY, green)) }
        rig[Part.EAR_L, Ch.RZ] = .6f
        rig.solve()
        assertEquals(.6f, relativeRoll(rig, Part.EAR_L), .01f)
        assertFalse(look(Animal.BUNNY).copy(keepHat = true).santaHat)
        assertFalse(Look(Animal.BUNNY, green, occasion = Occasion.HALLOWEEN).santaHat)
    }

    @Test fun theHatIsPartOfTheHeadAndFitsThePictureOnTheHomePage() {
        val bare = FriendModel(Look(Animal.SPROUT, green, keepHat = true, occasion = Occasion.FESTIVE)).build()
        val hatted = FriendModel(look(Animal.SPROUT)).build()
        for (part in 0 until Part.COUNT) if (part != Part.HEAD) {
            assertEquals("only the head gains anything", bare.surfaces(part).size, hatted.surfaces(part).size)
        }
        val top = hatted.surfaces(Part.HEAD).minOf { s -> s.vertices.minOf { it.y } }
        assertTrue("hat top $top", top > from + .05f && top < -1.05f)
    }

    private fun aqua(p: Int) = p != 0 && (p shr 16 and 255) < 120 && (p shr 8 and 255) > 120 && (p and 255) > 110 &&
        abs((p shr 8 and 255) - (p and 255)) < 60

    /** Aqua pixels of the headphones above the ears, where only the band can be. */
    private fun aquaIn(rgb: IntArray, from: Float, to: Float): Int {
        var n = 0
        for (y in row(from) until row(to)) for (x in 0 until side) if (aqua(rgb[y * side + x])) n++
        return n
    }

    private fun bandAbove(look: Look): Int {
        val rgb = render(look)
        var n = 0
        for (y in 0 until row(-.42f)) for (x in 0 until side) if (aqua(rgb[y * side + x])) n++
        return n
    }

    // The captain's report: with headphones on, the Christmas hat looked as if it went behind them, because the band over
    // the crown was drawn across the front of the hat. Then: "headphone -> strap under the hat". Under every hat the
    // strap is worn beneath it: not one of the hat's pixels changes, and the strap still shows between the cups and the hat.
    @Test fun underEveryHatTheStrapGoesBeneathItAndStillShows() {
        // the sports band and the flower crown ring the forehead, and the strap goes over them
        val hats = Hat.entries.filter { FriendDress.hatOn(Look(Animal.BUNNY, green, hat = it)) }.map { hat -> { a: Animal, phones: Boolean ->
            Look(a, green, accessory = if (phones) Accessory.HEADPHONES else Accessory.NONE, hat = hat) } } +
            { a: Animal, phones: Boolean -> Look(a, green, accessory = if (phones) Accessory.HEADPHONES else Accessory.NONE, occasion = Occasion.FESTIVE) }
        for (animal in listOf(Animal.BUNNY, Animal.CAT, Animal.WOLF, Animal.FOX)) {
            val bare = render(Look(animal, green))
            assertTrue("$animal: without a hat the band shows over the head", bandAbove(Look(animal, green, accessory = Accessory.HEADPHONES)) > 40)
            for (dressed in hats) {
                val alone = render(dressed(animal, false))
                val with = render(dressed(animal, true))
                val name = "$animal ${dressed(animal, false).let { if (it.occasion != null) "Christmas hat" else it.hat.label }}"
                // the hat is what differs from the bare Friend above the cups, leaving out fur a hat uncovers or moves
                var covered = 0
                for (y in 0 until row(-.2f)) for (x in 0 until side) {
                    val k = y * side + x
                    if (alone[k] != bare[k] && alone[k] != 0 && !fur(alone[k]) && aqua(with[k]) && !aqua(alone[k])) covered++
                }
                // a few at the brim's soft edge, where the strap goes in under it
                assertTrue("$name: the strap is drawn over the hat in $covered pixels", covered <= 30)
                val strap = aquaIn(with, -.42f, -.16f) - aquaIn(alone, -.42f, -.16f)
                assertTrue("$name: the strap does not show beside the hat ($strap)", strap > 60)
            }
        }
    }
}
