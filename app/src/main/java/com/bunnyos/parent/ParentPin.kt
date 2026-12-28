package com.bunnyos.parent

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * The parent's PIN. Only a salted hash is kept, in the app's private storage, and the PIN is never logged.
 * There is none until a parent's computer sets it ([ParentPinProvider]); until then nothing asks for it.
 */
internal class ParentPin(private val prefs: SharedPreferences, private val now: () -> Long = System::currentTimeMillis) {
    constructor(context: Context) : this(context.applicationContext.getSharedPreferences("parent", Context.MODE_PRIVATE))

    enum class Answer { RIGHT, WRONG, LOCKED }

    val isSet: Boolean get() = prefs.getString(HASH, null) != null

    /** How long the pad still takes no tries, in ms. A clock set back does not lock it for longer. */
    val lockedFor: Long get() = (prefs.getLong(LOCKED_UNTIL, 0L) - now()).let { if (it in 1..LOCK_MS) it else 0L }

    /** Slow on purpose, so never on the main thread. False when [pin] is not 4 to 6 digits; the old one then stays. */
    fun set(pin: String): Boolean {
        if (!valid(pin)) return false
        val salt = ByteArray(16).also(SecureRandom()::nextBytes)
        prefs.edit().putString(SALT, encode(salt)).putString(HASH, encode(hash(pin, salt))).remove(WRONG).remove(LOCKED_UNTIL).apply()
        return true
    }

    /** Slow on purpose, so never on the main thread. */
    fun check(pin: String): Answer {
        if (lockedFor > 0) return Answer.LOCKED
        val salt = prefs.getString(SALT, null) ?: return Answer.WRONG
        val hash = prefs.getString(HASH, null) ?: return Answer.WRONG
        if (MessageDigest.isEqual(hash(pin, decode(salt)), decode(hash))) {
            prefs.edit().remove(WRONG).remove(LOCKED_UNTIL).apply()
            return Answer.RIGHT
        }
        // kept on disk, so closing the pad or the app does not give new tries
        val wrong = prefs.getInt(WRONG, 0) + 1
        if (wrong < TRIES) { prefs.edit().putInt(WRONG, wrong).apply(); return Answer.WRONG }
        prefs.edit().remove(WRONG).putLong(LOCKED_UNTIL, now() + LOCK_MS).apply()
        return Answer.LOCKED
    }

    private fun hash(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, ROUNDS, 256)
        try { return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded } finally { spec.clearPassword() }
    }

    companion object {
        const val LONGEST = 6
        const val TRIES = 5
        const val LOCK_MS = 60_000L
        private const val ROUNDS = 50_000
        private const val SALT = "salt"
        private const val HASH = "hash"
        private const val WRONG = "wrong"
        private const val LOCKED_UNTIL = "lockedUntil"

        fun valid(pin: String) = pin.length in 4..LONGEST && pin.all { it in '0'..'9' }
        private fun encode(bytes: ByteArray) = Base64.getEncoder().encodeToString(bytes)
        private fun decode(text: String) = Base64.getDecoder().decode(text)
    }
}

/**
 * Sets the parent's PIN from a computer, see "The parent's PIN" in the README. Only adb's own user is answered. A call, not
 * a broadcast: Android keeps the last broadcasts with their contents, and a bug report would carry the PIN.
 */
class ParentPinProvider : ContentProvider() {
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        if (!mayCall(Binder.getCallingUid())) throw SecurityException("only over adb")
        val saved = method == "set" && ParentPin(context!!).set(arg.orEmpty())
        return Bundle().apply { putString("answer", if (saved) "PIN saved" else "Not saved: the PIN must be 4 to 6 digits") }
    }

    override fun onCreate() = true
    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, order: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0

    internal companion object {
        fun mayCall(uid: Int) = uid == Process.SHELL_UID
    }
}
