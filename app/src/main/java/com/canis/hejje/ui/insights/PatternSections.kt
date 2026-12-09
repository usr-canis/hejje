package com.canis.hejje.ui.insights

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.canis.hejje.R
import com.canis.hejje.domain.Formatter
import com.canis.hejje.domain.Patterns
import com.canis.hejje.ui.components.HejjeCard
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.SectionTitle
import com.canis.hejje.ui.components.StatRow
import com.canis.hejje.ui.components.StatTile
import com.canis.hejje.ui.theme.LocalPalette
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

private fun clock(minuteOfDay: Int): String = LocalTime.of(minuteOfDay / 60, minuteOfDay % 60).format(DateTimeFormatter.ofPattern("HH:mm"))
private fun percent(x: Float) = "${(x * 100).roundToInt()}%"

/** A. The routes driven again and again, each with its usual time and, when it matters, the best time to leave. */
@Composable
fun RoutesSection(routes: List<Patterns.Route>, f: Formatter, onTrip: (Long) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier) {
        SectionTitle(stringResource(R.string.insights_routes))
        val somewhere = stringResource(R.string.insights_route_somewhere)
        routes.forEach { r ->
            HejjeCard(Modifier.fillMaxWidth().padding(bottom = 10.dp), onClick = { onTrip(r.trips.first().id) }) {
                Text(
                    "${shortPlace(r.from) ?: somewhere}  →  ${shortPlace(r.to) ?: somewhere}",
                    style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    pluralStringResource(R.plurals.trip_count, r.trips.size, r.trips.size) + "  ·  " +
                        stringResource(R.string.insights_route_usually, f.duration(r.typicalMs)) + "  ·  " + f.distance(r.distanceM),
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp),
                )
                if (r.worstMs - r.bestMs >= 60_000) {
                    Text(
                        stringResource(R.string.insights_route_range, f.duration(r.bestMs), f.duration(r.worstMs)),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp),
                    )
                }
                r.leave?.let { tip ->
                    Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.Top) {
                        Icon(HejjeIcons.Navigate, null, tint = LocalPalette.current.accent, modifier = Modifier.size(18.dp))
                        Text(
                            stringResource(R.string.insights_route_leave, clock(tip.bestMinute), f.duration(tip.bestMs), clock(tip.worstMinute), f.duration(tip.worstMs)),
                            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
            }
        }
    }
}

/** B. Standing still in traffic, slow driving, and the hours that are slowest to set off in. */
@Composable
fun TrafficSection(t: Patterns.Traffic, f: Formatter, modifier: Modifier = Modifier) {
    Column(modifier) {
        SectionTitle(stringResource(R.string.insights_traffic))
        StatRow {
            StatTile(stringResource(R.string.insights_still), f.duration(t.stillMs), Modifier.weight(1f))
            StatTile(stringResource(R.string.insights_still_share), percent(t.stillShare), Modifier.weight(1f))
        }
        StatRow {
            StatTile(stringResource(R.string.insights_slow, f.band(0).substringAfter('–'), f.speedUnit), f.duration(t.slowMs), Modifier.weight(1f))
            val diff = t.stillMs - t.lastStillMs
            StatTile(
                stringResource(R.string.insights_vs_last_month),
                when {
                    t.lastStillMs == 0L -> "–"
                    abs(diff) < 60_000 -> stringResource(R.string.insights_about_same)
                    diff > 0 -> "+" + f.duration(diff)
                    else -> "−" + f.duration(-diff)
                },
                Modifier.weight(1f),
            )
        }
        if (t.busiest != null && t.calmest != null) {
            Text(
                stringResource(R.string.insights_hours, clock(t.busiest.hour * 60), ((t.busiest.ratio / t.calmest.ratio - 1) * 100).roundToInt(), clock(t.calmest.hour * 60)),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

/** C. When the driving happens: a week by hour grid, night and rush-hour shares, the typical trip. */
@Composable
fun HabitsSection(h: Patterns.Habits, f: Formatter, modifier: Modifier = Modifier) {
    Column(modifier) {
        SectionTitle(stringResource(R.string.insights_when))
        WeekGrid(h.grid, Modifier.fillMaxWidth().padding(bottom = 12.dp))
        StatRow {
            StatTile(stringResource(R.string.insights_night), percent(h.nightShare), Modifier.weight(1f))
            StatTile(stringResource(R.string.insights_rush), percent(h.rushShare), Modifier.weight(1f))
        }
        StatRow {
            StatTile(stringResource(R.string.insights_typical), f.distance(h.typicalDistanceM) + " · " + f.duration(h.typicalMs), Modifier.weight(1f), MaterialTheme.typography.titleMedium)
            StatTile(
                stringResource(R.string.insights_short_hops, f.distance(Patterns.SHORT_HOP_M)),
                stringResource(R.string.insights_of_trips, h.shortHops, h.trips), Modifier.weight(1f), MaterialTheme.typography.titleMedium,
            )
        }
        Text(stringResource(R.string.insights_lookback), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
    }
}

/** Monday to Sunday down, midnight to midnight across; darker where more time was spent on the road. */
@Composable
private fun WeekGrid(grid: Array<LongArray>, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    val track = MaterialTheme.colorScheme.surfaceContainerHigh
    val peak = grid.maxOf { row -> row.maxOrNull() ?: 0L }.coerceAtLeast(1L)
    val locale = LocalConfiguration.current.locales[0]
    val label = MaterialTheme.typography.labelSmall
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val busiest = grid.withIndex().flatMap { (d, row) -> row.withIndex().map { (hr, v) -> Triple(d, hr, v) } }.maxByOrNull { it.third }
    val summary = busiest?.takeIf { it.third > 0 }?.let { DayOfWeek.of(it.first + 1).getDisplayName(TextStyle.FULL, locale) + " " + clock(it.second * 60) }
    Column(modifier.semantics { contentDescription = summary ?: "" }) {
        DayOfWeek.entries.forEachIndexed { d, day ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(day.getDisplayName(TextStyle.NARROW, locale), style = label, color = muted, modifier = Modifier.width(18.dp))
                Canvas(Modifier.weight(1f).height(14.dp).padding(vertical = 1.5.dp)) {
                    val w = size.width / 24
                    for (hr in 0 until 24) {
                        val v = grid[d][hr]
                        drawRoundRect(
                            if (v == 0L) track else palette.accentShade(0.18f + 0.82f * sqrt(v.toFloat() / peak)),
                            topLeft = Offset(hr * w + 1, 0f), size = Size(w - 2, size.height), cornerRadius = CornerRadius(3f),
                        )
                    }
                }
            }
        }
        Row(Modifier.padding(start = 18.dp, top = 2.dp)) {
            listOf(0, 6, 12, 18).forEach { hr ->
                Text(clock(hr * 60), style = label, color = muted, modifier = Modifier.weight(1f))
            }
        }
    }
}

/** E. The last six months side by side, with this month's change from the last. */
@Composable
fun MonthsSection(all: Patterns.Months, f: Formatter, modifier: Modifier = Modifier) {
    val months = all.months
    val now = months.last()
    val before = all.lastSoFar   // this month so far against the same days of last month
    Column(modifier) {
        SectionTitle(stringResource(R.string.insights_months))
        TrendRow(stringResource(R.string.insights_m_distance), f.distance(now.distanceM), Patterns.change(now.distanceM, before.distanceM), months.map { it.distanceM })
        TrendRow(stringResource(R.string.insights_m_trips), now.trips.toString(), Patterns.change(now.trips.toDouble(), before.trips.toDouble()), months.map { it.trips.toDouble() })
        TrendRow(stringResource(R.string.insights_m_road), f.duration(now.onRoadMs), Patterns.change(now.onRoadMs.toDouble(), before.onRoadMs.toDouble()), months.map { it.onRoadMs.toDouble() })
        TrendRow(stringResource(R.string.insights_m_still), f.duration(now.stillMs), Patterns.change(now.stillMs.toDouble(), before.stillMs.toDouble()), months.map { it.stillMs.toDouble() })
        Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.End) {
            val locale = LocalConfiguration.current.locales[0]
            Row(Modifier.width(132.dp)) {
                months.forEach { m ->
                    Text(m.month.month.getDisplayName(TextStyle.NARROW, locale), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun TrendRow(title: String, value: String, change: Int?, series: List<Double>) {
    val palette = LocalPalette.current
    val track = MaterialTheme.colorScheme.surfaceContainerHigh
    val peak = series.maxOrNull()?.takeIf { it > 0 } ?: 1.0
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleMedium)
            if (change != null) {
                Text(
                    stringResource(R.string.insights_change, if (change > 0) "+$change" else if (change < 0) "−${-change}" else "0"),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Canvas(Modifier.width(132.dp).height(34.dp)) {
            val w = size.width / series.size
            series.forEachIndexed { i, v ->
                val h = (size.height * (v / peak)).toFloat().coerceAtLeast(3f)
                drawRoundRect(
                    if (i == series.lastIndex) palette.accent else palette.accentShade(0.35f).copy(alpha = if (v > 0) 1f else 0f),
                    topLeft = Offset(i * w + w * .18f, size.height - h), size = Size(w * .64f, h), cornerRadius = CornerRadius(4f),
                )
                if (v <= 0) drawRoundRect(track, topLeft = Offset(i * w + w * .18f, size.height - 3f), size = Size(w * .64f, 3f), cornerRadius = CornerRadius(2f))
            }
        }
    }
}
