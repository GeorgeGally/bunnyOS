package com.bunnyos.friends

import com.bunnyos.Accent
import com.bunnyos.steps.Reward

internal enum class Animal(val label: String) {
    BUNNY("Bunny"), HOPPER("Hopper"), CAT("Cat"), BEAR("Bear"), WOLF("Wolf"), CUB("Mouse"),
    CALICO("Calico"), PEAR("Hamster"), SPROUT("Sprout"), FOX("Fox"),
}

/** [reward]: a step reward, locked until its badges are earned. */
internal enum class Accessory(val label: String, val reward: Reward? = null) {
    NONE("None"), BOW("Bow"), DAISY("Daisy"), BELL("Bell"), SCARF("Scarf"),
    HEADPHONES("Headphones"), WINGS("Wings"), CHERRIES("Cherries"), SATCHEL("Satchel"),
    BOW_TIE("Bow tie"), CAMERA("Camera"), RAINBOW("Rainbow"),
    STAR_MEDAL("Star medal", Reward.STAR_MEDAL), BALLOON("Balloon", Reward.BALLOON), HERO_CAPE("Hero cape", Reward.HERO_CAPE),
}

internal enum class Hat(val label: String, val reward: Reward? = null) {
    NONE("None"), CAP("Baseball cap"), BEANIE("Beanie"), CHEF("Chef hat"), BERET("Beret"),
    SUN("Sun hat"), CROWN("Crown"), PARTY("Party hat"), BUCKET("Bucket hat"),
    WITCH("Witch hat"), SAILOR("Sailor hat"), TOP_HAT("Top hat"),
    SPORT_BAND("Sports band", Reward.SPORT_BAND), FLOWER_CROWN("Flower crown", Reward.FLOWER_CROWN),
}

internal enum class Glasses(val label: String, val reward: Reward? = null) {
    NONE("None"), GLASSES("Round glasses"), SQUARE("Square glasses"), HEART("Heart glasses"),
    OVAL("Oval glasses"), AVIATOR("Aviators"), SUNGLASSES("Sunglasses"), STAR("Star glasses"),
    CAT_EYE("Cat eyes"), GOGGLES("Goggles"), HEX("Hexagonal glasses"), VISOR("Visor"),
    THREE_D("3D glasses", Reward.THREE_D),
}

internal enum class Picker(val label: String, val count: Int, val removable: Boolean = false) {
    FRIEND("Character", Animal.entries.size),
    /** The one system colour; choosing it dresses the Friend and the whole app. */
    COLOR("Colour", Accent.choices.size),
    HAT("Hat", Hat.entries.size, true),
    EXTRA("Accessory", Accessory.entries.size, true),
    GLASSES("Glasses", Glasses.entries.size, true);

    // The crown can scroll through None. On the ring, tapping a worn item removes it.
    val ringIndices = (if (removable) 1 else 0) until count

    /** The step reward behind choice [index], or null when it was always free. */
    fun reward(index: Int): Reward? = when (this) {
        HAT -> Hat.entries[index].reward
        EXTRA -> Accessory.entries[index].reward
        GLASSES -> Glasses.entries[index].reward
        FRIEND, COLOR -> null
    }

    fun open(index: Int, unlocked: Set<Reward>): Boolean = reward(index)?.let { it in unlocked } ?: true
}

internal data class Look(
    val animal: Animal,
    /** The system colour, as RGB. Not stored: every Friend wears the one colour. */
    val fur: Int,
    val accessory: Accessory = Accessory.NONE,
    val hat: Hat = Hat.NONE,
    val glasses: Glasses = Glasses.NONE,
    /** A special day the home Friend is dressed for. Never stored: it comes and goes with the date. */
    val occasion: com.bunnyos.occasions.Occasion? = null,
    /** The child chose a hat of her own today, so the occasion leaves the head alone. */
    val keepHat: Boolean = false,
) {
    /** The Christmas hat is on: the whole of December up to Boxing Day, unless she kept a hat of her own. */
    val santaHat get() = !keepHat && (occasion == com.bunnyos.occasions.Occasion.FESTIVE || occasion == com.bunnyos.occasions.Occasion.CHRISTMAS)
}

/** Things worn or held right where a medal hangs. */
internal val overTheTummy = setOf(Accessory.CAMERA, Accessory.BELL, Accessory.SATCHEL, Accessory.STAR_MEDAL)

/** This outfit with the tummy clear for a medal: whatever is worn or held there is put aside, the rest stays. */
internal fun Look.clearForMedal(): Look =
    if (accessory in overTheTummy) copy(accessory = Accessory.NONE) else this

/** Switching animals brings back each one's outfit. Only the looks and current animal persist. */
internal data class Wardrobe(val current: Animal, val looks: Map<Animal, Look>) {
    val look get() = looks.getValue(current).copy(fur = com.bunnyos.Candy.behind(Accent.base) and 0xFFFFFF)

    fun selected(picker: Picker): Int = when (picker) {
        Picker.FRIEND -> current.ordinal
        Picker.COLOR -> Accent.choices.indexOf(Accent.base)
        Picker.EXTRA -> look.accessory.ordinal
        Picker.HAT -> look.hat.ordinal
        Picker.GLASSES -> look.glasses.ordinal
    }

    /** The crown passes over rewards that are still locked. */
    fun step(picker: Picker, direction: Int, unlocked: Set<Reward> = Reward.entries.toSet()): Wardrobe {
        var index = selected(picker)
        repeat(picker.count) {
            index = (index + direction).mod(picker.count)
            if (picker.open(index, unlocked)) return choose(picker, index)
        }
        return this
    }

    fun tap(picker: Picker, index: Int, unlocked: Set<Reward> = Reward.entries.toSet()): Wardrobe {
        if (!picker.open(index, unlocked)) return this
        val remove = picker.removable && selected(picker) == index
        return choose(picker, if (remove) 0 else index)
    }

    private fun choose(picker: Picker, index: Int): Wardrobe {
        val next = when (picker) {
            Picker.FRIEND -> return copy(current = Animal.entries[index])
            Picker.COLOR -> return this
            Picker.EXTRA -> look.copy(accessory = Accessory.entries[index])
            Picker.HAT -> look.copy(hat = Hat.entries[index])
            Picker.GLASSES -> look.copy(glasses = Glasses.entries[index])
        }
        return wearing(next)
    }

    /** Keeps [next] as the current Friend's outfit; the colour is never stored per Friend. */
    fun wearing(next: Look) = copy(looks = looks + (current to next.copy(fur = 0)))

    fun save(put: (String, String) -> Unit) {
        put("current", current.name)
        for ((animal, outfit) in looks) {
            put("$animal.extra", outfit.accessory.name)
            put("$animal.hat", outfit.hat.name)
            put("$animal.glasses", outfit.glasses.name)
        }
    }

    companion object {
        fun load(get: (String) -> String?) = Wardrobe(
            get("current").let { name -> Animal.entries.find { it.name == name } ?: Animal.BUNNY },
            Animal.entries.associateWith { animal ->
                val extra = get("$animal.extra")
                // Older outfits stored crowns, top hats and both pairs of glasses as extras.
                val hat = get("$animal.hat") ?: when (extra) {
                    "TOP_HAT", "CROWN" -> extra
                    else -> if (animal == Animal.CALICO && extra != "HEADPHONES") "BEANIE" else null
                }
                val glasses = get("$animal.glasses") ?: extra
                Look(
                    animal,
                    0,
                    Accessory.entries.find { it.name == extra } ?: Accessory.NONE,
                    Hat.entries.find { it.name == hat } ?: Hat.NONE,
                    Glasses.entries.find { it.name == glasses } ?: Glasses.NONE,
                )
            },
        )
    }
}
