package com.bunnyos.ootd

/** Colours are ARGB ints everywhere in the model; the manifest stores "#RRGGBB". */
fun parseColour(hex: String): Int = 0xFF000000.toInt() or hex.removePrefix("#").toInt(16)

fun Int.toHex(): String = "#%06X".format(this and 0xFFFFFF)

class Item(
    val id: String,
    val slot: String,
    val z: Int,
    val tints: Int,
    val main: Int,
    val trim: Int,
    val patternable: Boolean,
    val hides: List<String>,
    val shade: String,
    val trimFile: String?,
    /** Alpha box [x0, y0, x1, y1] in canvas pixels, for thumbnails. */
    val bounds: IntArray,
)

class HairStyle(
    val id: String,
    val backZ: Int,
    val frontZ: Int,
    val back: String?,
    val front: String?,
    val trim: String?,
    val trimColour: Int,
)

class Face(val id: String, val file: String, val z: Int)

class Category(val id: String, val icon: String, val slots: List<String>)

internal const val REST_ANGLE = 10

/** What `art/bake.py` writes to assets/ootd/items.json. */
class Manifest(
    val angles: List<Int>,
    val origins: Map<String, Pair<Int, Int>>,
    val canvasW: Int,
    val canvasH: Int,
    val swatches: IntArray,
    val hairColours: IntArray,
    val skins: IntArray,
    val patterns: List<String>,
    val items: List<Item>,
    val hairs: List<HairStyle>,
    val faces: List<Face>,
    val bodyFile: String,
    val bodyZ: Int,
    val headFile: String,
    val headZ: Int,
    val categories: List<Category>,
    val defaultLook: Outfit,
) {
    fun viewFile(file: String, angle: Int) = if (angle == 0) file else "turn/$angle/$file"
    fun item(id: String): Item = items.first { it.id == id }
    fun itemOrNull(id: String): Item? = items.firstOrNull { it.id == id }
    fun hair(id: String): HairStyle = hairs.first { it.id == id }
    fun face(id: String): Face = faces.first { it.id == id }

    companion object {
        fun parse(text: String): Manifest {
            val m = Json.parse(text).obj()
            val sw = m["swatches"].obj()
            fun cols(k: String) = sw[k].list().map { parseColour(it.str()) }.toIntArray()
            val items = m["items"].list().map {
                val o = it.obj()
                Item(
                    id = o["id"].str(), slot = o["slot"].str(), z = o["z"].int(),
                    tints = o["tints"].list().size,
                    main = parseColour(o["main"].str()), trim = parseColour(o["trim"].str()),
                    patternable = o["patternable"].bool(),
                    hides = o["hides"].list().map { h -> h.str() },
                    shade = o["shade"].str(), trimFile = o["trimFile"] as String?,
                    bounds = o["bounds"].list().map { b -> b.int() }.toIntArray(),
                )
            }
            val hairs = m["hair"].list().map {
                val o = it.obj()
                HairStyle(
                    o["id"].str(), o["backZ"].int(), o["frontZ"].int(), o["back"] as String?, o["front"] as String?,
                    o["trim"] as String?, (o["trimColour"] as String?)?.let(::parseColour) ?: 0,
                )
            }
            val faces = m["faces"].list().map { Face(it.obj()["id"].str(), it.obj()["file"].str(), it.obj()["z"].int()) }
            val cats = m["categories"].list().map {
                val o = it.obj()
                Category(o["id"].str(), o["icon"].str(), o["slots"].list().map { s -> s.str() })
            }
            val look = m["look"].obj()
            val hairColour = cols("hair")[look["hairColour"].int()]
            val default = Outfit(
                name = look["name"].str(), hair = look["hair"].str(), hairColour = hairColour,
                skin = look["skin"].int(), face = look["face"].str(),
                worn = look["wear"].list().map { it.str() }.associate { id ->
                    val it0 = items.first { i -> i.id == id }
                    it0.slot to Worn(id, it0.main, it0.trim, -1)
                },
            )
            return Manifest(
                m["angles"].list().map { it.int() },
                m["origins"].obj().mapValues { (_, v) -> v.list().let { it[0].int() to it[1].int() } },
                m["canvas"].obj()["w"].int(), m["canvas"].obj()["h"].int(),
                cols("main"), cols("hair"), cols("skin"),
                m["patterns"].list().map { it.str() },
                items, hairs, faces,
                m["body"].obj()["file"].str(), m["body"].obj()["z"].int(),
                m["head"].obj()["file"].str(), m["head"].obj()["z"].int(),
                cats, default,
            )
        }
    }
}
