package com.bunnyos.voice

import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AskTest {
    /** The captain's watch is set to British English and has only the American words. */
    @Test fun theLanguageNeverFollowsTheWatch() {
        val was = Locale.getDefault()
        try {
            Locale.setDefault(Locale.UK)
            for (ask in listOf(Ask(), Ask(offline = false))) {
                assertEquals("en-US", ask.extras()[RecognizerIntent.EXTRA_LANGUAGE])
                assertEquals("en-US", ask.extras()[RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE])
                assertEquals(true, ask.extras()[RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE])
            }
        } finally { Locale.setDefault(was) }
    }

    @Test fun staysOnTheWatchFirstAndAsksElsewhereOnlyOnce() {
        for (error in listOf(SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE)) {
            assertEquals(true, Ask().extras()[RecognizerIntent.EXTRA_PREFER_OFFLINE])
            val second = Ask().after(error)!!
            assertEquals(false, second.extras()[RecognizerIntent.EXTRA_PREFER_OFFLINE])
            assertNull(second.after(error))
            assertEquals(VoiceSession.LANGUAGE_MISSING, describe(error))
        }
    }

    @Test fun otherFailuresNeverLeaveTheWatch() {
        for (error in 1..11) assertNull("error $error", Ask().after(error))
    }
}
