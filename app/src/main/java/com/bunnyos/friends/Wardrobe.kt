package com.bunnyos.friends

internal enum class Coat(val label: String, val rgb: Int) {
    SORBET("Sorbet", 0x86e8cd), ROSE("Rose", 0xff9ebf), PEACH("Peach", 0xffb388),
    HONEY("Honey", 0xffd36c), MINT("Mint", 0x7cdec3), SKY("Sky", 0x85ceff),
    LILAC("Lilac", 0xc3a3fa), COCOA("Cocoa", 0xbe896e), CORAL("Coral", 0xff5946),
    VANILLA("Vanilla", 0xffdbad), SLATE("Slate", 0x749bbb),
}

internal enum class Animal(val label: String, val defaultCoat: Coat) {
    BUNNY("Bunny", Coat.SORBET), CAT("Cat", Coat.ROSE), BEAR("Bear", Coat.SKY),
    WOLF("Wolf", Coat.SLATE), CUB("Cub", Coat.VANILLA), CALICO("Calico", Coat.PEACH),
    PEAR("Pear bear", Coat.LILAC), SPROUT("Sprout", Coat.CORAL), FOX("Fox", Coat.LILAC),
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
    HAT("Hat", Hat.entries.size, true),
    FRIEND("Character", Animal.entries.size),
    COAT("Color", Coat.entries.size),
    EXTRA("Accessory", Accessory.entries.size, true),
    GLASSES("Glasses", Glasses.entries.size, true);

    // The crown can scroll through None. On the ring, tapping a worn item removes it.
    val ringIndices = (if (removable) 1 else 0) until count
}

internal data class Look(
    val animal: Animal,
    val coat: Coat,
    val accessory: Accessory = Accessory.NONE,
    val hat: Hat = Hat.NONE,
    val glasses: Glasses = Glasses.NONE,
)

/** Switching animals brings back each one's outfit. Only the looks and current animal persist. */
internal data class Wardrobe(val current: Animal, val looks: Map<Animal, Look>) {
    val look get() = looks.getValue(current)

    fun selected(picker: Picker): Int = when (picker) {
        Picker.FRIEND -> current.ordinal
        Picker.COAT -> look.coat.ordinal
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
            Picker.COAT -> look.copy(coat = Coat.entries[index])
            Picker.EXTRA -> look.copy(accessory = Accessory.entries[index])
            Picker.HAT -> look.copy(hat = Hat.entries[index])
            Picker.GLASSES -> look.copy(glasses = Glasses.entries[index])
        }
        return copy(looks = looks + (current to next))
    }

    fun save(put: (String, String) -> Unit) {
        put("current", current.name)
        for ((animal, outfit) in looks) {
            put("$animal.coat", outfit.coat.name)
            put("$animal.extra", outfit.accessory.name)
            put("$animal.hat", outfit.hat.name)
            put("$animal.glasses", outfit.glasses.name)
        }
    }

    companion object {
        fun load(get: (String) -> String?) = Wardrobe(
            get("current").let { name -> Animal.entries.find { it.name == name } ?: Animal.BUNNY },
            Animal.entries.associateWith { animal ->
                val coat = get("$animal.coat")
                val extra = get("$animal.extra")
                // Older outfits stored crowns, top hats and both pairs of glasses as extras.
                val hat = get("$animal.hat") ?: when (extra) {
                    "TOP_HAT", "CROWN" -> extra
                    else -> if (animal == Animal.CALICO && extra != "HEADPHONES") "BEANIE" else null
                }
                val glasses = get("$animal.glasses") ?: extra
                Look(
                    animal,
                    Coat.entries.find { it.name == coat } ?: animal.defaultCoat,
                    Accessory.entries.find { it.name == extra } ?: Accessory.NONE,
                    Hat.entries.find { it.name == hat } ?: Hat.NONE,
                    Glasses.entries.find { it.name == glasses } ?: Glasses.NONE,
                )
            },
        )
    }
}
