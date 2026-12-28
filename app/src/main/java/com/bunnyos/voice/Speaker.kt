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

    /** Like [speak], but with the watch's own voice only: [text] is never sent anywhere. For the greeting. */
    fun speakHere(text: String, face: FriendFaceController, onDone: () -> Unit) = speak(text, face, onDone)

    /** Like [speak], but not a word is said until the whole sentence can be: "It is" without the time is no answer. */
    fun speakWhole(text: String, face: FriendFaceController, onDone: () -> Unit) = speak(text, face, onDone)

    /** [listener] runs on the main thread when sound first reaches the speaker for a sentence; for latency timing only. */
    fun onFirstAudio(listener: () -> Unit) {}

    /** Fetch [text] ahead so a following [speak] of it starts at once; may do nothing. */
    fun preload(text: String) {}

    /** How long [text] lasts if it is already here to play at once in the Friend's own voice, or -1 when it would have to be fetched. */
    fun readyMs(text: String): Long = -1
}
