package com.bunnyos.voice

import android.os.Handler
import android.os.Looper
import com.bunnyos.friends.face.FriendFaceController
import com.bunnyos.friends.face.FaceState

// STUB for worker 2 (TTS). The owner deletes this file when the real Speaker lands.

/** Speaks [text] with the Friend's mouth moving. Owner: worker 2. */
internal interface Speaker {
    fun speak(text: String, face: FriendFaceController, onDone: () -> Unit)
    fun stop()
}

/** Holds the SPEAKING face for a reading-length pause, silently. */
internal class StubSpeaker : Speaker {
    private val handler = Handler(Looper.getMainLooper())
    private var pending: Runnable? = null

    override fun speak(text: String, face: FriendFaceController, onDone: () -> Unit) {
        stop()
        face.setState(FaceState.SPEAKING)
        val end = Runnable { pending = null; onDone() }
        pending = end
        handler.postDelayed(end, (600L + text.length * 45L).coerceAtMost(8000L))
    }

    override fun stop() {
        pending?.let(handler::removeCallbacks)
        pending = null
    }
}
