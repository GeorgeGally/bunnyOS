package com.bunnyos.voice

import com.bunnyos.friends.face.FriendFaceController

/**
 * Says a reply aloud on the watch while the friend's mouth follows the sound.
 * One utterance at a time: [speak] replaces whatever is being said. [onDone] runs once on the main
 * thread when the sentence ends, fails or is cut off by another app; it does not run after the
 * caller's own [stop] or after a newer [speak] replaced it.
 */
internal interface Speaker {
    fun speak(text: String, face: FriendFaceController, onDone: () -> Unit)
    fun stop()
}
