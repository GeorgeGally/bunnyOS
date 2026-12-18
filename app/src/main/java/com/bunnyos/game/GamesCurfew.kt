package com.bunnyos.game

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.bunnyos.BuildConfig
import com.bunnyos.talk.TalkApi
import com.bunnyos.talk.TalkStore
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Keeps games closed at bedtime and at school. The times come from a parent through BunnyTalk; the last answer is kept on the
 * watch and works without a connection, and a watch that never had one uses the defaults. The copy outlives the pairing, so
 * losing it opens nothing.
 */
internal object GamesCurfew {
    private const val PREFS = "games_limits"
    private const val KEY = "answer"

    /** The watch's own clock and time zone; tests and debug builds put another one here. */
    @Volatile var clock: () -> ZonedDateTime = { ZonedDateTime.now(ZoneId.systemDefault()) }

    /** Ends the game under way; tests put another one here. */
    var closeGames: () -> Unit = { GamesWorld.close() }

    /** Null until [load], when nothing is limited yet. */
    @Volatile private var schedule: GamesSchedule? = null
    @Volatile private var syncedAt = 0L

    /** Why games are closed, as of the last [refresh]; null while they are open. */
    var block by mutableStateOf<GamesBlock?>(null)
        private set

    fun load(context: Context) {
        val saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
        use(saved?.let(GamesSchedule::parse) ?: GamesSchedule())
    }

    /** Main thread. */
    fun use(next: GamesSchedule?) {
        schedule = next
        refresh()
    }

    /** Looks at the clock. A game under way when the curfew begins is closed. Main thread. */
    fun refresh() {
        val next = schedule?.block(clock())
        if (next == block) return
        val begins = block == null
        block = next
        if (begins) closeGames()
    }

    /** The school days and holidays, for "how many sleeps until school"; null when a parent has the limits off. */
    fun school(): GamesSchedule? = schedule?.takeIf { it.limited }

    /** What the Friend says when asked for a game, or null when games are open. */
    fun refusal(): String? = schedule?.block(clock())?.lines()?.let { (first, second) -> "$first $second." }

    /** Fetches the parent's settings off the main thread, unless that was done in the last [every] ms. */
    fun syncSoon(context: Context, every: Long) {
        val now = SystemClock.elapsedRealtime()
        if (!TalkApi.configured() || syncedAt != 0L && now - syncedAt < every) return
        syncedAt = now
        val app = context.applicationContext
        Thread { sync(app) }.start()
    }

    /** Blocking; off the main thread. No connection, an error or an answer that makes no sense keeps the copy we have. */
    fun sync(context: Context) {
        val who = TalkStore(context).identity() ?: return
        syncedAt = SystemClock.elapsedRealtime()
        val raw = runCatching { String(TalkApi.request("games", who.token), Charsets.UTF_8) }.getOrNull() ?: return
        val next = GamesSchedule.parse(raw) ?: return
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, raw).apply()
        Handler(Looper.getMainLooper()).post { use(next) }
    }

    /** Debug builds: pretend it is [at] local time now, running on from there; "off" goes back to the real clock. */
    fun debugClock(at: String) {
        if (!BuildConfig.DEBUG) return
        val from = runCatching { LocalDateTime.parse(at) }.getOrNull()
        val started = SystemClock.elapsedRealtime()
        clock = if (from == null) ({ ZonedDateTime.now(ZoneId.systemDefault()) })
        else ({ from.atZone(ZoneId.systemDefault()) + Duration.ofMillis(SystemClock.elapsedRealtime() - started) })
        refresh()
    }

    /** Debug builds: pretend the server answered [raw]; "off" goes back to the defaults. Kept like a real answer. */
    fun debugLimits(context: Context, raw: String) {
        if (!BuildConfig.DEBUG) return
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().apply { if (GamesSchedule.parse(raw) == null) remove(KEY) else putString(KEY, raw) }.commit()
        load(context)
    }
}
