package com.bunnyos.talk

/** A note recorded on the watch and not sent yet. */
internal data class Waiting(val id: String, val created: Long)

/**
 * The notes the watch keeps until they are sent: one at a time, oldest first.
 *
 * A note leaves the outbox only once the server has it, so a note sent just before the watch lost the
 * connection or restarted is sent again under the same id, and the server keeps the one it already has.
 */
internal object TalkOutbox {
    enum class Sent {
        /** The server has it (or it belongs to an old pairing): it leaves the outbox. */
        GONE,
        /** The server will never take it: kept, marked, so the child can discard it. */
        REFUSED,
        /** No connection, or the server is busy: this and every newer note wait. */
        LATER,
        /** The server answered with an error: counted, and after [MAX_ANSWERS] the note is refused so newer notes go out. */
        ANSWERED,
        /** The pairing is gone: nothing is sent until the watch is paired again. */
        STOP,
    }
    enum class Drain { DONE, LATER, STOP }

    interface Box {
        /** Notes still to send, refused ones left out. */
        fun waiting(): List<Waiting>
        fun gone(id: String)
        fun refused(id: String)
        /** Counts a server error for this note and returns how many it has had. */
        fun answered(id: String): Int
    }

    const val MAX_ANSWERS = 5

    fun next(waiting: List<Waiting>): Waiting? = waiting.minWithOrNull(compareBy({ it.created }, { it.id }))

    /** Sends every waiting note in the order it was recorded, until one has to wait. */
    fun drain(box: Box, send: (String) -> Sent): Drain {
        val tried = HashSet<String>()
        while (true) {
            val note = next(box.waiting()) ?: return Drain.DONE
            // a note the box cannot let go of is never sent twice in one round
            if (!tried.add(note.id)) return Drain.LATER
            when (send(note.id)) {
                Sent.ANSWERED -> if (box.answered(note.id) >= MAX_ANSWERS) box.refused(note.id) else return Drain.LATER
                Sent.GONE -> box.gone(note.id)
                Sent.REFUSED -> box.refused(note.id)
                Sent.LATER -> return Drain.LATER
                Sent.STOP -> return Drain.STOP
            }
        }
    }
}
