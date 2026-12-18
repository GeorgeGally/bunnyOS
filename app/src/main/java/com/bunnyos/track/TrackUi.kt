package com.bunnyos.track

import android.Manifest
import android.graphics.Typeface
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import com.bunnyos.location.PRECISE_LOCATION
import com.bunnyos.location.openAppSettings

internal const val TRACK_WORDS = "Mum and Dad can see where your watch is"
private val orange = Color(0xFFFF8A3D)
/** The sign's orange: darker, so it shows on the orange Friends too. */
private val deep = Color(0xFFE0531B)
private val cream = Color(0xFFFFF3E0)
private val ink = Color(0xFF2A1708)

/** A map pin with its point at [tip]; [r] is the radius of its head, [rim] the width of a light edge that lifts it off any page. */
private fun DrawScope.pin(tip: Offset, r: Float, body: Color, hole: Color, rim: Float = 0f) {
    val c = Offset(tip.x, tip.y - r * 2.1f)
    val point = Path().apply { moveTo(c.x - r * .86f, c.y + r * .5f); lineTo(tip.x, tip.y); lineTo(c.x + r * .86f, c.y + r * .5f); close() }
    if (rim > 0f) { drawPath(point, hole, style = Stroke(rim * 2, join = StrokeJoin.Round)); drawCircle(hole, r + rim, c) }
    drawPath(point, body)
    drawCircle(body, r, c); drawCircle(hole, r * .4f, c)
}

/** The small pin at the bottom edge of every page while the watch records where it is. */
@Composable
internal fun TrackSign(ambient: Boolean) {
    if (!TrackWorld.active) return
    Canvas(Modifier.fillMaxSize().semantics { contentDescription = "Location is on" }) {
        val u = size.minDimension / 192f
        val tip = Offset(size.width / 2, size.height - 5f * u)
        if (ambient) pin(tip, 4.6f * u, Color(0xFF8A8A8A), Color.Black) else pin(tip, 4.6f * u, deep, Color.White, 1.6f * u)
    }
}

/**
 * Tells the child, in plain words, each time a parent switches tracking on; and asks for the permission when it is missing: first
 * location, then "all the time", which Android shows on a page of its own.
 */
@Composable
internal fun TrackIntro() {
    if (!TrackWorld.intro) return
    val context = LocalContext.current
    var refused by remember { mutableStateOf(false) }
    val allowed = TrackWorld.ready
    val always = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) TrackWorld.told(context) else refused = true }
    val here = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { got ->
        if (got[Manifest.permission.ACCESS_FINE_LOCATION] == true) always.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION) else refused = true
    }
    val font = remember {
        runCatching { FontFamily(androidx.compose.ui.text.font.Typeface(Typeface.Builder(context.assets, "fonts/Fredoka.ttf").setFontVariationSettings("'wght' 600, 'wdth' 100").build())) }.getOrDefault(FontFamily.Default)
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(cream).clickable(remember { MutableInteractionSource() }, null) {}, contentAlignment = Alignment.Center) {
        // Sized from the round screen, like the ring screen, so the words stay inside its edge.
        val unit = minOf(maxWidth, maxHeight) / 192f
        val density = LocalDensity.current
        fun style(size: Float, color: Color) = with(density) { TextStyle(color = color, fontSize = (unit * size).toSp(), lineHeight = (unit * size * 1.2f).toSp(), fontFamily = font, textAlign = TextAlign.Center) }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Canvas(Modifier.size(unit * 34f)) { pin(Offset(size.width / 2, size.height), size.height * .31f, orange, cream) }
            Spacer(Modifier.height(unit * 8f))
            BasicText(if (allowed) "Mum and Dad can\nsee where your\nwatch is" else "Mum and Dad want\nto see where your\nwatch is", style = style(16f, ink))
            Spacer(Modifier.height(unit * 12f))
            Row(horizontalArrangement = Arrangement.spacedBy(unit * 8f)) {
                if (!allowed) Choice("Later", unit, Color(0xFFEBDCC4), style(15f, ink)) { TrackWorld.later() }
                Choice(if (allowed) "OK" else "Allow", unit, orange, style(15f, ink)) {
                    when {
                        allowed -> TrackWorld.told(context)
                        // Android asks only so often; after that its own settings page is the way.
                        refused -> { refused = false; openAppSettings(context) }
                        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED ->
                            always.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                        else -> here.launch(PRECISE_LOCATION)
                    }
                }
            }
        }
    }
}

@Composable
private fun Choice(text: String, unit: androidx.compose.ui.unit.Dp, color: Color, style: TextStyle, onClick: () -> Unit) {
    Box(Modifier.height(unit * 44f).widthIn(min = unit * 62f).clip(CircleShape).background(color).clickable(role = Role.Button, onClick = onClick).padding(horizontal = unit * 12f), contentAlignment = Alignment.Center) {
        BasicText(text, style = style)
    }
}
