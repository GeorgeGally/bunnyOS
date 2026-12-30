package com.bunnyos.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.bunnyos.alarms.*

/**
 * Typing on a round watch: twelve big keys, and a tap on one opens its own characters as big. What is typed
 * stays in view, because a password typed blind on a watch is never right. It is held here only while the page is up.
 */
@Composable
internal fun Keyboard(digitsOnly: Boolean, ready: (String) -> Boolean, start: String = "", title: String? = null, onDone: (String) -> Unit) {
    var text by remember { mutableStateOf(start) }
    // a tap on what is typed shows all of it, to be checked
    var checking by remember { mutableStateOf(false) }
    if (checking) {
        Column(Modifier.fillMaxSize().clickable { checking = false }, Arrangement.Center, Alignment.CenterHorizontally) {
            title?.let { AlarmText(it, 13, settingsInk.copy(alpha = .7f)); Spacer(Modifier.height(8.dp)) }
            text.chunked(10).forEach { AlarmText(it, 18, settingsInk) }
        }
        return
    }
    var group by remember { mutableStateOf<String?>(null) }
    val open = group
    val keys: List<String> = when {
        digitsOnly -> KeyLogic.digits.map(Char::toString)
        open != null -> KeyLogic.characters(open).map(Char::toString)
        else -> KeyLogic.groups
    }
    val typing = digitsOnly || open != null
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (title != null) Box(Modifier.padding(top = 4.dp).size(86.dp, 14.dp), contentAlignment = Alignment.Center) { AlarmText(title.take(14), 11, settingsInk.copy(alpha = .7f)) }
        else Spacer(Modifier.height(12.dp))
        Box(Modifier.size(104.dp, 26.dp).clickable(enabled = text.length > 11) { checking = true }, contentAlignment = Alignment.Center) {
            if (text.isNotEmpty()) AlarmText(text.takeLast(11), 18, settingsInk)
        }
        // a letter key opens six or eight keys, so they can be bigger still
        val columns = if (keys.size <= 6) 3 else 4
        val rows = keys.chunked(columns)
        Column(Modifier.height(108.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            rows.forEach { row ->
                Row { row.forEach { key ->
                    MouldedPress(if (key == " ") "Space" else key, {
                        if (typing) { if (text.length < 63) text += key; group = null } else group = key
                    }, Modifier.size(if (columns == 3) 50.dp else 41.dp, if (rows.size <= 2) 50.dp else 36.dp)) {
                        MouldedSurface(false, Modifier.fillMaxSize(), corner = 11.dp)
                        AlarmText(if (key == " ") "space" else key, if (key.length > 1 || key == " ") 14 else 20, com.bunnyos.alarms.cardInk, Modifier.padding(horizontal = 3.dp))
                    }
                } }
            }
        }
        Row {
            if (typing && !digitsOnly) SmallKey("Back", "back", false, true) { group = null }
            else {
                SmallKey("Delete", "del", false, text.isNotEmpty()) { text = text.dropLast(1) }
                SmallKey("OK", "OK", true, ready(text)) { onDone(text) }
            }
        }
    }
}

@Composable
private fun SmallKey(label: String, face: String, primary: Boolean, enabled: Boolean, onClick: () -> Unit) =
    MouldedPress(label, { if (enabled) onClick() }, Modifier.size(54.dp, 40.dp)) {
        MouldedSurface(primary && enabled, Modifier.fillMaxSize())
        AlarmText(face, 15, if (primary && enabled) Color(com.bunnyos.Candy.ink(com.bunnyos.Ground.candy)) else com.bunnyos.alarms.cardInk.copy(alpha = if (enabled) 1f else .45f), Modifier.padding(horizontal = 5.dp))
    }
