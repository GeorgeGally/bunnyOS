package com.bunnyos.friends

import com.bunnyos.Accent

internal enum class Animal(val label: String) {
    BUNNY("Bunny"), HOPPER("Hopper"), CAT("Cat"), BEAR("Bear"), WOLF("Wolf"), CUB("Mouse"),
    CALICO("Calico"), PEAR("Hamster"), SPROUT("Sprout"), FOX("Fox"),
}

internal enum class Accessory(val label: String) {
    NONE("None"), BOW("Bow"), DAISY("Daisy"), BELL("Bell"), SCARF("Scarf"),
    HEADPHONES("Headphones"), WINGS("Wings"), CHERRIES("Cherries"), SATCHEL("Satchel"),
    BOW_TIE("Bow tie"), CAMERA("Camera"), RAINBOW("Rainbow"),
}

internal enum class Hat(val label: String) {
    NONE("None"), CAP("Baseball cap"), BEANIE("Beanie"), CHEF("Chef hat"), BERET("Beret"),
    SUN("Sun hat"), CROWN("Crown"), PARTY("Party hat"), BUCKET("Bucket hat"),
    WITCH("Witch hat"), SAILOR("Sailor hat"), TOP_HAT("Top hat"),
}

internal enum class Glasses(val label: String) {
    NONE("None"), GLASSES("Round glasses"), SQUARE("Square glasses"), HEART("Heart glasses"),
    OVAL("Oval glasses"), AVIATOR("Aviators"), SUNGLASSES("Sunglasses"), STAR("Star glasses"),
    CAT_EYE("Cat eyes"), GOGGLES("Goggles"), HEX("Hexagonal glasses"), VISOR("Visor"),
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
)

/** Switching animals brings back each one's outfit. Only the looks and current animal persist. */
internal data class Wardrobe(val current: Animal, val looks: Map<Animal, Look>) {
    val look get() = looks.getValue(current).copy(fur = Accent.base and 0xFFFFFF)

    fun selected(picker: Picker): Int = when (picker) {
        Picker.FRIEND -> current.ordinal
        Picker.COLOR -> Accent.choices.indexOf(Accent.base)
        Picker.EXTRA -> look.accessory.ordinal
        Picker.HAT -> look.hat.ordinal
        Picker.GLASSES -> look.glasses.ordinal
    }

    fun step(picker: Picker, direction: Int) =
        choose(picker, (selected(picker) + direction).mod(picker.count))

    fun tap(picker: Picker, index: Int): Wardrobe {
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
