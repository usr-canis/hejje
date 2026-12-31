package com.canis.hejje.ui.detail

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.canis.hejje.R
import com.canis.hejje.domain.Formatter
import com.canis.hejje.domain.HardEvent
import com.canis.hejje.ui.components.GraphEnds
import com.canis.hejje.ui.components.GraphTime
import com.canis.hejje.ui.components.graphTime
import com.canis.hejje.ui.theme.LocalPalette
import kotlin.math.abs
import kotlin.math.max

/**
 * Every hard acceleration (up, orange) and hard braking (down, indigo) over the trip's time, by how
 * hard it was in g. Tapping a point picks it; [onSelect] gets it (or null when tapped away).
 */
@Composable
fun HardEventsChart(
    events: List<HardEvent>, start: Long, end: Long, selected: HardEvent?, onSelect: (HardEvent?) -> Unit, f: Formatter,
    accelLabel: String, brakeLabel: String, cursorAt: Long? = null, chart: ChartSeries? = null,
) {
    val accel = LocalPalette.current.accent
    val brake = LocalPalette.current.brake
    val axis = MaterialTheme.colorScheme.outlineVariant
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val top = max(0.4f, events.maxOf { it.g } * 1.15f)
    val span = (end - start).coerceAtLeast(1)
    val label = MaterialTheme.typography.labelMedium
    val ink = MaterialTheme.colorScheme.onSurface
    val palette = LocalPalette.current
    val over = remember(chart, f) { chart?.over(f) }
    // In line with the graphs above it when it is one of a trip's.
    fun along(t: Long) = if (chart != null && chart.size > 1) chart.at(t) else ((t - start).toFloat() / span).coerceIn(0f, 1f)
    val said = listOf(false to R.plurals.hard_accel_count, true to R.plurals.hard_brake_count).map { (b, name) -> events.count { it.brake == b }.let { pluralStringResource(name, it, it) } }.joinToString(", ")
    Column {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Legend(accel, accelLabel)
            Legend(brake, brakeLabel)
        }
        Box(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Canvas(
                Modifier.fillMaxWidth().height(150.dp)
                    .semantics { contentDescription = said }
                    .pointerInput(events, chart) {
                        fun near(p: Offset): HardEvent? {
                            val mid = size.height / 2f
                            return events.minByOrNull { e -> abs(along(e.at) * size.width - p.x) + abs(mid - (if (e.brake) -e.g else e.g) / top * mid - p.y) * .5f }
                                ?.takeIf { abs(along(it.at) * size.width - p.x) < 28.dp.toPx() }
                        }
                        detectTapGestures { onSelect(near(it)) }
                    }
                    .pointerInput(events, chart) {
                        // Dragged along, it goes from one to the next.
                        var last: HardEvent? = null
                        detectHorizontalDragGestures { change, _ ->
                            val e = events.minBy { abs(along(it.at) * size.width - change.position.x) }
                            if (e != last) { last = e; onSelect(e) }
                        }
                    },
            ) {
                val mid = size.height / 2f
                graphTime(over, palette.night, muted)
                drawLine(axis, Offset(0f, mid), Offset(size.width, mid), 1.dp.toPx())
                // Guides at the labelled ± values.
                for (y in listOf(1f, size.height - 1f)) drawLine(axis, Offset(0f, y), Offset(size.width, y), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 6.dp.toPx())))
                if (cursorAt != null && cursorAt in start..end) {
                    val x = along(cursorAt) * size.width
                    drawLine(ink, Offset(x, 0f), Offset(x, size.height), 2.dp.toPx())
                }
                for (e in events) {
                    val x = along(e.at) * size.width
                    val y = mid - (if (e.brake) -e.g else e.g) / top * mid
                    val c = if (e.brake) brake else accel
                    drawLine(c.copy(alpha = .6f), Offset(x, mid), Offset(x, y), 2.5.dp.toPx())
                    drawCircle(c, if (e == selected) 7.dp.toPx() else 5.dp.toPx(), Offset(x, y))
                    if (e == selected) drawCircle(c, 11.dp.toPx(), Offset(x, y), style = Stroke(2.4.dp.toPx()))
                }
            }
            Text("+%.1f g".format(top), style = label, color = muted, modifier = Modifier.align(Alignment.TopStart).padding(start = 4.dp, top = 4.dp))
            Text("−%.1f g".format(top), style = label, color = muted, modifier = Modifier.align(Alignment.BottomStart).padding(start = 4.dp, bottom = 4.dp))
        }
        GraphEnds(over ?: GraphTime(emptyList(), emptyList(), f.timeIn(start, start, end), f.timeIn(end, start, end)))
        if (selected != null) {
            Text(
                stringResource(
                    if (selected.brake) R.string.hard_brake_detail else R.string.hard_accel_detail,
                    "%.2f".format(selected.g), f.timeIn(selected.at, start, end), f.speed(selected.speed),
                ),
                style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun Legend(color: androidx.compose.ui.graphics.Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(color, CircleShape))
        Text(text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 6.dp))
    }
}
