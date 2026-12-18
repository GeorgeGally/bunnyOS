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

    /** Its splash in the games stack has been tapped. */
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
    private val due = Animal.entries.associateWith { 0.0 }.toMutableMap()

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

    /** Catches up on the time the section was away. */
    fun wake() {
        val at = store.getLong("at", 0L)
        val now = System.currentTimeMillis()
        if (at > 0) pets.values.forEach { it.catchUp(at, now, ::hourAt) }
        due.keys.forEach { due[it] = 0.0 }
        version++
        save()
    }

    fun save() {
        val json = JSONObject()
        pets.forEach { (kind, pet) -> json.put(kind.name, pet.toJson()) }
        store.edit().putString("pets", json.toString()).putInt("current", current.ordinal).putLong("at", System.currentTimeMillis()).apply()
    }

    fun step(by: Int) {
        current = along(by)
        doing = null
        save()
    }

    fun act(what: Act) {
        show(pet.act(what))
        version++
        save()
    }

    /** Picks up the one mess lying at [spot]. */
    fun scoop(spot: Int) {
        show(pet.scoop(spot))
        version++
        save()
    }

    fun restart() {
        pets[current] = Pet(current)
        show(listOf(Seen.HAPPY))
        version++
        save()
    }

    /** Called often while the screen is on. */
    fun pass(seconds: Double) {
        val night = isNight(hourAt(System.currentTimeMillis()))
        val every = if (night) NIGHT_TICK else DAY_TICK
        for ((kind, pet) in pets) {
            var waited = due.getValue(kind) + seconds
            while (waited >= every) {
                waited -= every
                val seen = pet.tick(night)
                if (kind == current) show(seen)
                version++
                save()
            }
            due[kind] = waited
        }
        if (doing != null && System.currentTimeMillis() - startedAt > 2600) doing = null
    }

    /** The one thing worth showing out of what just happened: a refusal beats the food that caused it. */
    private fun show(seen: List<Seen>) {
        val next = listOf(Seen.DEAD, Seen.ANGRY, Seen.FULL, Seen.MEDICINE, Seen.GRUMPY, Seen.EAT, Seen.PLAY, Seen.LOVE, Seen.SCOOP, Seen.HAPPY, Seen.WAKE, Seen.POO)
            .firstOrNull { it in seen } ?: return
        doing = next
        startedAt = System.currentTimeMillis()
        sounds.play(
            when (next) {
                Seen.ANGRY, Seen.GRUMPY, Seen.HAPPY, Seen.DEAD -> current.name.lowercase()
                Seen.FULL, Seen.MEDICINE, Seen.POO -> "beep"
                else -> "beep2"
            },
        )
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
    .put("alive", alive).put("sleeping", sleeping).put("health", health).put("healthRate", healthRate)
    .put("happy", happy).put("calories", calories).put("poo", poo).put("mess", mess).put("pooWait", pooWait)
    .put("sleep", sleep).put("piggy", piggy).put("age", age).put("weight", weight)

fun petFrom(kind: Animal, json: JSONObject) = Pet(
    kind, json.getBoolean("alive"), json.getBoolean("sleeping"), json.getDouble("health"), json.getDouble("healthRate"),
    json.getDouble("happy"), json.getDouble("calories"), json.optInt("mess", firstSpots(json.getInt("poo"))), json.getDouble("pooWait"),
    json.getDouble("sleep"), json.getInt("piggy"), json.getDouble("age"), json.getDouble("weight"),
)
