package com.bunnyos.music

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.bunnyos.talk.TalkApi
import com.bunnyos.talk.TalkHttp
import com.bunnyos.talk.TalkStore
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

/**
 * Brings the songs a parent added on the family page onto the watch. It runs only on Wi-Fi, and only while the watch
 * charges unless a parent has just pressed Send now. Every song is checked against the server's size and SHA-256
 * before it is moved into the My music folder; a fetch cut off part-way resumes from where it stopped.
 */
object SongSync {
    private const val TAG = "bunnyOS.songs"
    private const val PREFS = "bunnyos_songs"
    private const val KEY_NEW = "new"
    private const val KEY_NOW_UNTIL = "now_until"
    /** Send now lets the watch fetch off the charger for this long; after that it waits for the charger again. */
    private const val NOW_MS = 2 * 60 * 60 * 1000L

    /** What the Music page shows: a progress line while fetching, then how many songs arrived since the child last listened. */
    data class Status(val syncing: Boolean = false, val done: Int = 0, val total: Int = 0, val fresh: Int = 0)

    @Volatile var status = Status(); private set
    private val main = Handler(Looper.getMainLooper())

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(context: Context) { status = status.copy(fresh = fresh(context).size) }
    private fun fresh(c: Context): Set<String> = prefs(c).getStringSet(KEY_NEW, emptySet()).orEmpty()

    /** The child has heard the new songs: the note goes. */
    fun seen(context: Context) {
        if (status.fresh == 0 && fresh(context).isEmpty()) return
        prefs(context).edit().remove(KEY_NEW).apply()
        status = status.copy(fresh = 0)
    }

    private val onlyWifi = Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED)

    /** A slow catch-up on Wi-Fi while charging, so a missed push is never a missed song. */
    fun schedule(context: Context) {
        val req = PeriodicWorkRequestBuilder<SongSyncWorker>(6, TimeUnit.HOURS)
            .setConstraints(onlyWifi.setRequiresCharging(true).build()).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork("bunny-songs-periodic", ExistingPeriodicWorkPolicy.KEEP, req)
    }

    /** The server says the library moved; [now] is a parent's Send now. */
    fun onPush(context: Context, now: Boolean) {
        if (now) prefs(context).edit().putLong(KEY_NOW_UNTIL, System.currentTimeMillis() + NOW_MS).apply()
        run(context, now)
    }

    /**
     * Reads the list on any connection, so a song the parent deleted or renamed changes at once; songs are fetched in
     * the same pass only on Wi-Fi while charging, or after Send now. Otherwise [waitForCharger] picks them up later.
     */
    fun run(context: Context, now: Boolean) {
        val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        val req = OneTimeWorkRequestBuilder<SongSyncWorker>().setConstraints(constraints)
            .setInputData(workDataOf("now" to now))
            .setBackoffCriteria(androidx.work.BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES).build()
        // a Send now replaces a wait for the charger; any other change runs after the sync already going
        WorkManager.getInstance(context).enqueueUniqueWork("bunny-songs-now", if (now) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.APPEND_OR_REPLACE, req)
    }

    /** Songs are waiting: fetch them the next time the watch is on Wi-Fi and the charger. */
    internal fun waitForCharger(context: Context) {
        val req = OneTimeWorkRequestBuilder<SongSyncWorker>().setConstraints(onlyWifi.setRequiresCharging(true).build()).build()
        WorkManager.getInstance(context).enqueueUniqueWork("bunny-songs-charger", ExistingWorkPolicy.APPEND_OR_REPLACE, req)
    }

    internal fun mayFetch(context: Context) = onWifi(context) && (charging(context) || sendNowActive(context))

    internal fun sendNowActive(context: Context) = prefs(context).getLong(KEY_NOW_UNTIL, 0L) > System.currentTimeMillis()

    internal fun onWifi(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    internal fun charging(context: Context): Boolean {
        val b = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return false
        val s = b.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        return s == BatteryManager.BATTERY_STATUS_CHARGING || s == BatteryManager.BATTERY_STATUS_FULL
    }

    internal fun progress(syncing: Boolean, done: Int, total: Int) { status = status.copy(syncing = syncing, done = done, total = total) }

    internal fun arrived(context: Context, id: String) {
        val set = fresh(context) + id
        prefs(context).edit().putStringSet(KEY_NEW, set).apply()
        status = status.copy(fresh = set.size)
        changed()
    }

    internal fun forget(context: Context, ids: Collection<String>) {
        val set = fresh(context) - ids.toSet()
        prefs(context).edit().putStringSet(KEY_NEW, set).apply()
        status = status.copy(fresh = set.size)
    }

    /** My music looks at its folder again. */
    internal fun changed() = main.post { MusicWorld.mine.refresh() }

    /**
     * One pass: read the list, drop what the parent removed, fetch what is missing within the storage floor while
     * [mayFetch] holds. True when nothing is left to fetch now; false when songs still wait for Wi-Fi and the charger.
     * One sync at a time: two workers must never write the same part.
     */
    @Synchronized internal fun sync(context: Context, token: String): Boolean {
        val dir = LocalSource.folder(context)
        val lib = SongLibrary.parse(String(TalkApi.request("music", token), Charsets.UTF_8))
        val files = dir.listFiles()?.toList().orEmpty()
        val plan = SongLibrary.plan(lib, files, dir.usableSpace)
        File(dir, SongLibrary.INDEX).writeText(SongLibrary.indexJson(lib))
        val removedIds = plan.remove.mapNotNull { SongLibrary.idOf(it.name) }
        plan.remove.forEach { it.delete() }
        if (removedIds.isNotEmpty()) forget(context, removedIds)
        changed()
        if (plan.heldBack > 0) Log.i(TAG, "${plan.heldBack} songs wait: the watch keeps ${SongLibrary.FREE_FLOOR / 1048576} MB free")
        if (plan.fetch.isEmpty()) return true
        try {
            plan.fetch.forEachIndexed { i, song ->
                progress(true, i, plan.fetch.size)
                if (!mayFetch(context)) { Log.i(TAG, "${plan.fetch.size - i} songs wait for Wi-Fi and the charger"); return false }
                if (dir.usableSpace - song.size < SongLibrary.FREE_FLOOR) { Log.i(TAG, "stopped: storage floor"); return true }
                val part = File(dir, SongLibrary.partName(song.id))
                fetch(token, song, part)
                if (SongLibrary.promote(part, song, dir)) { Log.i(TAG, "song ready ${song.id} ${song.size} bytes, checksum ok"); arrived(context, song.id) }
                else Log.w(TAG, "song ${song.id} failed its check; it will be fetched again")
            }
        } finally { progress(false, 0, 0) }
        return true
    }

    /** Appends to the part from its current length when the server honours the range, else starts over. */
    private fun fetch(token: String, song: ParentSong, part: File) {
        val from = SongLibrary.resumeFrom(part.length(), song.size)
        if (from == 0L && part.exists()) part.delete()
        TalkApi.download("music/${song.id}/audio", token, from) { resumed, input ->
            FileOutputStream(part, resumed).use { out ->
                val b = ByteArray(64 * 1024); var total = if (resumed) from else 0L
                while (true) { val n = input.read(b); if (n < 0) break; total += n; if (total > song.size) error("longer than listed"); out.write(b, 0, n) }
                out.fd.sync()
            }
        }
    }
}

class SongSyncWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val app = applicationContext
        if (!TalkApi.configured()) return Result.success()
        val identity = TalkStore(app).identity() ?: return Result.success()
        return try {
            if (!SongSync.sync(app, identity.token)) SongSync.waitForCharger(app)
            Result.success()
        } catch (e: TalkHttp) {
            if (e.status in listOf(401, 403)) Result.failure() else if (runAttemptCount < 8) Result.retry() else Result.failure()
        } catch (e: Exception) {
            Log.w("bunnyOS.songs", "sync failed", e)
            if (runAttemptCount < 8) Result.retry() else Result.failure()
        }
    }
}
