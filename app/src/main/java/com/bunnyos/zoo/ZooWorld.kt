package com.bunnyos.zoo

import android.content.Context
import android.content.SharedPreferences
import android.content.res.AssetManager
import android.graphics.BitmapFactory
import android.media.AudioManager
import android.media.SoundPool
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import org.json.JSONObject
import java.util.Calendar

/** The Zoo game's state, shared by the page, the crown and the games stack. Created on first use. */
object ZooWorld {
    private var instance: Zoo? = null
    private var pics: Pictures? = null

    /** Its splash in the games stack is over. */
    var open by mutableStateOf(false)
        private set

    fun begin() { open = true }

    fun leave() { open = false }

    /** A crown detent or sideways swipe asking the page to slide to the next or previous animal. */
    var request by mutableStateOf(StepRequest(0, 0))
        private set

    fun zoo(context: Context): Zoo = instance ?: Zoo(
        context.applicationContext.getSharedPreferences("zoo", Context.MODE_PRIVATE),
        Sounds(context.applicationContext),
    ).also { instance = it }

    fun pictures(context: Context): Pictures = pics ?: Pictures(context.applicationContext.assets).also { pics = it }

    /** One step along the animals, +1 forward. */
    fun scroll(dir: Int) {
        request = StepRequest(request.seq + 1, dir)
    }
}

class StepRequest(val seq: Int, val by: Int)

/** The five pets, the one on screen, and what it is busy doing. */
class Zoo(private val store: SharedPreferences, private val sounds: Sounds) {
    private val saved = store.getString("pets", null)?.let(::JSONObject)
    private val pets = Animal.entries.associateWith { kind ->
        saved?.optJSONObject(kind.name)?.let { petFrom(kind, it) } ?: Pet(kind)
    }.toMutableMap()
    private var due = 0.0
    private var unsaved = 0.0

    var current by mutableStateOf(Animal.entries[store.getInt("current", 0).coerceIn(0, Animal.entries.size - 1)])
        private set

    /** Bumped on every change to a pet, so the screen reads it again. */
    var version by mutableIntStateOf(0)
        private set
    var doing by mutableStateOf<Seen?>(null)
        private set
    var startedAt by mutableLongStateOf(0L)
        private set

    val pet: Pet get() = pets.getValue(current)

    /** The animal `by` places along, going round. */
    fun along(by: Int): Animal = Animal.entries[Math.floorMod(current.ordinal + by, Animal.entries.size)]

    fun petOf(kind: Animal): Pet = pets.getValue(kind)

    /** Lives through the time the Zoo was away: needs keep changing while it is closed. */
    fun wake() {
        val at = store.getLong("at", 0L)
        val now = System.currentTimeMillis()
        if (at in 1 until now) pets.values.forEach { it.catchUp(at, now, ::hourAt) }
        due = 0.0
        version++
        save()
    }

    fun save() {
        val json = JSONObject()
        pets.forEach { (kind, pet) -> json.put(kind.name, pet.toJson()) }
        store.edit().putString("pets", json.toString()).putInt("current", current.ordinal).putLong("at", System.currentTimeMillis()).apply()
        unsaved = 0.0
    }

    fun step(by: Int) {
        current = along(by)
        doing = null
        save()
    }

    fun act(what: Act) {
        show(pet.act(what, System.currentTimeMillis()))
        version++
        save()
    }

    /** Picks up the one mess lying at [spot]. */
    fun scoop(spot: Int) {
        show(pet.scoop(spot, System.currentTimeMillis()))
        version++
        save()
    }

    /** Called often while the screen is on: needs move on once a second. */
    fun pass(seconds: Double) {
        due += seconds
        if (due >= 1.0) {
            val now = System.currentTimeMillis()
            val night = isNight(hourAt(now))
            for ((kind, pet) in pets) {
                val seen = pet.live(due / 3600, night, now)
                if (kind == current) show(seen)
                if (seen.isNotEmpty()) unsaved = SAVE_EVERY
            }
            unsaved += due
            due = 0.0
            version++
            if (unsaved >= SAVE_EVERY) save()
        }
        if (doing != null && System.currentTimeMillis() - startedAt > (if (doing == Seen.GROW) 4200 else 2600)) doing = null
    }

    /** The one thing worth showing out of what just happened: growing beats the care that caused it. */
    private fun show(seen: List<Seen>) {
        val next = listOf(Seen.GROW, Seen.FULL, Seen.SLEEPY, Seen.WASH, Seen.EAT, Seen.PLAY, Seen.LOVE, Seen.SCOOP, Seen.WAKE, Seen.SLEEP, Seen.POO)
            .firstOrNull { it in seen } ?: return
        doing = next
        startedAt = System.currentTimeMillis()
        when (next) {
            Seen.GROW, Seen.LOVE, Seen.WAKE -> current.name.lowercase()
            Seen.FULL, Seen.SLEEPY, Seen.POO -> "beep"
            Seen.SLEEP -> null
            else -> "beep2"
        }?.let(sounds::play)
    }

    private companion object {
        const val SAVE_EVERY = 10.0
    }
}

/** The original sounds. Silent when the watch is. */
class Sounds(context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val pool = SoundPool.Builder().setMaxStreams(2).build()
    private val ids = context.assets.list("zoo/sounds").orEmpty().associate { file ->
        file.removeSuffix(".wav") to context.assets.openFd("zoo/sounds/$file").use { pool.load(it, 1) }
    }

    fun play(name: String) {
        if (audio.ringerMode == AudioManager.RINGER_MODE_NORMAL) ids[name]?.let { pool.play(it, 0.7f, 0.7f, 1, 0, 1f) }
    }
}

/** The drawn animations, one clip decoded at a time. */
class Pictures(private val assets: AssetManager) {
    private fun load(path: String) = assets.open(path).use { BitmapFactory.decodeStream(it) }
    val land by lazy { Land(assets) }

    // Room for the animal on screen and the one on either side, so a slide never waits.
    private val clips = LruCache<String, List<ImageBitmap>>(6)

    fun clip(kind: Animal, name: String): List<ImageBitmap> {
        val path = "zoo/${kind.name.lowercase()}/$name"
        return clips.get(path) ?: List(assets.list(path).orEmpty().size) { load("$path/$it.webp").asImageBitmap() }.also { clips.put(path, it) }
    }
}

fun hourAt(time: Long): Int = Calendar.getInstance().apply { timeInMillis = time }.get(Calendar.HOUR_OF_DAY)

fun Pet.toJson(): JSONObject = JSONObject()
    .put("food", food).put("clean", clean).put("play", play).put("rest", rest).put("sleeping", sleeping)
    .put("mess", mess).put("messWait", messWait).put("careDays", careDays).put("day", day).put("cared", cared).put("wokeAt", wokeAt)

/** Reads a saved pet. An older save, from before the animals had needs, keeps its animal, its messes and how far it had grown. */
fun petFrom(kind: Animal, json: JSONObject): Pet {
    if (json.has("food")) return Pet(
        kind, json.getDouble("food"), json.getDouble("clean"), json.getDouble("play"), json.getDouble("rest"),
        json.optBoolean("sleeping"), json.optInt("mess") and firstSpots(SPOTS), json.optDouble("messWait", 0.0),
        json.optInt("careDays"), json.optLong("day"), json.optInt("cared"), json.optLong("wokeAt"),
    )
    // the first Zoo counted calories, happiness and age, and an animal could be lost; every one comes back well
    val poo = json.optInt("mess", -1).let { if (it < 0) json.optInt("poo") else it.countOneBits() }
    fun part(name: String, of: Double) = (json.optDouble(name, of / 2) / of).coerceIn(0.4, 1.0)
    return Pet(
        kind,
        food = part("calories", 100.0),
        clean = (1.0 - 0.2 * poo).coerceIn(0.4, 1.0),
        play = part("happy", 100.0),
        rest = 0.8,
        sleeping = json.optBoolean("alive", true) && json.optBoolean("sleeping"),
        mess = firstSpots(poo),
        careDays = json.optDouble("age", 0.0).toInt().coerceIn(0, Stage.GROWN.from),
    )
}
