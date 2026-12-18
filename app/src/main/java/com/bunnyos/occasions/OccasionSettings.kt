package com.bunnyos.occasions

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.bunnyos.talk.TalkApi
import com.bunnyos.talk.TalkStore
import org.json.JSONObject
import java.time.LocalDate

/** What a parent set in the Bunny app: whether the watch dresses up for special days, and the child's birthday. */
internal data class OccasionConfig(val enabled: Boolean = true, val birthday: Birthday? = null) {
    companion object {
        /** A watch that has never asked dresses up for the calendar's days and knows no birthday. */
        val DEFAULT = OccasionConfig()

        /** Reads the BunnyTalk `GET occasions` reply, which is also how it is kept. Anything odd about the birthday means none. */
        fun parse(raw: String?): OccasionConfig = runCatching {
            val j = JSONObject(raw ?: return DEFAULT)
            val b = j.optJSONObject("birthday")
            val year = b?.takeIf { !it.isNull("year") }?.optInt("year", 0)?.takeIf { it > 0 }
            OccasionConfig(j.optBoolean("enabled", true), b?.let { Birthday.of(it.optInt("day", 0), it.optInt("month", 0), year) })
        }.getOrDefault(DEFAULT)

        fun encode(c: OccasionConfig): String = JSONObject().put("enabled", c.enabled)
            .put("birthday", c.birthday?.let { JSONObject().put("day", it.day).put("month", it.month).put("year", it.year ?: JSONObject.NULL) } ?: JSONObject.NULL)
            .toString()
    }
}

/**
 * Watch-side special-day settings. They come from the parent through BunnyTalk, like the Friend voice switch, and are kept in the
 * same encrypted store as the watch's BunnyTalk credential, so unpairing removes them. The birthday is never logged.
 */
internal object OccasionSettings {
    /** Debug builds only: set by the adb `birthday` and `occasionsoff` extras. Never set in a release build. */
    @Volatile var debugOverride: OccasionConfig? = null

    @Volatile private var cached: OccasionConfig? = null

    /** Decrypts on the first call: read it off the main thread. */
    fun config(ctx: Context): OccasionConfig = debugOverride ?: cached ?: load(ctx)

    private fun load(ctx: Context): OccasionConfig {
        val store = TalkStore(ctx)
        return (if (store.identity() == null) OccasionConfig.DEFAULT else OccasionConfig.parse(store.occasions())).also { cached = it }
    }

    /**
     * Asks BunnyTalk what the parent set and keeps it. Blocking; call off the main thread. Offline, a server error or a
     * server that does not know the question yet all keep the last answer.
     */
    fun sync(ctx: Context) {
        val store = TalkStore(ctx)
        val who = store.identity() ?: run { cached = OccasionConfig.DEFAULT; return }
        runCatching {
            val next = OccasionConfig.parse(String(TalkApi.request("occasions", who.token), Charsets.UTF_8))
            store.setOccasions(OccasionConfig.encode(next), who.id)
            cached = next
        }
    }
}

/** Today's special day for the whole app, and the little things remembered about it. Holds no birthday. */
internal object OccasionWorld {
    private const val PREFS = "bunnyos_occasions"

    /** Debug builds only: the day the watch pretends it is, from the adb `occasiondate` extra. */
    @Volatile var dateOverride: LocalDate? = null

    /** What today is, or null on an ordinary day and while a parent has the special touches off. */
    var moment by mutableStateOf<Moment?>(null)
        private set

    /** The child put a hat of her own on today: the occasion leaves her head alone. */
    var keepHat by mutableStateOf(false)
        private set

    /** Easter week: the pages that still hide an egg, and the ones found today. */
    var eggs by mutableStateOf(EggHunt.NONE)
        private set

    /** Counts the hidden surprises set off, so the page plays each one once. */
    var surprise by mutableIntStateOf(0)
        private set

    fun today(): LocalDate = dateOverride ?: LocalDate.now()

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Works out today again. Reads the settings, which may decrypt: call off the main thread. */
    fun refresh(ctx: Context) {
        val config = OccasionSettings.config(ctx)
        val day = today()
        val p = prefs(ctx)
        moment = if (config.enabled) Occasions.on(day, config.birthday) else null
        keepHat = p.getString("ownHat", null) == day.toString()
        eggs = if (config.enabled && Occasions.eggHunt(day)) EggHunt.State(true, EggHunt.parse(p.getString("eggs", null), day)) else EggHunt.NONE
    }

    /** Asks the parent's settings again, then works out today. Blocking. */
    fun sync(ctx: Context) {
        OccasionSettings.sync(ctx)
        refresh(ctx)
    }

    fun surprised() { surprise++ }

    /** The child changed the Friend's hat herself; on a special day her choice wins for the rest of that day. */
    fun choseOwnHat(ctx: Context) {
        if (moment == null) return
        prefs(ctx).edit().putString("ownHat", today().toString()).apply()
        keepHat = true
    }

    /** True until [done] is told [what] happened today; the greeting and the cheer for the last egg happen once a day. */
    fun due(ctx: Context, what: String): Boolean = prefs(ctx).getString("did.$what", null) != today().toString()

    fun done(ctx: Context, what: String) {
        prefs(ctx).edit().putString("did.$what", today().toString()).apply()
    }

    /** Today has a hello of its own that she has not said yet, so her everyday "Hi!" waits. */
    fun greetingDue(ctx: Context): Boolean = moment?.let { OccasionLines.headline(it) != null } == true && due(ctx, "greet")

    /** The egg hidden on [page] was found. */
    fun foundEgg(ctx: Context, page: String) {
        val now = eggs
        if (!now.on || page in now.found || page !in EggHunt.PAGES) return
        val found = now.found + page
        prefs(ctx).edit().putString("eggs", EggHunt.encode(found, today())).apply()
        eggs = now.copy(found = found)
    }

    /** Debug builds only: forget today's greeting, eggs and hat choice, to stage a day again. */
    fun forget(ctx: Context) {
        prefs(ctx).edit().clear().apply()
    }
}

/** The Easter egg hunt: one egg hides on each of a few pages, afresh every day of Easter week. */
internal object EggHunt {
    /** The pages that hide an egg. */
    val PAGES = listOf("friend", "clock", "weather", "steps", "heart")

    data class State(val on: Boolean, val found: Set<String>) {
        val all get() = on && found.containsAll(PAGES)
        fun hides(page: String) = on && page in PAGES && page !in found
    }

    val NONE = State(false, emptySet())

    fun encode(found: Set<String>, day: LocalDate) = "$day|" + found.filter { it in PAGES }.sorted().joinToString(",")

    /** The eggs found on [day]; yesterday's are back in hiding. */
    fun parse(raw: String?, day: LocalDate): Set<String> {
        val parts = raw?.split('|') ?: return emptySet()
        if (parts.size != 2 || parts[0] != day.toString()) return emptySet()
        return parts[1].split(',').filter { it in PAGES }.toSet()
    }
}

/** Three quick taps on the hat set off the day's surprise. No Android in it. */
internal class HatTaps(private val needed: Int = 3, private val windowMs: Long = 2500L) {
    private var count = 0
    private var firstAt = 0L

    /** A tap at [now]; [onHat] says whether it landed on the hat. True when this tap is the one that sets it off. */
    fun tap(now: Long, onHat: Boolean): Boolean {
        if (!onHat) { count = 0; return false }
        if (count == 0 || now - firstAt > windowMs) { count = 0; firstAt = now }
        if (++count < needed) return false
        count = 0
        return true
    }

    companion object {
        /** The hat is the top of the page, in the middle: [nx] and [ny] run from -1 to 1 across the screen. */
        fun onHat(nx: Float, ny: Float) = ny < -.42f && kotlin.math.abs(nx) < .5f
    }
}
