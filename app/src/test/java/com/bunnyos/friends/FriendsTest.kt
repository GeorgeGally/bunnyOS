package com.bunnyos.friends

import com.bunnyos.Accent
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.PI

class FriendsTest {
    // the Friend wears the candy that goes with the system colour
    private val FUR = com.bunnyos.Candy.behind(Accent.DEFAULT) and 0xFFFFFF
    private val initial = Wardrobe.load { null }

    @Test fun everyPickerWrapsInBothDirections() {
        for ((picker, count) in listOf(
            Picker.FRIEND to Animal.entries.size,
            Picker.EXTRA to Accessory.entries.size,
            Picker.HAT to Hat.entries.size,
            Picker.GLASSES to Glasses.entries.size,
        )) {
            val last = initial.step(picker, -1)
            assertNotEquals(initial.look, last.look)
            assertEquals(initial, last.step(picker, 1))
            var choice = initial
            repeat(count - 1) { choice = choice.step(picker, 1) }
            assertEquals(last, choice)
        }
    }

    @Test fun everyRingChoiceIsDirectlySelectableAndAccessoriesToggleOff() {
        // the colour is the whole system's, so it never goes through the wardrobe
        for (category in Picker.entries - Picker.COLOR) {
            for (i in category.ringIndices) {
                val changed = initial.tap(category, i)
                assertEquals(i, changed.selected(category))
                val repeated = changed.tap(category, i)
                assertEquals(if (category.removable) initial else changed, repeated)
            }
        }
        for ((category, size) in listOf(Picker.EXTRA to Accessory.entries.size, Picker.HAT to Hat.entries.size, Picker.GLASSES to Glasses.entries.size)) {
            assertEquals(size - 1, category.ringIndices.count())
            assertFalse(0 in category.ringIndices)
        }
    }

    @Test fun theRingShowsDistinctPortraitsAndAccessoryIcons() {
        val icons = mutableSetOf<Int>()
        val looks = Animal.entries.map { Look(it, FUR, Accessory.NONE) } +
            listOf(Picker.EXTRA, Picker.HAT, Picker.GLASSES).flatMap { category ->
                category.ringIndices.map { initial.tap(category, it).look }
            }
        for (look in looks) {
            val icon = FriendModel(look).iconMesh().thumbnail(112)
            assertTrue("Visible $look", icon.count { it != 0 } > 500)
            assertTrue("Distinct $look", icons.add(icon.contentHashCode()))
        }
    }

    @Test fun restoringAnOutfitKeepsTheOtherAnimalsIndependent() {
        val dressed = initial.step(Picker.EXTRA, 1)
        val cat = dressed.step(Picker.FRIEND, 2)
        assertEquals(Look(Animal.CAT, FUR, Accessory.NONE), cat.look)
        val prefs = mutableMapOf<String, String>()
        // with no step rewards earned, the crown goes back past them to the last free hat
        cat.step(Picker.HAT, -1, emptySet()).save { key, value -> prefs[key] = value }
        val restored = Wardrobe.load(prefs::get)
        assertEquals(Look(Animal.CAT, FUR, hat = Hat.TOP_HAT), restored.look)
        assertEquals(dressed.look, restored.step(Picker.FRIEND, -2).look)
    }

    @Test fun oldSavedHatsAndGlassesMoveIntoTheirOwnSlots() {
        val old = mapOf("BUNNY.extra" to "CROWN", "BEAR.extra" to "TOP_HAT",
            "FOX.extra" to "GLASSES", "CALICO.extra" to "SUNGLASSES", "WOLF.extra" to "CHERRIES")
        val loaded = Wardrobe.load(old::get)
        assertEquals(Hat.CROWN, loaded.look.hat)
        assertEquals(Hat.TOP_HAT, loaded.looks.getValue(Animal.BEAR).hat)
        assertEquals(Glasses.GLASSES, loaded.looks.getValue(Animal.FOX).glasses)
        assertEquals(Glasses.SUNGLASSES, loaded.looks.getValue(Animal.CALICO).glasses)
        assertEquals(Hat.BEANIE, loaded.looks.getValue(Animal.CALICO).hat)
        assertEquals(Accessory.NONE, loaded.look.accessory)
        assertEquals(Accessory.CHERRIES, loaded.looks.getValue(Animal.WOLF).accessory)
        val prefs = old.toMutableMap()
        val removed = loaded.tap(Picker.HAT, Hat.CROWN.ordinal)
        removed.save { key, value -> prefs[key] = value }
        assertEquals(removed, Wardrobe.load(prefs::get))
    }

    @Test fun hatGlassesAndAccessoryCanBeWornAndRemovedIndependently() {
        val outfit = initial.tap(Picker.HAT, Hat.CAP.ordinal).tap(Picker.GLASSES, Glasses.STAR.ordinal)
            .tap(Picker.EXTRA, Accessory.SCARF.ordinal)
        val look = initial.look.copy(hat = Hat.CAP, glasses = Glasses.STAR, accessory = Accessory.SCARF)
        assertEquals(look, outfit.look)
        assertEquals(look.copy(hat = Hat.NONE), outfit.tap(Picker.HAT, Hat.CAP.ordinal).look)
        assertEquals(look.copy(glasses = Glasses.NONE), outfit.tap(Picker.GLASSES, Glasses.STAR.ordinal).look)
        assertEquals(look.copy(accessory = Accessory.NONE), outfit.tap(Picker.EXTRA, Accessory.SCARF.ordinal).look)
        val saved = mutableMapOf<String, String>()
        outfit.save { key, value -> saved[key] = value }
        assertEquals(outfit, Wardrobe.load(saved::get))
    }

    @Test fun unknownOptionsFallBackWithoutDiscardingValidChoices() {
        val prefs = mapOf("current" to "UNKNOWN", "BUNNY.coat" to "OLD", "BUNNY.extra" to "BOW")
        assertEquals(Look(Animal.BUNNY, FUR, Accessory.BOW), Wardrobe.load(prefs::get).look)
    }

    @Test fun everyCharacterHasDistinctColourChoices() {
        val pixels = IntArray(128 * 128)
        val depth = FloatArray(pixels.size)
        for (animal in Animal.entries) {
            val images = mutableSetOf<Int>()
            for (colour in Accent.choices) {
                val mesh = FriendModel(Look(animal, colour and 0xFFFFFF, Accessory.NONE)).build()
                mesh.render(0f, 128, pixels, depth)
                assertTrue("Distinct ${Accent.nameOf(colour)} on $animal", images.add(pixels.contentHashCode()))
            }
        }
    }

    @Test fun everyOldFriendColourIsASystemColour() {
        val old = listOf("SORBET", "ROSE", "PEACH", "HONEY", "MINT", "SKY", "LILAC", "COCOA", "CORAL", "VANILLA", "SLATE")
        for (name in old) {
            val colour = Accent.fromFriendColour("BUNNY", name)
            assertNotNull(name, colour)
            assertTrue(name, colour in Accent.choices.toList())
        }
        assertEquals(Accent.choices.size, Accent.choices.toSet().size)
    }

    @Test fun aSavedFriendColourBecomesTheSystemColour() {
        // Cocoa, a brown, was retired: a Friend saved in it moves to Cherry, which took its place
        assertEquals(Accent.CHERRY, Accent.fromFriendColour("CAT", "COCOA"))
        assertEquals(Accent.CHERRY, Accent.snap(0xFFBE896E.toInt()))
        assertEquals(Accent.ROSE, Accent.fromFriendColour("CAT", null))
        assertNull(Accent.fromFriendColour(null, null))
    }

    @Test fun changingFriendsOrAccessoriesPreservesScaleAndBaseline() {
        val size = 256
        val pixels = IntArray(size * size)
        val depth = FloatArray(pixels.size)
        fun render(look: Look) {
            FriendModel(look).build().render(0f, size, pixels, depth)
        }
        fun widthAt(row: Int) = (0 until size).count { pixels[row * size + it] != 0 }
        fun top() = pixels.indexOfFirst { it != 0 } / size
        fun feet() = (size * 9 / 10 until size).map { widthAt(it) }

        render(initial.look)
        val hairline = top()
        val faceWidth = widthAt(size / 3)
        val footprint = feet()
        // The headphones extend past both cheeks. Compare that silhouette across animals too.
        render(initial.look.copy(accessory = Accessory.HEADPHONES))
        val headphoneWidth = widthAt(size / 3)
        assertTrue(headphoneWidth > faceWidth)
        val looks = Animal.entries.flatMap { animal ->
            Accessory.entries.map { Look(animal, FUR, it) } +
                Hat.entries.map { Look(animal, FUR, hat = it) }
        }
        for (look in looks) {
            render(look)
            // Pitch can move a hat tip by a pixel or two. The head and feet stay fixed.
            assertEquals("Height of $look", hairline.toDouble(), top().toDouble(), 2.0)
            val expected = if (look.accessory == Accessory.HEADPHONES) headphoneWidth else faceWidth
            // the balloon floats beside the head on its string, so it widens that row without moving the head
            if (look.accessory == Accessory.BALLOON) assertTrue("Head width of $look", widthAt(size / 3) > faceWidth)
            else assertEquals("Head width of $look", expected, widthAt(size / 3))
            assertEquals("Foot position of $look", footprint, feet())
        }
    }

    @Test fun eachPairOfGlassesIsVisibleWithAHatAndAccessory() {
        val size = 128
        val rgb = IntArray(size * size)
        val z = FloatArray(rgb.size)
        for (animal in Animal.entries) {
            val images = mutableSetOf<Int>()
            val look = Look(animal, FUR, Accessory.SCARF, Hat.CROWN)
            for (style in Glasses.entries) {
                val model = FriendModel(look.copy(glasses = style)).build()
                model.render(0f, size, rgb, z)
                assertTrue("Visible $style on $animal", images.add(rgb.contentHashCode()))
            }
        }
    }

    @Test fun figuresStayInsideTheFrameAndLookDifferentAsTheyTurn() {
        val size = 128
        val pixels = IntArray(size * size)
        val depth = FloatArray(pixels.size)
        for (animal in Animal.entries) {
            val fronts = mutableSetOf<Int>()
            for (extra in Accessory.entries) {
                val model = FriendModel(Look(animal, FUR, extra)).build()
                val angles = mutableSetOf<Int>()
                for (i in 0..7) {
                    model.render((i * PI / 4).toFloat(), size, pixels, depth)
                    assertTrue(pixels.count { it != 0 } > pixels.size / 8)
                    for (j in 0 until size) {
                        assertEquals(0, pixels[j])
                        assertEquals(0, pixels[pixels.lastIndex - j])
                        assertEquals(0, pixels[j * size])
                        assertEquals(0, pixels[j * size + size - 1])
                    }
                    val hash = pixels.contentHashCode()
                    assertTrue("View $i of $animal with $extra", angles.add(hash))
                    if (i == 0) assertTrue("Visible $extra on $animal", fronts.add(hash))
                }
            }
        }
    }
}
