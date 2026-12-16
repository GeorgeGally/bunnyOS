package com.bunnyos.ootd

import android.content.Context
import java.io.File

/** A saved outfit of the day. `backdrop` picks the pastel card behind its thumbnail. */
data class Saved(val id: Long, val outfit: Outfit, val backdrop: Int)

/**
 * Everything lives in the app's private folder: the look she is wearing, and the closet.
 * No network, no accounts, nothing shared; allowBackup is off in the manifest too.
 */
class Store(context: Context) {
    private val dir = File(context.filesDir, "ootd").apply { mkdirs() }
    private val currentFile = File(dir, "current.json")
    private val closetFile = File(dir, "closet.json")

    fun loadCurrent(): Outfit? = runCatching { Outfit.fromJson(Json.parse(currentFile.readText())) }.getOrNull()

    fun saveCurrent(o: Outfit) = write(currentFile, Json.write(o.toJson()))

    fun closet(): List<Saved> = runCatching {
        Json.parse(closetFile.readText()).list().map {
            val m = it.obj()
            Saved((m["id"] as Number).toLong(), Outfit.fromJson(m["outfit"]), m["backdrop"].int())
        }
    }.getOrDefault(emptyList())

    private fun writeCloset(all: List<Saved>) = write(
        closetFile,
        Json.write(all.map { mapOf("id" to it.id, "outfit" to it.outfit.toJson(), "backdrop" to it.backdrop) }),
    )

    fun add(o: Outfit, now: Long = System.currentTimeMillis()): Saved {
        val all = closet()
        val saved = Saved(now, o, (all.size + 1) % BACKDROPS)
        // newest first; a shelf holds 24, the oldest look makes room
        val next = (listOf(saved) + all).take(MAX_LOOKS)
        // Clean up thumbnails left by older builds when their outfits leave the shelf.
        (all + saved).filter { s -> next.none { it.id == s.id } }.forEach { File(dir, "thumb_${it.id}.webp").delete() }
        writeCloset(next)
        return saved
    }

    fun remove(id: Long) {
        writeCloset(closet().filter { it.id != id })
        File(dir, "thumb_$id.webp").delete()
    }

    private fun write(f: File, text: String) {
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(text)
        tmp.renameTo(f)
    }

    companion object {
        const val MAX_LOOKS = 24
        const val BACKDROPS = 6
    }
}
