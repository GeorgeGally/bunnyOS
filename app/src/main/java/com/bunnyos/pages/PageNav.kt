package com.bunnyos.pages

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** A request to slide to app [app]; [seq] makes a repeated request for the same app count. */
internal data class PageRequest(val seq: Long, val app: Int)

/** The one place that asks the pager to move; the activity's own buttons and the Friend's voice both use it. */
internal object PageNav {
    var request by mutableStateOf(PageRequest(0L, PageRegistry.HOME))

    fun open(app: Int) {
        if (app < 0) return
        request = PageRequest(request.seq + 1, app)
    }

    fun open(id: String) = open(PageRegistry.pages.indexOfFirst { it.id == id })
}
