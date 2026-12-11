package com.bunnyos

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate

private val plate = Color(0xFFF2ECE1)
private val plateLit = Color(0xFFFBF8F2)
private val plateShade = Color(0xFFDCD3C4)
private val ink = Color(0xFF1E1B19)
private val orange = Color(0xFFFF5A1F)
private val orangeLit = Color(0xFFFF8247)
private val orangeShade = Color(0xFFD9430E)
internal const val LITTLE_NOTES_PAGE_ID = "little-notes"

internal object LittleNotesDeck {
    private val offset = mutableIntStateOf(0)

    val current: Affirmation
        get() = Affirmations.forDay(LocalDate.now(), offset.intValue)

    fun step(direction: Int) {
        offset.intValue = (offset.intValue + direction).mod(Affirmations.size)
    }

    fun reset() {
        offset.intValue = 0
    }
}

@Composable
@OptIn(ExperimentalTextApi::class)
internal fun LittleNotes(onClose: () -> Unit) {
    val assets = LocalContext.current.assets
    val font = remember(assets) {
        FontFamily(
            Font(
                "fonts/Fredoka.ttf", assets, weight = FontWeight.SemiBold,
                variationSettings = FontVariation.Settings(FontWeight.SemiBold, FontStyle.Normal)
            )
        )
    }

    BoxWithConstraints(
        Modifier.fillMaxSize().background(Color.Black).semantics { paneTitle = "Little Notes" },
        contentAlignment = Alignment.Center
    ) {
        ClayDial()
        val compact = maxHeight < 180.dp
        Column(
            Modifier.fillMaxWidth().padding(horizontal = if (compact) 22.dp else 25.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            ClayEnvelope(
                Modifier.size(
                    width = if (compact) 59.dp else 74.dp,
                    height = if (compact) 46.dp else 57.dp
                )
            )
            Box(
                Modifier.fillMaxWidth().height(if (compact) 66.dp else 75.dp).padding(vertical = 5.dp),
                contentAlignment = Alignment.Center
            ) {
                BasicText(
                    LittleNotesDeck.current.words,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = TextStyle(
                        color = ink, fontFamily = font, fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center
                    ),
                    autoSize = TextAutoSize.StepBased(minFontSize = 14.sp, maxFontSize = 23.sp, stepSize = 1.sp),
                    maxLines = 3
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                NoteButton("Done", font, onClick = onClose)
                NoteButton("Next", font, primary = true) { LittleNotesDeck.step(1) }
            }
        }
    }
}

@Composable
private fun NoteButton(text: String, font: FontFamily, primary: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.heightIn(min = 44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        val surface = if (primary) listOf(orangeLit, orange, orangeShade) else listOf(plateLit, plate, plateShade)
        Box(
            Modifier.shadow(2.dp, CircleShape).background(Brush.verticalGradient(surface), CircleShape)
                .padding(horizontal = 17.dp, vertical = 7.dp),
            contentAlignment = Alignment.Center
        ) {
            BasicText(
                text, style = TextStyle(
                    color = ink, fontFamily = font, fontSize = 14.sp, fontWeight = FontWeight.SemiBold
                )
            )
        }
    }
}

@Composable
private fun ClayDial() {
    Canvas(Modifier.fillMaxSize()) {
        val radius = size.minDimension / 2f
        drawCircle(
            Brush.radialGradient(
                0f to plateLit, 0.5f to plate, 1f to plateShade,
                center = center - Offset(radius * 0.37f, radius * 0.49f),
                radius = radius * 1.69f
            ),
            radius
        )
        drawCircle(
            Brush.radialGradient(0.88f to Color.Transparent, 1f to ink.copy(alpha = 0.19f), radius = radius),
            radius
        )
    }
}

@Composable
private fun ClayEnvelope(modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val paperTop = Offset(w * 0.22f, h * 0.06f)
        val paperSize = Size(w * 0.56f, h * 0.52f)
        drawRoundRect(
            Brush.verticalGradient(listOf(plateLit, plateShade), endY = h * 0.56f),
            paperTop, paperSize, CornerRadius(h * 0.1f)
        )
        drawLine(plateShade, Offset(w * 0.34f, h * 0.22f), Offset(w * 0.66f, h * 0.22f), h * 0.033f, StrokeCap.Round)
        val shadowCenter = Offset(w * 0.52f, h * 0.86f)
        val shadowRadius = w * 0.44f
        scale(scaleX = 1f, scaleY = 0.22f, pivot = shadowCenter) {
            drawCircle(
                Brush.radialGradient(listOf(ink.copy(alpha = 0.28f), Color.Transparent), shadowCenter, shadowRadius),
                shadowRadius, shadowCenter
            )
        }
        drawRoundRect(
            Brush.linearGradient(listOf(orangeLit, orange, orangeShade), Offset(w * 0.13f, h * 0.26f), Offset(w * 0.89f, h)),
            Offset(w * 0.06f, h * 0.30f), Size(w * 0.88f, h * 0.57f), CornerRadius(h * 0.13f)
        )
        val fold = Path().apply {
            moveTo(w * 0.14f, h * 0.38f)
            lineTo(w * 0.42f, h * 0.57f)
            quadraticTo(w * 0.5f, h * 0.63f, w * 0.58f, h * 0.57f)
            lineTo(w * 0.86f, h * 0.38f)
        }
        drawPath(fold, orangeShade.copy(alpha = 0.83f), style = Stroke(h * 0.032f, cap = StrokeCap.Round))
        for (x in listOf(0.34f, 0.66f)) {
            val eyeCenter = Offset(w * x, h * 0.62f)
            drawCircle(ink, h * 0.039f, eyeCenter)
            drawCircle(plateLit, h * 0.013f, eyeCenter - Offset(h * 0.01f, h * 0.012f))
        }
        val smile = Path().apply {
            moveTo(w * 0.45f, h * 0.66f)
            quadraticTo(w * 0.50f, h * 0.77f, w * 0.55f, h * 0.66f)
        }
        drawPath(smile, ink, style = Stroke(h * 0.028f, cap = StrokeCap.Round))
    }
}
