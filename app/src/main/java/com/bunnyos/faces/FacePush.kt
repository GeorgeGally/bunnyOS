package com.bunnyos.faces

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.wear.watchface.push.WatchFacePushManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Puts the bunnyOS face on the watch from inside the app, with Watch Face Push (Wear OS 6 and later).
 *
 * The app carries the face (:pushface) and the token that says it passed Google's checks; both are made by the build.
 * There is one face for every look, as the look is drawn by the app's choice ([FaceChoiceService]). That matters: the
 * system lets an app put its face on only once. After that it stays until someone picks another face by hand, and then
 * only the system's own list brings it back.
 */
internal object FacePush {
    const val PERMISSION = "com.google.wear.permission.SET_PUSHED_WATCH_FACE_AS_ACTIVE"
    const val FACE = "com.bunnyos.watchfacepush.clock"
    private const val APK = "pushface/clock.apk"
    private const val TOKEN = "pushface/token.txt"
    private const val TAG = "bunnyOS.faces"

    val supported: Boolean get() = Build.VERSION.SDK_INT >= 36

    fun allowed(context: Context) = context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    suspend fun active(context: Context): Boolean = supported && attempt("ask for the face") {
        val manager = WatchFacePushManager(context.applicationContext)
        manager.listWatchFaces().installedWatchFaceDetails.any { it.packageName == FACE } && manager.isWatchFaceActive(FACE)
    } == true

    /** Puts the face on. False when the system will not: no permission, or its one time is used up. */
    suspend fun putOn(context: Context): Boolean = supported && attempt("put the face on") {
        val manager = WatchFacePushManager(context.applicationContext)
        manager.setWatchFaceAsActive(install(context, manager))
        true
    } == true

    /** After an update of the app, gives the watch the new face. Nothing to do until the face has been put on. */
    suspend fun refresh(context: Context) {
        if (!supported || FaceChoiceStore(context).pushed.let { it == null || it == token(context) }) return
        attempt("update the face") { install(context, WatchFacePushManager(context.applicationContext)) }
    }

    /** The slot holding this version of the face. */
    private suspend fun install(context: Context, manager: WatchFacePushManager): String = withContext(Dispatchers.IO) {
        val store = FaceChoiceStore(context)
        val token = token(context)
        val slot = manager.listWatchFaces().installedWatchFaceDetails.firstOrNull { it.packageName == FACE }?.slotId
        if (slot != null && store.pushed == token) return@withContext slot
        val file = File(context.cacheDir, "clock.apk")
        try {
            context.assets.open(APK).use { from -> file.outputStream().use(from::copyTo) }
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { apk ->
                val details = if (slot == null) manager.addWatchFace(apk, token) else manager.updateWatchFace(slot, apk, token)
                store.pushed = token
                details.slotId
            }
        } finally {
            file.delete()
        }
    }

    private fun token(context: Context) = context.assets.open(TOKEN).bufferedReader().use { it.readText() }

    private suspend fun <T> attempt(what: String, block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "cannot $what", e)
        null
    }
}
