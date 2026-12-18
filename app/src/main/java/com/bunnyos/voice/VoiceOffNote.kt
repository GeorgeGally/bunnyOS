package com.bunnyos.voice

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

/**
 * Shown instead of any talk control while a parent has Friend voice off: the same short, bouncing notice the Friend page uses.
 * Callers show it when `!VoiceSettings.enabled(ctx)` and must not start the microphone in that state.
 */
@Composable
fun VoiceOffNote(modifier: Modifier = Modifier) {
    var shown by remember { mutableStateOf(true) }
    if (shown) VoiceNoticeView(VoiceNotice.VOICE_OFF, 0, onDone = { shown = false }, modifier = modifier)
}
