package com.bunnyos.parent

import android.content.SharedPreferences
import com.bunnyos.parent.ParentPin.Answer
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The PINs here are invented for the tests. */
class ParentPinTest {
    private val saved = mutableMapOf<String, Any?>()
    private var clock = 1_000_000L
    private fun pin() = ParentPin(prefs()) { clock }

    @Test fun `there is no PIN until one is set, and nothing opens without one`() {
        assertFalse(pin().isSet)
        assertEquals(Answer.WRONG, pin().check(""))
        assertEquals(Answer.WRONG, pin().check("0000"))
    }

    @Test fun `only 4 to 6 digits are taken, and a bad one leaves the old PIN`() {
        assertTrue(pin().set("90817"))
        for (bad in listOf("", "123", "1234567", "12a4", "12 4", "١٢٣٤")) assertFalse(bad, pin().set(bad))
        assertEquals(Answer.RIGHT, pin().check("90817"))
    }

    @Test fun `what is saved does not hold the PIN, and differs each time`() {
        pin().set("90817")
        val first = saved.toMap()
        assertFalse(first.values.any { "90817" in it.toString() })
        pin().set("90817")
        assertFalse(first["hash"] == saved["hash"])
    }

    @Test fun `five wrong tries lock the pad for a minute, also for the right PIN and a new pad`() {
        pin().set("90817")
        repeat(4) { assertEquals(Answer.WRONG, pin().check("1111")) }
        assertEquals(Answer.LOCKED, pin().check("1111"))
        assertEquals(Answer.LOCKED, pin().check("90817"))
        clock += 59_999
        assertEquals(1L, pin().lockedFor)
        clock += 1
        assertEquals(0L, pin().lockedFor)
        assertEquals(Answer.RIGHT, pin().check("90817"))
    }

    @Test fun `the right PIN gives all five tries back`() {
        pin().set("90817")
        repeat(4) { pin().check("1111") }
        assertEquals(Answer.RIGHT, pin().check("90817"))
        repeat(4) { assertEquals(Answer.WRONG, pin().check("1111")) }
    }

    @Test fun `a clock set back does not keep the pad locked`() {
        pin().set("90817")
        repeat(5) { pin().check("1111") }
        clock -= 3_600_000
        assertEquals(0L, pin().lockedFor)
    }

    @Test fun `only adb may set the PIN`() {
        assertTrue(ParentPinProvider.mayCall(2000))
        for (uid in listOf(0, 1000, 10084)) assertFalse("$uid", ParentPinProvider.mayCall(uid))
    }

    private fun prefs(): SharedPreferences {
        lateinit var editor: SharedPreferences.Editor
        editor = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SharedPreferences.Editor::class.java)) { _, m, a ->
            when {
                m.name.startsWith("put") -> { saved[a[0] as String] = a[1]; editor }
                m.name == "remove" -> { saved.remove(a[0]); editor }
                else -> null
            }
        } as SharedPreferences.Editor
        return Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SharedPreferences::class.java)) { _, m, a ->
            if (m.name == "edit") editor else saved[a[0]] ?: a[1]
        } as SharedPreferences
    }
}
