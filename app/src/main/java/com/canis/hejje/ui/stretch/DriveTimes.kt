package com.canis.hejje.ui.stretch

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.canis.hejje.R
import com.canis.hejje.domain.Formatter
import com.canis.hejje.domain.Usual
import com.canis.hejje.ui.components.Blob
import com.canis.hejje.ui.components.TextAction
import com.canis.hejje.ui.detail.dayOf
import com.canis.hejje.ui.theme.LocalPalette
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs

/** Where drives of [times] ms sit between the quickest (0) and the slowest (1); close times are not blown up beyond a minute. */
internal fun timeScale(times: List<Long>): (Long) -> Float {
    val low = times.min()
    val high = times.max()
    val room = ((60_000 - (high - low)) / 2).coerceAtLeast(0)
    val span = (high - low + 2 * room).toFloat()
    return { (it - low + room) / span }
}

/** When a drive set off and how long it took; [mine] is the one being looked at. */
internal class ChartDrive(val start: Long, val ms: Long, val mine: Boolean)

/**
 * All drives on one line, the quickest on the left. The one being looked at is the sun, else the latest.
 * A tap opens a drive. [text] writes a time.
 */
@Composable
internal fun AllDrives(s: List<ChartDrive>, usualMs: Long, f: Formatter, /** Less than this apart is no difference. */ sameMs: Long, text: (Long) -> String, onPick: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val accent = LocalPalette.current.accent
    val sunny = remember(s) { s.indexOfFirst { it.mine }.let { if (it >= 0) it else s.indices.maxBy { i -> s[i].start } } }
    val at = remember(s) { timeScale(s.map { it.ms }).let { scale -> s.map { scale(it.ms) } } }
    val pick by rememberUpdatedState(onPick)
    val said = stringResource(R.string.stretch_chart_description)
    fun x(part: Float, wide: Float, edge: Float) = edge + part * (wide - 2 * edge)
    Canvas(
        Modifier.fillMaxWidth().height(56.dp).semantics { contentDescription = said }.pointerInput(at) {
            detectTapGestures { o ->
                at.indices.minBy { abs(x(at[it], size.width.toFloat(), 20.dp.toPx()) - o.x) }.takeIf { abs(x(at[it], size.width.toFloat(), 20.dp.toPx()) - o.x) <= 28.dp.toPx() }?.let { pick(it) }
            }
        },
    ) {
        val y = size.height / 2
        val edge = 20.dp.toPx()
        drawLine(colors.surfaceContainerHighest, Offset(5.dp.toPx(), y), Offset(size.width - 5.dp.toPx(), y), 10.dp.toPx(), StrokeCap.Round)
        for (i in s.indices) if (i != sunny) {
            val c = Offset(x(at[i], size.width, edge), y)
            drawCircle(colors.onSurfaceVariant.copy(alpha = .55f), 11.dp.toPx(), c)
            drawCircle(colors.background, 11.dp.toPx(), c, style = Stroke(1.5.dp.toPx()))
        }
        val sun = 40.dp.toPx()
        translate(x(at[sunny], size.width, edge) - sun / 2, y - sun / 2) { drawOutline(Blob.SUN.shape.createOutline(Size(sun, sun), layoutDirection, this), accent) }
    }
    Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(stringResource(R.string.stretch_fastest), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        Text(stringResource(R.string.stretch_slowest), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
    val it = s[sunny]
    val diff = it.ms - usualMs
    val beside = when {
        Usual.same(it.ms, usualMs, sameMs) -> stringResource(R.string.times_same)
        diff < 0 -> stringResource(R.string.times_shorter, text(-diff))
        else -> stringResource(R.string.times_longer, text(diff))
    }
    Text(
        stringResource(if (it.mine) R.string.times_this else R.string.times_latest, f.dayOf(it.start), text(it.ms), beside),
        Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium,
    )
}

/** The usual time of the drives that set off in the morning, the afternoon, the evening and at night; those there were. */
@Composable
internal fun ByTimeOfDay(s: List<ChartDrive>, text: (Long) -> String) =
    Parts(remember(s) { timesOfDay(s) }.map { Triple(stringResource(it.name), it.drives, it.usualMs) }, text)

/** The same for each hour somebody set off in: what those drives took, no hour called better than another. */
@Composable
internal fun ByHour(s: List<ChartDrive>, text: (Long) -> String) =
    Parts(remember(s) { byHour(s) }.map { (h, of) -> Triple(stringResource(R.string.times_hour, h, (h + 1) % 24), of.size, Usual.quartile(of.map { it.ms }, 0.5)) }, text)

internal fun byHour(s: List<ChartDrive>, zone: ZoneId = ZoneId.systemDefault()): Map<Int, List<ChartDrive>> = s.groupBy { Instant.ofEpochMilli(it.start).atZone(zone).hour }.toSortedMap()

/** The same for each month it was driven in; those long ago are opened. */
@Composable
internal fun ByMonth(s: List<ChartDrive>, text: (Long) -> String) {
    val months = remember(s) { byMonth(s).toList() }
    var all by rememberSaveable { mutableStateOf(false) }
    val zone = ZoneId.systemDefault()
    val year = java.time.LocalDate.now(zone).year
    val some = if (all || months.size <= MONTHS + 1) months else months.takeLast(MONTHS)
    Parts(some.map { (m, of) ->
        Triple(java.time.format.DateTimeFormatter.ofPattern(if (m.year == year) "LLL" else "LLL yy").format(m), of.size, Usual.quartile(of.map { it.ms }, 0.5))
    }, text)
    if (some.size < months.size) TextAction({ all = true }) { Text(pluralStringResource(R.plurals.times_months_more, months.size - some.size, months.size - some.size)) }
}

private const val MONTHS = 12

internal fun byMonth(s: List<ChartDrive>, zone: ZoneId = ZoneId.systemDefault()): Map<java.time.YearMonth, List<ChartDrive>> =
    s.groupBy { java.time.YearMonth.from(Instant.ofEpochMilli(it.start).atZone(zone)) }.toSortedMap()

@Composable
private fun Parts(parts: List<Triple<String, Int, Long>>, text: (Long) -> String) {
    val most = parts.maxOf { it.third }.coerceAtLeast(1)
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for ((name, drives, usualMs) in parts) Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.width(96.dp)) {
                Text(name, style = MaterialTheme.typography.titleSmall)
                Text(pluralStringResource(R.plurals.stretch_drives, drives, drives), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            Box(Modifier.weight(1f).padding(end = 12.dp)) {
                Box(Modifier.fillMaxWidth(usualMs.toFloat() / most).height(16.dp).clip(CircleShape).background(LocalPalette.current.accent))
            }
            Text(text(usualMs), style = MaterialTheme.typography.titleSmall)
        }
    }
}

internal class DayPart(val name: Int, val drives: Int, val usualMs: Long)

internal fun timesOfDay(s: List<ChartDrive>, zone: ZoneId = ZoneId.systemDefault()): List<DayPart> =
    s.groupBy {
        when (Instant.ofEpochMilli(it.start).atZone(zone).hour) {
            in 5..11 -> 0
            in 12..16 -> 1
            in 17..20 -> 2
            else -> 3
        }
    }.toSortedMap().map { (k, of) ->
        val names = intArrayOf(R.string.times_morning, R.string.times_afternoon, R.string.times_evening, R.string.times_night)
        DayPart(names[k], of.size, Usual.quartile(of.map { it.ms }, 0.5))
    }
