package com.canis.hejje.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.canis.hejje.R
import com.canis.hejje.domain.Formatter
import com.canis.hejje.domain.Insights
import com.canis.hejje.domain.Parts
import com.canis.hejje.ui.theme.LocalPalette
import java.time.LocalDate
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Speed over time as a soft area chart in accent shades. Tap or drag to pick a moment; the
 * caller highlights that point on the route.
 * @param speeds average speed per sample, m/s
 * @param selected index of the picked sample, or -1
 */
@Composable
fun SpeedChart(
    speeds: FloatArray,
    selected: Int,
    onSelect: (Int) -> Unit,
    formatter: Formatter,
    description: String,
    modifier: Modifier = Modifier,
    over: GraphTime? = null,
) {
    val factor = if (formatter.miles) 2.236936f else 3.6f
    val top = max(20f, ceil((speeds.maxOrNull() ?: 0f) * factor / 20f) * 20f)
    Graph(
        speeds, 0f, top / factor, "${top.roundToInt()} ${formatter.speedUnit}", "0", description, modifier, tall = 132.dp,
        selected = selected, picked = speeds.getOrNull(selected)?.let(formatter::speed), onSelect = onSelect, over = over,
    )
}

/** Time spent in each speed band (or other bands, with their own [label]). */
@Composable
fun BandBars(bandsMs: List<Long>, formatter: Formatter, modifier: Modifier = Modifier, label: @Composable (Int) -> String = { "${formatter.band(it)} ${formatter.speedUnit}" }) {
    val total = bandsMs.sum().coerceAtLeast(1)
    ShareBars(bandsMs.map { it.toFloat() / total }, { formatter.duration(bandsMs[it]) }, label, modifier)
}

/**
 * Parts of a whole as one bar, and under it its index: each part's colour, name, share and [value]. The
 * colours go from light to dark for parts that go up, or are [colours] of their own for different things.
 */
@Composable
fun ShareBars(shares: List<Float>, value: @Composable (Int) -> String, label: @Composable (Int) -> String, modifier: Modifier = Modifier, colours: List<Color> = LocalPalette.current.steps(shares.size)) {
    Column(modifier.fillMaxWidth()) {
        ShareBar(shares, colours)
        shares.forEachIndexed { i, share -> ShareRow(colours[i % colours.size], label(i), share, value(i), last = i == shares.lastIndex) }
    }
}

@Composable
private fun ShareBar(shares: List<Float>, colours: List<Color>) {
    Row(Modifier.fillMaxWidth().height(34.dp).clip(RoundedCornerShape(17.dp)).clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        shares.forEachIndexed { i, share -> if (share > 0f) Box(Modifier.weight(share.coerceAtLeast(.008f)).fillMaxHeight().clip(RoundedCornerShape(5.dp)).background(colours[i % colours.size])) }
    }
    Spacer(Modifier.height(8.dp))
}

/** One part under its bar. With [onClick] an arrow says that there is more, and whether it is [open]. */
@Composable
private fun ShareRow(colour: Color, name: String, share: Float, value: String, last: Boolean, detail: String? = null, open: Boolean = false, onClick: (() -> Unit)? = null) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val line = MaterialTheme.colorScheme.outlineVariant
    val percent = (share * 100).roundToInt()
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .heightIn(min = if (onClick != null) 48.dp else 44.dp).drawBehind { if (!last) drawLine(line, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx()) }
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(14.dp).clip(RoundedCornerShape(4.dp)).background(colour))
        Column(Modifier.weight(1f).padding(start = 12.dp, end = 8.dp, top = if (detail != null) 8.dp else 0.dp, bottom = if (detail != null) 8.dp else 0.dp)) {
            Text(name, style = MaterialTheme.typography.bodyMedium, color = if (share > 0f) MaterialTheme.colorScheme.onSurface else muted)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = muted)
        }
        Text(
            if (percent == 0 && share > 0f) stringResource(R.string.percent_under, 1) else stringResource(R.string.percent, percent),
            style = MaterialTheme.typography.bodyMedium, color = muted, maxLines = 1,
        )
        Text(
            value, Modifier.widthIn(min = 88.dp).padding(start = 12.dp), textAlign = TextAlign.End,
            style = MaterialTheme.typography.titleSmall, color = if (share > 0f) MaterialTheme.colorScheme.onSurface else muted, maxLines = 1,
        )
        if (onClick != null) Box(Modifier.padding(start = 4.dp).rotate(if (open) 270f else 90f)) { Chevron() }
    }
}

/** One part of a whole that leads somewhere. [blank]: what has no name of its own; it stands last, without a colour. */
class SharePart(val key: String, val name: String, val size: Double, val value: String, val detail: String? = null, val blank: Boolean = false)

/**
 * [ShareBars] for different things, however many: the largest first, each with a colour, and the small ones together as "others"
 * ([Parts]), which opens to them. A tap on a part shows [opened] under it; [open] is the one that is, or null.
 */
@Composable
fun ShareList(key: String, parts: List<SharePart>, others: @Composable (List<SharePart>) -> String, open: String?, onOpen: (String) -> Unit, opened: @Composable (SharePart) -> Unit) {
    val named = remember(parts) { parts.filter { !it.blank && it.size > 0 }.sortedByDescending { it.size } }
    val blank = parts.filter { it.blank && it.size > 0 }
    val total = parts.sumOf { it.size }
    if (total <= 0) return
    val alone = Parts.alone(named.map { it.size })
    val rest = named.drop(alone)
    var unfolded by rememberSaveable(key) { mutableStateOf(false) }
    val colours = LocalPalette.current.kinds(alone)
    val none = MaterialTheme.colorScheme.surfaceContainerHighest
    val few = MaterialTheme.colorScheme.outline
    fun share(size: Double) = (size / total).toFloat()

    @Composable
    fun row(p: SharePart, colour: Color, last: Boolean) {
        val id = "$key:${p.key}"
        ShareRow(colour, p.name, share(p.size), p.value, last, p.detail, open == id) { onOpen(id) }
        if (open == id) opened(p)
    }
    Column(Modifier.fillMaxWidth()) {
        val sum = rest.sumOf { it.size }
        ShareBar(named.take(alone).map { share(it.size) } + (if (rest.isEmpty()) emptyList() else listOf(share(sum))) + blank.map { share(it.size) }, colours + (if (rest.isEmpty()) emptyList() else listOf(few)) + blank.map { none })
        named.take(alone).forEachIndexed { i, p -> row(p, colours[i], i == alone - 1 && rest.isEmpty() && blank.isEmpty()) }
        if (rest.isNotEmpty()) {
            ShareRow(few, pluralStringResource(R.plurals.share_others, rest.size, rest.size), share(sum), others(rest), blank.isEmpty() && !unfolded, null, unfolded) { unfolded = !unfolded }
            if (unfolded) rest.forEachIndexed { i, p -> row(p, few, i == rest.lastIndex && blank.isEmpty()) }
        }
        blank.forEachIndexed { i, p -> row(p, none, i == blank.lastIndex) }
    }
}

/**
 * GitHub-style calendar: one column per week (Monday on top), one rounded cell per day, shaded by
 * how its distance ranks among the days driven. Opens scrolled to the current week. A day is small under a finger, so a tap beside
 * a driven day opens that one; dragging moves the calendar.
 */
@Composable
fun Heatmap(
    daily: Map<LocalDate, Double>,
    today: LocalDate,
    selected: LocalDate?,
    onDay: (LocalDate) -> Unit,
    dayDescription: (LocalDate, Double) -> String,
    modifier: Modifier = Modifier,
    /** The period being looked at: days outside it are faded. */
    range: ClosedRange<LocalDate>? = null,
) {
    val palette = LocalPalette.current
    val empty = MaterialTheme.colorScheme.surfaceContainerHigh
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val lastWeek = Insights.weekStart(today)
    val first = daily.keys.minOrNull()?.let(Insights::weekStart) ?: lastWeek
    val weeks = max(26, ChronoUnit.WEEKS.between(first, lastWeek).toInt() + 1)
    val start = lastWeek.minusWeeks((weeks - 1).toLong())
    val shades = remember(daily) { dayShades(daily) }
    val state = rememberLazyListState(initialFirstVisibleItemIndex = weeks - 1)
    val cell = 22.dp
    val locale = LocalConfiguration.current.locales[0]
    val gap = 3.dp
    val pick by rememberUpdatedState(onDay)
    LazyRow(modifier, state = state, horizontalArrangement = Arrangement.spacedBy(gap), contentPadding = PaddingValues(horizontal = ScreenPadding)) {
        items(weeks) { w ->
            val monday = start.plusWeeks(w.toLong())
            Column(verticalArrangement = Arrangement.spacedBy(gap), horizontalAlignment = Alignment.Start) {
                // Month name above the week that contains the 1st of a month, once that day has come.
                val monthStart = (0..6).map { monday.plusDays(it.toLong()) }.firstOrNull { it.dayOfMonth == 1 && it <= today }
                Box(Modifier.height(16.dp).width(cell)) {
                    if (monthStart != null || w == 0) {
                        Text(
                            (monthStart ?: monday).month.getDisplayName(TextStyle.SHORT, locale),
                            style = MaterialTheme.typography.labelMedium, color = labelColor, maxLines = 1, softWrap = false,
                            // The name is wider than one column, so let it run over the next ones.
                            modifier = Modifier.wrapContentWidth(Alignment.Start, unbounded = true),
                        )
                    }
                }
                for (d in 0..6) {
                    val day = monday.plusDays(d.toLong())
                    val distance = daily[day] ?: 0.0
                    val color = when {
                        day > today -> Color.Transparent
                        distance <= 0.0 -> empty
                        else -> palette.accentShade(shades[day] ?: 1f)
                    }
                    val faded = range != null && day !in range
                    val ring = if (day == selected) palette.accentText else Color.Transparent
                    val description = dayDescription(day, distance)
                    Box(
                        Modifier.size(cell).clip(RoundedCornerShape(5.dp))
                            .drawBehind {
                                drawRect(if (faded) color.copy(alpha = color.alpha * 0.35f) else color)
                                drawRoundRect(ring, style = Stroke(2.dp.toPx()), cornerRadius = CornerRadius(5.dp.toPx()))
                            }
                            .then(
                                if (day <= today) Modifier.pointerInput(day, daily, today) { detectTapGestures { p -> pick(nearestDay(day, p.x / size.width - .5f, p.y / size.height - .5f, daily, today)) } }
                                    .semantics { contentDescription = description; role = Role.Button; onClick { pick(day); true } } else Modifier,
                            ),
                    )
                }
            }
        }
    }
}

/** The four shades of the calendar: each a quarter of the days driven, from the shortest to the longest. One very long day leaves the others apart. */
internal fun dayShades(daily: Map<LocalDate, Double>): Map<LocalDate, Float> {
    val days = daily.filterValues { it > 0 }
    val sorted = days.values.sorted()
    // Days as long as each other have the same shade.
    return days.mapValues { (_, m) -> (sorted.indexOfLast { it <= m } * 4 / sorted.size + 1) / 4f }
}

/** The day meant by a tap in [day]'s cell, [x] and [y] cells from its middle: itself where something was driven, or else the driven day right beside it that is nearest. */
internal fun nearestDay(day: LocalDate, x: Float, y: Float, daily: Map<LocalDate, Double>, today: LocalDate): LocalDate {
    if ((daily[day] ?: 0.0) > 0) return day
    val row = day.dayOfWeek.value - 1
    return (-1..1).flatMap { w -> (-1..1).map { w to it } }.filter { (_, d) -> row + d in 0..6 }
        .map { (w, d) -> Triple(day.plusDays(w * 7L + d), w - x, d - y) }
        .filter { (it, _, _) -> it <= today && (daily[it] ?: 0.0) > 0 }
        .minByOrNull { (_, a, b) -> a * a + b * b }?.first ?: day
}

/** Less ▪▪▪▪ More: what the calendar's shades mean. */
@Composable
fun HeatmapKey(modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.heat_less), style = MaterialTheme.typography.labelSmall, color = muted)
        Spacer(Modifier.width(6.dp))
        Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh))
        for (v in listOf(0.25f, 0.5f, 0.75f, 1f)) {
            Spacer(Modifier.width(3.dp))
            Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(palette.accentShade(v)))
        }
        Spacer(Modifier.width(6.dp))
        Text(stringResource(R.string.heat_more), style = MaterialTheme.typography.labelSmall, color = muted)
    }
}

/**
 * One value per stretch of the trip as a soft area chart, in the speed chart's style, from [low]
 * (the bottom line) to [high] (the top line), with gaps where a value is unknown (NaN).
 */
@Composable
fun SeriesChart(
    values: FloatArray, low: Float, high: Float, topLabel: String, bottomLabel: String?, description: String, modifier: Modifier = Modifier,
    selected: Int = -1, onSelect: ((Int) -> Unit)? = null, valueLabel: ((Float) -> String)? = null, over: GraphTime? = null,
) {
    Graph(
        values, low, high, topLabel, bottomLabel, description, modifier, selected = selected,
        picked = values.getOrNull(selected)?.takeUnless { it.isNaN() }?.let { valueLabel?.invoke(it) }, onSelect = onSelect, over = over,
    )
}
