package com.bunnyos.ootd

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private val assets = File("src/main/assets/ootd")
private fun manifest() = Manifest.parse(File(assets, "items.json").readText())

class ManifestTest {
    @Test fun the_wardrobe_keeps_every_first_piece_and_has_grown() {
        val m = manifest()
        val first = listOf("top_hoodie_01", "outer_cardigan_01", "top_tee_01", "dress_pinafore_01", "bottom_skirt_pleat_01",
            "bottom_trousers_wide_01", "shoes_boots_chunky_01", "shoes_sneakers_01", "socks_striped_knee_01", "glasses_round_01",
            "glasses_square_01", "glasses_cat_01", "bag_bucket_01", "hat_cap_01", "earrings_hoop_01", "clip_flower_01")
        assertEquals(first, m.items.take(16).map { it.id })
        assertTrue(m.items.size > 16)
        assertEquals(listOf("bob", "long", "braids"), m.hairs.take(3).map { it.id })
        assertEquals(3, m.faces.size)
        assertEquals(3, m.skins.size)
        assertEquals(10, m.swatches.size)
        assertEquals(10, m.hairColours.size)
    }

    @Test fun every_file_the_manifest_names_exists() {
        val m = manifest()
        val files = buildList {
            add(m.bodyFile); add(m.headFile)
            m.faces.forEach { add(it.file) }
            m.hairs.forEach { h -> listOfNotNull(h.back, h.front, h.trim).forEach { add(it) } }
            m.items.forEach { i -> add(i.shade); i.trimFile?.let { add(it) } }
        }
        assertEquals((-20..20 step 5).toList(), m.angles)
        assertTrue(REST_ANGLE in m.angles)
        for (angle in m.angles) for (layer in files) {
            val file = m.viewFile(layer, angle)
            assertTrue("missing $file", File(assets, file).length() > 0)
            val (x, y) = m.origins.getValue(file)
            assertTrue(file, x in 0 until m.canvasW && y in 0 until m.canvasH)
        }
    }

    @Test fun items_use_the_naming_scheme_and_known_slots() {
        val m = manifest()
        val slots = setOf("top", "dress", "outer", "bottom", "shoes", "socks", "glasses", "bag", "head", "earrings")
        m.items.forEach {
            assertTrue(it.id, Regex("[a-z]+_[a-z_]+_\\d\\d").matches(it.id))
            assertTrue(it.slot in slots)
            assertTrue(it.id.startsWith(it.slot.take(3)) || it.id.startsWith("hat") || it.id.startsWith("clip") || it.id.startsWith("earrings"))
        }
        // every slot a category names is a real slot; every item is reachable from some category
        m.categories.forEach { c -> c.slots.forEach { s -> assertTrue(s in slots || s == "hair" || s == "face") } }
        m.items.forEach { i -> assertTrue(i.id, m.categories.any { i.slot in it.slots }) }
    }

    @Test fun the_dress_covers_bottoms_and_the_jumper_covers_the_base_shirt() {
        val m = manifest()
        assertEquals(listOf("bottom"), m.item("dress_pinafore_01").hides)
        assertEquals(listOf("top"), m.item("outer_cardigan_01").hides)
        assertTrue(m.items.filter { it.slot !in setOf("dress", "outer") }.all { it.hides.isEmpty() })
    }

    @Test fun only_clothes_take_patterns() {
        val m = manifest()
        m.items.forEach { assertEquals(it.id, it.slot in setOf("top", "dress", "outer", "bottom"), it.patternable) }
    }

    @Test fun default_look_is_pim_in_hoodie_skirt_and_boots() {
        val look = manifest().defaultLook
        assertEquals("Pim", look.name)
        assertEquals(setOf("top", "bottom", "shoes", "earrings", "bag", "glasses"), look.worn.keys)
    }
}

class WardrobeTest {
    private val m = manifest()
    private val w = Wardrobe(m)
    private val tops = m.categories.first { it.id == "tops" }
    private val socks = m.categories.first { it.id == "socks" }
    private val hair = m.categories.first { it.id == "hair" }

    @Test fun eight_distinct_studio_characters_each_fully_dressed() {
        val looks = w.studioLooks()
        assertEquals(8, looks.size)
        assertEquals(8, looks.map { it.name }.toSet().size)
        assertEquals(8, looks.map { listOf(it.hair, it.hairColour, it.skin, it.face) }.toSet().size)
        assertEquals(setOf(0, 1, 2), looks.map { it.skin }.toSet())
        assertEquals("the studio looks use the first three styles", setOf("bob", "long", "braids"), looks.map { it.hair }.toSet())
        assertEquals(m.faces.map { it.id }.toSet(), looks.map { it.face }.toSet())
        looks.forEach { o ->
            assertTrue(o.name, o.worn.keys.containsAll(listOf("top", "bottom", "shoes")))
            assertTrue(o.name, o.worn.values.all { m.itemOrNull(it.id) != null })
            o.worn.forEach { (slot, wn) -> assertEquals(slot, m.item(wn.id).slot) }
            assertTrue(o.name, w.layers(o).isNotEmpty())
            assertEquals(o, Outfit.fromJson(Json.parse(Json.write(o.toJson()))))
        }
        assertEquals(m.defaultLook, looks.first())
    }

    @Test fun stepping_tops_goes_round_and_a_dress_goes_over_the_top() {
        var o = m.defaultLook
        assertEquals("top_hoodie_01", o.worn["top"]!!.id)
        o = w.step(o, tops, 1)
        assertEquals("outer_cardigan_01", o.worn["outer"]!!.id)
        o = w.step(o, tops, 1)
        assertNull(o.worn["outer"])
        assertEquals("top_tee_01", o.worn["top"]!!.id)
        o = w.step(o, tops, 1)
        assertEquals("dress_pinafore_01", o.worn["dress"]!!.id)
        assertEquals("top_tee_01", o.worn["top"]!!.id)
        // on round every piece and back to the hoodie, a dress always over a top
        val n = w.optionsFor(tops).size
        repeat(n - 3) {
            o = w.step(o, tops, 1)
            assertTrue(o.worn["top"] != null)
        }
        assertEquals("top_hoodie_01", o.worn["top"]!!.id)
        assertNull(o.worn["dress"])
    }

    @Test fun both_arrows_replace_a_saved_jumper_with_a_visible_top() {
        val jumper = Worn("outer_cardigan_01", parseColour("#DA6231"), parseColour("#FFF9E9"), 1)
        val tee = w.step(m.defaultLook, tops, 2)
        val saved = tee.copy(worn = tee.worn + ("outer" to jumper))
        val restored = Outfit.fromJson(Json.parse(Json.write(saved.toJson())))
        val memory = restored.worn.values.associateBy { it.id }
        assertEquals("outer", w.activeSlot(tops, restored))
        assertFalse(w.layers(restored).any { it.file == m.item("top_tee_01").shade })
        for ((dir, id) in listOf(-1 to "top_hoodie_01", 1 to "top_tee_01")) {
            val changed = w.step(restored, tops, dir, memory)
            assertEquals("top", w.activeSlot(tops, changed))
            assertNull(changed.worn["outer"])
            assertTrue(w.layers(changed).any { it.file == m.item(id).shade })
            assertFalse(w.layers(changed).any { it.file.contains("outer_cardigan") })
            assertEquals(jumper, w.step(changed, tops, -dir, memory).worn["outer"])
        }
    }

    @Test fun editing_a_layered_look_targets_the_visible_jumper() {
        val layered = w.step(m.defaultLook, tops, 1)
        val slot = w.activeSlot(tops, layered)!!
        val dyed = w.withPattern(w.withMain(layered, slot, parseColour("#0099CC")), slot, 2)
        assertEquals(m.defaultLook.worn["top"], dyed.worn["top"])
        val layer = w.layers(dyed).single { it.file == m.item("outer_cardigan_01").shade }
        assertEquals(parseColour("#0099CC"), layer.tint)
        assertEquals(2, layer.pattern)
    }

    @Test fun choosing_a_dress_or_jumper_clears_the_other_even_on_old_layered_looks() {
        val dress = w.step(m.defaultLook, tops, -1)
        val jumper = w.select(dress, tops, Option.Wear(m.item("outer_cardigan_01")))
        assertNull(jumper.worn["dress"])
        val old = dress.copy(worn = dress.worn + ("outer" to jumper.worn.getValue("outer")))
        assertEquals("outer", w.activeSlot(tops, old))
        val changed = w.select(old, tops, Option.Wear(m.item("dress_pinafore_01")))
        assertNull(changed.worn["outer"])
        assertEquals("dress", w.activeSlot(tops, changed))
        assertNotNull(changed.worn["top"])
    }

    @Test fun a_dress_covers_the_bottom_so_its_layers_leave_it_out() {
        var o = m.defaultLook
        val skirt = m.item("bottom_skirt_pleat_01").shade
        assertTrue(w.layers(o).any { it.file == skirt })
        o = w.step(o, tops, -1)
        assertEquals(setOf("bottom"), w.hiddenSlots(o))
        assertFalse(w.layers(o).any { it.file == skirt })
        // but the skirt is still remembered as worn, so it comes back with the next top
        assertNotNull(o.worn["bottom"])
    }

    @Test fun optional_categories_have_a_nothing_step_and_required_ones_do_not() {
        assertTrue(w.optionsFor(socks).first() is Option.None)
        assertTrue(w.optionsFor(tops).none { it is Option.None })
        assertTrue(w.optionsFor(m.categories.first { it.id == "shoes" }).none { it is Option.None })
        var o = m.defaultLook
        assertNull(o.worn["socks"])
        o = w.step(o, socks, 1)
        assertNotNull(o.worn["socks"])
        o = w.step(o, socks, 1)
        assertNull(o.worn["socks"])
    }

    @Test fun hair_and_faces_step_and_wrap() {
        var o = m.defaultLook
        repeat(m.hairs.size) { o = w.step(o, hair, 1) }
        assertEquals(m.defaultLook.hair, o.hair)
        o = w.step(o, hair, -1)
        assertEquals(m.hairs.last().id, o.hair)
    }

    @Test fun cap_and_flower_clip_share_one_head_slot() {
        val head = m.categories.first { it.id == "head" }
        var o = w.step(m.defaultLook, head, 1)
        assertEquals("hat_cap_01", o.worn["head"]!!.id)
        o = w.step(o, head, 1)
        assertEquals("clip_flower_01", o.worn["head"]!!.id)
    }

    @Test fun colours_chosen_for_an_item_come_back_when_she_steps_away_and_returns() {
        var o = m.defaultLook
        val pink = parseColour("#EE8FA7")
        o = w.withMain(o, "top", pink)
        o = w.withPattern(o, "top", 0)
        val memory = o.worn.values.associateBy { it.id }
        val away = w.step(o, tops, 1)
        val back = w.step(away, tops, -1, memory)
        assertEquals(pink, back.worn["top"]!!.main)
        assertEquals(0, back.worn["top"]!!.pattern)
    }

    @Test fun a_tap_on_the_figure_colours_the_dress_when_one_is_on_else_the_top() {
        var o = m.defaultLook
        assertEquals("top", w.activeSlot(tops, o))
        o = w.step(o, tops, -1)
        assertEquals("dress", w.activeSlot(tops, o))
        assertNull(w.activeSlot(socks, o))
    }

    @Test fun layers_paint_back_to_front_with_the_face_untinted() {
        val l = w.layers(m.defaultLook)
        assertEquals(l.sortedBy { it.z }, l)
        val face = l.first { it.file.contains("face_") }
        assertNull(face.tint)
        val body = l.indexOfFirst { it.file == m.bodyFile }
        val head = l.indexOfFirst { it.file == m.headFile }
        val top = l.indexOfFirst { it.file == m.item("top_hoodie_01").shade }
        assertTrue("body, then clothes, then head", body < top && top < head)
        assertEquals(m.skins[0], l[body].tint)
    }

    @Test fun trim_paints_just_above_its_own_shade() {
        val l = w.layers(m.defaultLook)
        val hoodie = m.item("top_hoodie_01")
        assertEquals(l.indexOfFirst { it.file == hoodie.shade } + 1, l.indexOfFirst { it.file == hoodie.trimFile })
    }

    @Test fun patterns_only_apply_to_patternable_items() {
        var o = w.withPattern(m.defaultLook, "shoes", 1)
        assertTrue(w.layers(o).none { it.pattern >= 0 })
        o = w.withPattern(m.defaultLook, "top", 1)
        assertEquals(1, w.layers(o).first { it.file == m.item("top_hoodie_01").shade }.pattern)
    }

    @Test fun outfits_survive_a_round_trip_through_json() {
        var o = m.defaultLook
        o = w.step(o, socks, 1)
        o = w.withMain(o, "top", parseColour("#B7A1DB")).copy(name = "Maya", skin = 2, face = "wide")
        assertEquals(o, Outfit.fromJson(Json.parse(Json.write(o.toJson()))))
    }
}

class JsonTest {
    @Test fun round_trip() {
        val v = mapOf("a" to listOf(1, 2.5, "x\"y\n", true, null), "b" to mapOf("c" to -3))
        val back = Json.parse(Json.write(v)).obj()
        assertEquals(listOf(1.0, 2.5, "x\"y\n", true, null), back["a"].list())
        assertEquals(-3, back["b"].obj()["c"].int())
    }

    @Test fun unicode_escapes() {
        assertEquals("é", Json.parse("\"\\u00e9\""))
    }
}

class TintTest {
    private fun px(a: Int, r: Int, g: Int, b: Int) = (a shl 24) or (r shl 16) or (g shl 8) or b

    @Test fun studio_reflections_remain_visible_on_black_and_keep_transparency() {
        val pixels = intArrayOf(0, px(128, 255, 255, 255), px(255, 64, 64, 64))
        Tint.apply(pixels, 3, 1, parseColour("#000000"), null, pixels, studio = true)
        assertEquals(0, pixels[0])
        assertEquals(128, pixels[1] ushr 24)
        assertTrue((pixels[1] and 255) > 100)
        assertEquals(0, pixels[2] and 255)
    }

    @Test fun a_white_shade_takes_the_colour_and_keeps_its_alpha() {
        val out = IntArray(2)
        Tint.apply(intArrayOf(px(255, 255, 255, 255), px(128, 255, 255, 255)), 2, 1, 0xFF336699.toInt(), null, out)
        assertEquals(px(255, 0x33, 0x66, 0x99), out[0])
        assertEquals(px(128, 0x33, 0x66, 0x99), out[1])
    }

    @Test fun shade_darkens_the_colour_and_empty_pixels_stay_empty() {
        val out = IntArray(2)
        Tint.apply(intArrayOf(px(255, 128, 128, 128), 0), 2, 1, 0xFFFFFFFF.toInt(), null, out)
        assertEquals(px(255, 128, 128, 128), out[0])
        assertEquals(0, out[1])
    }

    @Test fun a_pattern_lays_ink_between_colour_and_shade() {
        val tile = Patterns.tile("stripes")
        val w = 8
        val h = 28
        val white = IntArray(w * h) { px(255, 255, 255, 255) }
        val out = IntArray(w * h)
        val colour = 0xFF2F9C95.toInt()
        Tint.apply(white, w, h, colour, tile, out)
        assertEquals("top row is ink", Tint.ink(colour), out[0])
        assertEquals("last row is the plain colour", colour, out[(h - 1) * w])
    }

    @Test fun every_pattern_has_both_ink_and_plain_in_its_tile() {
        listOf("stripes", "dots", "hearts", "flowers").forEach {
            val t = Patterns.tile(it)
            val cov = t.data.map { b -> b.toInt() and 255 }
            assertTrue("$it has ink", cov.any { c -> c > 200 })
            assertTrue("$it has plain", cov.any { c -> c == 0 })
            val share = cov.count { c -> c > 127 } / cov.size.toDouble()
            assertTrue("$it covers a sensible share ($share)", share in 0.1..0.6)
        }
    }

    @Test fun ink_stays_visible_on_light_and_dark_colours() {
        assertEquals(0xFFFFF4DE.toInt(), Tint.ink(0xFF2F9C95.toInt()))
        assertEquals(0xFF8A5A4A.toInt(), Tint.ink(0xFFF4E9D3.toInt()))
    }
}

class RewardLooksTest {
    private val wardrobe = Wardrobe(manifest())

    @Test fun every_outfit_reward_has_one_look_built_from_the_closet() {
        val looks = wardrobe.rewardLooks()
        val outfits = com.bunnyos.steps.Reward.entries.filter { it.kind == com.bunnyos.steps.RewardKind.OUTFIT }
        assertEquals(outfits, looks.map { it.first })
        assertTrue(looks.size >= 4)
        for ((reward, look) in looks) {
            assertTrue(reward.name, reward.label.startsWith(look.name))
            // a whole figure: never bare, every piece real, each in its own slot
            assertTrue(look.worn.keys.containsAll(listOf("top", "bottom", "shoes")))
            for ((slot, worn) in look.worn) assertEquals(slot, wardrobe.m.item(worn.id).slot)
            assertTrue(wardrobe.layers(look).isNotEmpty())
        }
    }

    @Test fun reward_looks_are_new_characters_not_copies_of_the_studio_ones() {
        val studio = wardrobe.studioLooks()
        val rewards = wardrobe.rewardLooks().map { it.second }
        assertEquals(rewards.size, rewards.map { it.name }.toSet().size)
        assertTrue(rewards.none { r -> studio.any { it.name == r.name || it.worn == r.worn } })
        // patterns only where the piece can carry one
        for (look in rewards) for (worn in look.worn.values) {
            if (worn.pattern >= 0) assertTrue(worn.id, wardrobe.m.item(worn.id).patternable)
        }
    }
}
