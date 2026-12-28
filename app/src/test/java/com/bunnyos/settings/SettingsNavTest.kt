package com.bunnyos.settings

import com.bunnyos.friends.FriendHome
import com.bunnyos.pages.PageNav
import com.bunnyos.pages.PageRegistry
import com.bunnyos.pages.Vertical
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The settings are pages below the Friend's options, with no menu and no app of their own. */
class SettingsNavTest {
    private val friend = PageRegistry.pages.first { it.id == "friend" }
    private fun swipe(dir: Int) = friend.swipe!!(dir)

    @Before fun fresh() { FriendHome.leave(); SettingsNav.leaveUnset() }
    @After fun leave() { FriendHome.leave(); SettingsNav.leaveUnset() }

    @Test fun noneIsAnAppOfItsOwn() {
        val ids = PageRegistry.pages.map { it.id }
        assertFalse("settings" in ids || "volume" in ids)
        assertEquals(ids, ids.distinct())
    }

    @Test fun swipingOnFromTheOptionsGoesThroughEachSettingAndBack() {
        val order = listOf(SettingsStep.VOLUME, SettingsStep.BLUETOOTH, SettingsStep.WIFI, SettingsStep.BRIGHTNESS)
        swipe(1)
        assertTrue(FriendHome.editing)
        assertNull(SettingsNav.step)
        order.forEachIndexed { i, step ->
            swipe(1)
            assertEquals(step, SettingsNav.step)
            assertEquals(Vertical(6, 2 + i), friend.vertical!!())
        }
        swipe(1)
        assertEquals("nothing is below the last", SettingsStep.BRIGHTNESS, SettingsNav.step)
        for (step in order.reversed().drop(1)) { swipe(-1); assertEquals(step, SettingsNav.step) }
        swipe(-1)
        assertTrue(FriendHome.editing && !SettingsNav.showing)
        swipe(-1)
        assertEquals(Vertical(6, 0), friend.vertical!!())
    }

    @Test fun backLeavesPairingForBluetoothAndThenForTheOptions() {
        FriendHome.open()
        SettingsNav.go(SettingsStep.BLUETOOTH)
        SettingsNav.pair("00:11")
        assertTrue(friend.covered())
        swipe(1)
        assertEquals("a swipe does not move the page underneath", SettingsStep.PAIRING, SettingsNav.step)
        SettingsNav.back()
        assertEquals(SettingsStep.BLUETOOTH, SettingsNav.step)
        assertFalse(friend.covered())
        SettingsNav.back()
        assertTrue(FriendHome.editing && !SettingsNav.showing)
    }

    @Test fun missingSetUpGoesBackToThePageThatAsked() {
        SettingsNav.go(SettingsStep.BRIGHTNESS)
        SettingsNav.go(SettingsStep.SETUP)
        SettingsNav.back()
        assertEquals(SettingsStep.BRIGHTNESS, SettingsNav.step)
    }

    @Test fun withoutTheHelperAWifiTapSaysItIsNotSetUpInsteadOfTryingToJoin() {
        SettingsNav.go(SettingsStep.WIFI)
        var tried = false
        SettingsNav.radio(helper = false) { tried = true }
        assertFalse("nothing is tried that can only fail", tried)
        assertTrue(SettingsNav.unset)
        assertEquals("said on the page, not by sending the child to a grown-up", SettingsStep.WIFI, SettingsNav.step)
        SettingsNav.leaveUnset()
        SettingsNav.radio(helper = true) { tried = true }
        assertTrue(tried)
        assertFalse(SettingsNav.unset)
    }

    @Test fun openedFromAnotherAppItSlidesToTheFriendAtThatPage() {
        SettingsNav.open(SettingsStep.SETUP)
        assertEquals("friend", PageRegistry.pages[PageNav.request.app].id)
        assertEquals(SettingsStep.SETUP, SettingsNav.step)
        SettingsNav.back()
        assertTrue(FriendHome.editing && !SettingsNav.showing)
    }

    @Test fun startingTheAppGoesBackToTheTop() {
        SettingsNav.open(SettingsStep.WIFI)
        PageNav.start()
        assertEquals(Vertical(6, 0), friend.vertical!!())
    }
}
