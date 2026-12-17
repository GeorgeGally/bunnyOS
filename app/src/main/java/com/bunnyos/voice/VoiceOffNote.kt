package com.bunnyos.voice

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Shown instead of any talk control while a parent has Friend voice off.
 * Callers show it when `!VoiceSettings.enabled(ctx)` and must not start the microphone in that state.
 */
@Composable
fun VoiceOffNote(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val font = remember { FontFamily(Font("fonts/Fredoka.ttf", context.assets, FontWeight.SemiBold)) }
    Box(modifier.fillMaxSize().padding(horizontal = 64.dp), contentAlignment = Alignment.Center) {
        BasicText(
            VoiceSettings.OFF_MESSAGE,
            style = TextStyle(color = Color(0xFF4A3B47), fontSize = 26.sp, fontFamily = font, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, lineHeight = 34.sp)
        )
    }
}
