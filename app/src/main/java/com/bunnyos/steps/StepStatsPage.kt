package com.bunnyos.steps

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.bunnyos.face.ClockDial
import com.bunnyos.face.ClockPalette
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle.NARROW_STANDALONE
import java.util.Locale

@Composable
internal fun StepStatsPage(history: StepHistory, today: LocalDate, monthly: Boolean) {
    val locale = Locale.getDefault()
    val period = remember(history, today, monthly, locale) { StepPeriod.current(history, today, monthly, locale) }
    val format = remember(locale) { NumberFormat.getIntegerInstance(locale) }
    val assets = LocalContext.current.assets
    val font = remember { FontFamily(Font("fonts/Fredoka.ttf", assets)) }
    val clock = remember { ClockDial() }
    // the system colour is the page, solid; words in whichever ink reads on it, today's bar in the Friend's candy
    val ground = Color(com.bunnyos.Accent.base)
    val ink = Color(com.bunnyos.Ground.ink)
    val candy = Color(com.bunnyos.Candy.behind(com.bunnyos.Accent.base))
    val title = if (monthly) "This month" else "This week"
    val dates = period.counts.indices.map { period.start.plusDays(it.toLong()) }
    val dateFormat = remember(locale) { DateTimeFormatter.ofPattern("MMM d", locale) }
    val chartDescription = dates.mapIndexedNotNull { i, day ->
        period.counts[i]?.let { "${day.format(dateFormat)}, ${format.format(it)} steps" }
    }.joinToString(". ")

    BoxWithConstraints(Modifier.fillMaxSize().background(ground), contentAlignment = Alignment.TopCenter) {
        val d = minOf(maxWidth, maxHeight)
        val unit = with(LocalDensity.current) { d.toSp() } / 200
        val small = TextStyle(color = ink.copy(alpha = .77f), fontFamily = font, fontSize = unit * 10)
        BasicText(title, Modifier.offset(y = d * .095f), style = small.copy(color = ink, fontSize = unit * 16,
            fontWeight = FontWeight.Medium))
        val countLabel = if (period.recorded > 0) "${format.format(period.total)} steps" else "No steps recorded yet"
        Canvas(Modifier.offset(y = d * .21f).fillMaxWidth().height(d * .17f)
            .semantics { contentDescription = countLabel }) {
            drawStepNumber(clock, d.toPx(), if (period.recorded > 0) period.total.toString() else "-", .69f)
        }
        BasicText("steps", Modifier.offset(y = d * .382f), style = small)
        val chartWidth = d * .73f
        val peak = maxOf(period.counts.filterNotNull().maxOrNull() ?: 0L, 1L)
        Canvas(Modifier.offset(y = d * .49f).width(chartWidth).height(d * .16f)
            .semantics { contentDescription = chartDescription.ifEmpty { "No recorded days" } }) {
            val slot = size.width / dates.size
            val stroke = slot * if (monthly) .65f else .48f
            val baseline = size.height - stroke / 2
            dates.forEachIndexed { index, date ->
                val x = slot * (index + .5f)
                val value = period.counts[index]
                val color = if (date == today) candy else ink
                if (value != null) {
                    val top = baseline - (baseline - stroke / 2) * (value.toDouble() / peak).toFloat()
                    drawLine(color, Offset(x, baseline), Offset(x, top - .01f), stroke, StrokeCap.Round)
                } else {
                    drawCircle(ink.copy(alpha = if (date > today) .14f else .28f),
                        minOf(stroke / 2, size.height * .047f), Offset(x, baseline))
                }
            }
        }
        Box(Modifier.offset(y = d * .665f).width(chartWidth).height(d * .075f)) {
            dates.forEachIndexed { i, day ->
                if (!monthly || i in listOf(0, 7, 14, 21, dates.lastIndex)) {
                    val label = if (monthly) day.dayOfMonth.toString() else day.dayOfWeek.getDisplayName(NARROW_STANDALONE, locale)
                    val centerX = chartWidth * ((i + .5f) / dates.size)
                    Box(Modifier.offset(x = centerX - d * .05f).width(d * .10f), contentAlignment = Alignment.Center) {
                        BasicText(label, style = small.copy(fontSize = unit * 9))
                    }
                }
            }
        }
        val average = period.average?.let { "${format.format(it)} daily avg" } ?: "No readings yet"
        BasicText(average, Modifier.offset(y = d * .765f), style = small.copy(color = ink, fontSize = unit * 13))
        val days = if (period.recorded == 1) "1 day recorded" else "${period.recorded} days recorded"
        BasicText(days, Modifier.offset(y = d * .855f), style = small)
    }
}
