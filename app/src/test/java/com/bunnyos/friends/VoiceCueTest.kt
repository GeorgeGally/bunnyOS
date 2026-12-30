package com.bunnyos.friends

import com.bunnyos.friends.face.FaceState
import com.bunnyos.voice.VoiceState
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The captain: "got an answer from friend but was quite slow and looked like it wasn't working". From the release of
 * the finger until her voice is heard, the cue must say she is thinking, never sit still.
 */
class VoiceCueTest {
    @Test fun withTheAnswerInButNoSoundYetSheIsStillShownThinking() {
        assertEquals(VoiceState.THINKING, cueFor(VoiceState.THINKING, FaceState.THINKING))
        assertEquals("the reply text is back, its audio is not", VoiceState.THINKING, cueFor(VoiceState.SPEAKING, FaceState.THINKING))
        assertEquals("sound has started", VoiceState.SPEAKING, cueFor(VoiceState.SPEAKING, FaceState.SPEAKING))
        assertEquals(VoiceState.LISTENING, cueFor(VoiceState.LISTENING, FaceState.LISTENING))
        assertEquals(VoiceState.IDLE, cueFor(VoiceState.IDLE, FaceState.HAPPY))
    }
}
