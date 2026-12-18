package com.bunnyos.ootd

import com.bunnyos.steps.Reward

/** One item on the figure: which item, its two colours and its pattern (-1 = plain). */
data class Worn(val id: String, val main: Int, val trim: Int, val pattern: Int)

/** Everything that makes one look. Saving the outfit of the day stores exactly this. */
data class Outfit(
    val name: String,
    val hair: String,
    val hairColour: Int,
    val skin: Int,
    val face: String,
    val worn: Map<String, Worn>,
) {
    fun toJson(): Map<String, Any?> = mapOf(
        "name" to name, "hair" to hair, "hairColour" to hairColour.toHex(), "skin" to skin, "face" to face,
        "worn" to worn.mapValues { (_, w) ->
            mapOf("id" to w.id, "main" to w.main.toHex(), "trim" to w.trim.toHex(), "pattern" to w.pattern)
        },
    )

    companion object {
        fun fromJson(v: Any?): Outfit {
            val o = v.obj()
            return Outfit(
                name = o["name"].str(), hair = o["hair"].str(), hairColour = parseColour(o["hairColour"].str()),
                skin = o["skin"].int(), face = o["face"].str(),
                worn = o["worn"].obj().mapValues { (_, w) ->
                    val m = w.obj()
                    Worn(m["id"].str(), parseColour(m["main"].str()), parseColour(m["trim"].str()), m["pattern"].int())
                },
            )
        }
    }
}

/** One step in a category: a hair style, a face, an item, or "nothing". */
sealed interface Option {
    data object None : Option
    data class Hair(val id: String) : Option
    data class Face(val id: String) : Option
    data class Wear(val item: Item) : Option
}

/** One drawable layer of the figure, in paint order. */
data class Layer(val file: String, val z: Float, val tint: Int?, val pattern: Int)

/**
 * The rules of dressing: what each category offers, what stepping does, what hides what.
 * Pure Kotlin, no Android.
 */
class Wardrobe(val m: Manifest) {
    /** Slots that always hold something (a figure is never bare). */
    private val required = setOf("top", "bottom", "shoes")

    fun optionsFor(cat: Category): List<Option> = when (cat.slots.first()) {
        "hair" -> m.hairs.map { Option.Hair(it.id) }
        "face" -> m.faces.map { Option.Face(it.id) }
        else -> {
            val items = m.items.filter { it.slot in cat.slots }.map { Option.Wear(it) }
            if (cat.slots.any { it in required }) items else listOf(Option.None) + items
        }
    }

    /** Which slot a tap on the figure recolours for this category right now (null: nothing to colour). */
    fun activeSlot(cat: Category, o: Outfit): String? = when (cat.slots.first()) {
        "hair", "face" -> cat.slots.first()
        // The frontmost garment owns the arrows and colour controls, including older layered looks.
        else -> cat.slots.filter { it in o.worn }.maxByOrNull { m.item(o.worn.getValue(it).id).z }
    }

    fun indexOf(cat: Category, o: Outfit): Int {
        val opts = optionsFor(cat)
        val i = when (cat.slots.first()) {
            "hair" -> opts.indexOfFirst { (it as Option.Hair).id == o.hair }
            "face" -> opts.indexOfFirst { (it as Option.Face).id == o.face }
            else -> {
                val slot = activeSlot(cat, o)
                val id = slot?.let { o.worn[it]?.id }
                if (id == null) opts.indexOfFirst { it is Option.None } else opts.indexOfFirst { it is Option.Wear && it.item.id == id }
            }
        }
        return if (i < 0) 0 else i
    }

    /** Apply an option. `memory` remembers colours the child already chose for an item. */
    fun select(o: Outfit, cat: Category, opt: Option, memory: Map<String, Worn> = emptyMap()): Outfit = when (opt) {
        is Option.Hair -> o.copy(hair = opt.id)
        is Option.Face -> o.copy(face = opt.id)
        is Option.None -> o.copy(worn = o.worn - cat.slots.toSet())
        is Option.Wear -> {
            val w = memory[opt.item.id] ?: Worn(opt.item.id, opt.item.main, opt.item.trim, -1)
            // Keep the base shirt for the pinafore. A new Tops choice replaces either cover.
            val remaining = when (opt.item.slot) {
                "top", "dress", "outer" -> o.worn - "dress" - "outer"
                else -> o.worn
            }
            o.copy(worn = remaining + (opt.item.slot to w))
        }
    }

    fun step(o: Outfit, cat: Category, dir: Int, memory: Map<String, Worn> = emptyMap()): Outfit {
        val opts = optionsFor(cat)
        val n = opts.size
        val i = ((indexOf(cat, o) + dir) % n + n) % n
        return select(o, cat, opts[i], memory)
    }

    fun hiddenSlots(o: Outfit): Set<String> =
        o.worn.values.flatMap { m.itemOrNull(it.id)?.hides ?: emptyList() }.toSet()

    fun withMain(o: Outfit, slot: String, colour: Int): Outfit = when (slot) {
        "hair" -> o.copy(hairColour = colour)
        else -> o.worn[slot]?.let { o.copy(worn = o.worn + (slot to it.copy(main = colour))) } ?: o
    }

    fun withTrim(o: Outfit, slot: String, colour: Int): Outfit =
        o.worn[slot]?.let { o.copy(worn = o.worn + (slot to it.copy(trim = colour))) } ?: o

    fun withPattern(o: Outfit, slot: String, pattern: Int): Outfit =
        o.worn[slot]?.let { o.copy(worn = o.worn + (slot to it.copy(pattern = pattern))) } ?: o

    /**
     * Eight built-in characters, each its own name, hair, skin, face and complete outfit from the closet.
     * They never depend on saved data, so a cleared app still has the whole cast.
     * Wearing one becomes that character fully (name, skin, hair, face).
     */
    fun studioLooks(): List<Outfit> {
        fun look(name: String, hair: String, hairColour: Int, skin: Int, face: String, vararg parts: Triple<String, Int?, Int?>) =
            Outfit(name, hair, m.hairColours[hairColour], skin, face, parts.associate { (id, main, trim) ->
                val item = m.item(id)
                item.slot to Worn(id, main ?: item.main, trim ?: item.trim, -1)
            })
        fun p(id: String, main: Int? = null, trim: Int? = null) = Triple(id, main, trim)
        val sw = m.swatches
        return listOf(
            m.defaultLook,
            look("Daisy", "long", 3, 0, "dot",
                p("top_tee_01", sw[0]), p("bottom_trousers_wide_01"), p("shoes_sneakers_01"), p("clip_flower_01")),
            look("Maya", "braids", 1, 2, "wide",
                p("top_tee_01", sw[0], sw[5]), p("bottom_skirt_pleat_01"), p("dress_pinafore_01"),
                p("shoes_sneakers_01"), p("socks_striped_knee_01"), p("earrings_hoop_01")),
            look("Zuri", "long", 0, 2, "sleepy",
                p("top_tee_01", sw[0]), p("outer_cardigan_01"), p("bottom_skirt_pleat_01"),
                p("shoes_boots_chunky_01", sw[1], sw[8]), p("bag_bucket_01"), p("earrings_hoop_01")),
            look("Luna", "bob", 7, 1, "sleepy",
                p("top_hoodie_01", sw[6], sw[0]), p("bottom_trousers_wide_01", sw[1]),
                p("shoes_boots_chunky_01"), p("glasses_round_01")),
            look("Rosie", "braids", 4, 1, "dot",
                p("top_tee_01", sw[5], sw[0]), p("bottom_skirt_pleat_01", sw[8]), p("shoes_sneakers_01"),
                p("socks_striped_knee_01", sw[7]), p("clip_flower_01", sw[2], sw[5])),
            look("Kiki", "bob", 6, 0, "wide",
                p("top_hoodie_01", sw[9], sw[1]), p("bottom_trousers_wide_01", sw[0], sw[2]),
                p("shoes_sneakers_01", sw[3]), p("hat_cap_01", sw[3], sw[0]), p("bag_bucket_01", sw[5])),
            look("Nori", "long", 9, 1, "wide",
                p("top_hoodie_01", sw[1], sw[2]), p("dress_pinafore_01", sw[3], sw[0]), p("bottom_skirt_pleat_01"),
                p("shoes_boots_chunky_01", sw[0], sw[1]), p("glasses_square_01")),
        )
    }

    /**
     * Five more characters, each a prize for step badges ([Reward]): a sporty one first, an all-gold one last.
     * They are built from the closet's own pieces in colours and patterns the swatches do not offer.
     */
    fun rewardLooks(): List<Pair<Reward, Outfit>> {
        class Piece(val id: String, val main: Int? = null, val trim: Int? = null, val pattern: Int = -1)
        fun look(name: String, hair: String, hairColour: Int, skin: Int, face: String, vararg parts: Piece) =
            Outfit(name, hair, m.hairColours[hairColour], skin, face, parts.associate { p ->
                val item = m.item(p.id)
                item.slot to Worn(p.id, p.main ?: item.main, p.trim ?: item.trim, if (item.patternable) p.pattern else -1)
            })
        fun c(rgb: Int) = 0xFF000000.toInt() or rgb
        val stripes = m.patterns.indexOf("stripes")
        val dots = m.patterns.indexOf("dots")
        val hearts = m.patterns.indexOf("hearts")
        val flowers = m.patterns.indexOf("flowers")
        val white = c(0xFFFDF6)
        val navy = c(0x2B3A67)
        return listOf(
            Reward.SKYE to look("Skye", "long", 8, 1, "wide",
                Piece("top_tee_01", c(0x7CC6F2), white, stripes), Piece("bottom_trousers_wide_01", navy, white),
                Piece("shoes_sneakers_01", c(0xFFD84D), white), Piece("hat_cap_01", c(0x7CC6F2), white)),
            Reward.JUNO to look("Juno", "braids", 7, 2, "dot",
                Piece("top_hoodie_01", c(0xC3A6F2), c(0x58C7B5), dots), Piece("bottom_skirt_pleat_01", c(0x58C7B5), white),
                Piece("socks_striped_knee_01", c(0xC3A6F2), white), Piece("shoes_sneakers_01", c(0xFF7FB0), white),
                Piece("bag_bucket_01", c(0x58C7B5), c(0xC3A6F2))),
            Reward.PEPPER to look("Pepper", "bob", 4, 0, "sleepy",
                Piece("top_tee_01", white, c(0xE5484D)), Piece("dress_pinafore_01", c(0xE5484D), white, hearts),
                Piece("bottom_skirt_pleat_01", c(0xE5484D)), Piece("shoes_boots_chunky_01", c(0x3B2A2A), c(0xE5484D)),
                Piece("glasses_round_01", c(0x3B2A2A)), Piece("clip_flower_01", c(0xE5484D), c(0xFFD84D))),
            Reward.COMET to look("Comet", "long", 6, 1, "wide",
                Piece("top_hoodie_01", navy, c(0xFFD84D), dots), Piece("bottom_trousers_wide_01", c(0x3FB1AA), navy, stripes),
                Piece("shoes_boots_chunky_01", c(0xFFD84D), navy), Piece("glasses_square_01", c(0xFFD84D)),
                Piece("hat_cap_01", navy, c(0xFFD84D))),
            Reward.GOLDIE to look("Goldie", "braids", 3, 0, "dot",
                Piece("top_tee_01", white, c(0xF2B01E)), Piece("outer_cardigan_01", c(0xF7C948), white, flowers),
                Piece("bottom_skirt_pleat_01", c(0xF2B01E), white, stripes), Piece("shoes_boots_chunky_01", c(0xF7C948), white),
                Piece("earrings_hoop_01", c(0xF2B01E)), Piece("bag_bucket_01", c(0xF7C948), white),
                Piece("clip_flower_01", c(0xF7C948), white)),
        )
    }

    /** The layers to paint, back to front. */
    fun layers(o: Outfit): List<Layer> {
        val out = ArrayList<Layer>()
        val skin = m.skins[o.skin.coerceIn(0, m.skins.lastIndex)]
        val hair = m.hair(o.hair)
        hair.back?.let { out += Layer(it, hair.backZ.toFloat(), o.hairColour, -1) }
        out += Layer(m.bodyFile, m.bodyZ.toFloat(), skin, -1)
        out += Layer(m.headFile, m.headZ.toFloat(), skin, -1)
        val face = m.face(o.face)
        out += Layer(face.file, face.z.toFloat(), null, -1)
        hair.front?.let { out += Layer(it, hair.frontZ.toFloat(), o.hairColour, -1) }
        hair.trim?.let { out += Layer(it, hair.frontZ + 0.1f, hair.trimColour, -1) }
        val hidden = hiddenSlots(o)
        for ((slot, w) in o.worn) {
            if (slot in hidden) continue
            val it0 = m.itemOrNull(w.id) ?: continue
            out += Layer(it0.shade, it0.z.toFloat(), w.main, if (it0.patternable) w.pattern else -1)
            it0.trimFile?.let { t -> out += Layer(t, it0.z + 0.5f, w.trim, -1) }
        }
        return out.sortedBy { it.z }
    }
}
