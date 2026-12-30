package com.bunnyos.pages

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.bunnyos.friends.FriendHome

/**
 * A request to go to app [app]; [seq] makes a repeated request for the same app count.
 * [jump] goes there at once, without a slide.
 */
internal data class PageRequest(val seq: Long, val app: Int, val jump: Boolean = false)

/** Lets each numbered request through once, so a pager built again later does not repeat the last one. */
internal class Once {
    private var done = 0L

    fun take(seq: Long): Boolean {
        if (seq <= done) return false
        done = seq
        return true
    }
}

/** The one place that asks the pager to move; the activity's own buttons and the Friend's voice both use it. */
internal object PageNav {
    var request by mutableStateOf(PageRequest(0L, PageRegistry.HOME))
        private set
    private val once = Once()

    fun open(app: Int) {
        if (app < 0) return
        request = PageRequest(request.seq + 1, app)
    }

    fun open(id: String) = open(PageRegistry.pages.indexOfFirst { it.id == id })

    /** Goes to page [id] at once, without sliding past the pages between. */
    fun jump(id: String) {
        val app = PageRegistry.pages.indexOfFirst { it.id == id }
        if (app >= 0) request = PageRequest(request.seq + 1, app, jump = true)
    }

    /** The page settled on screen, for the crown's double press (which runs outside the activity). */
    @Volatile var showing: String? = null

    /**
     * The app is being started: it opens on home, whatever was showing or asked for before. Only a
     * walk still being drawn comes back to its drawing.
     */
    fun start(walking: Boolean = false) {
        FriendHome.leave()
        // home is the watch face itself, not a timer or alarm left open on its stack
        if (!walking) com.bunnyos.face.ClockWorld.scene.snapMode(com.bunnyos.face.ClockScene.ANALOG)
        val app = if (walking) PageRegistry.pages.indexOfFirst { it.id == "compass" } else PageRegistry.HOME
        request = PageRequest(request.seq + 1, app, jump = true)
    }

    /** True the first time only: whoever gets it makes the move. */
    fun take(r: PageRequest): Boolean = once.take(r.seq)
}
