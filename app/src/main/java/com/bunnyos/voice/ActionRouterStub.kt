package com.bunnyos.voice

// STUB for worker 3 (router). The owner deletes this file when the real ActionRouter lands.

/** Something the router did on the watch besides replying, such as starting a timer. Owner: worker 3. */
interface LocalEffect

sealed class RouteResult {
    data class Local(val reply: String, val effect: LocalEffect?) : RouteResult()
    object Cloud : RouteResult()
}

/** Decides whether the watch can answer by itself. This stub sends everything to the cloud. */
class ActionRouter {
    fun route(text: String): RouteResult = RouteResult.Cloud
}
