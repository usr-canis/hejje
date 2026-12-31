package com.canis.hejje.ui.analyse

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.canis.hejje.R
import com.canis.hejje.ui.components.TextAction
import com.canis.hejje.ui.theme.LocalPalette
import kotlin.math.max
import kotlin.math.min

/** One measure over all groups, ready to draw. */
class Series(
    val title: String,
    /** The highest figure. */
    val all: String,
    /** Which row it belongs to, said under it; empty: more than one. */
    val note: String,
    val values: List<Double?>,
    val texts: List<String>,
    /** From too few trips to be judged: drawn pale. */
    val few: List<Boolean>,
    /** Zero means nothing special: points between the lowest and the highest, not bars from zero. */
    val dots: Boolean,
)

private val PLOT = 72.dp

/** A chart for each series, one under the other on the same columns: touch one and all of them show that column. */
@Composable
fun ColumnCharts(series: List<Series>, labels: List<String>, names: List<String>, axis: String, minSlotDp: Int, scroll: ScrollState, picked: Int?, onPick: (Int?) -> Unit) {
    val n = labels.size
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val density = LocalDensity.current
        val width = constraints.maxWidth.toFloat()
        // A chart wider than Compose can lay out gets narrower columns.
        val slot = with(density) { max(width / n.coerceAtLeast(1), min(minSlotDp.dp.toPx(), 200_000f / n.coerceAtLeast(1))) }
        val full = with(density) { (slot * n).toDp() }
        val wide = slot * n > width + 1
        // The newest first in sight.
        LaunchedEffect(n, wide) { if (wide) { scroll.scrollTo(Int.MAX_VALUE) } }
        LaunchedEffect(picked) {
            if (picked != null && wide) {
                val x = slot * picked
                if (x < scroll.value || x + slot > scroll.value + width) scroll.animateScrollTo((x - width / 2 + slot / 2).toInt().coerceAtLeast(0))
            }
        }
        Column {
            series.forEachIndexed { i, s ->
                if (i > 0) HorizontalDivider(Modifier.padding(vertical = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                // What is drawn, and beside it one figure with the row it belongs to.
                Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
                    Text(s.title, Modifier.weight(1f).padding(end = 12.dp).alignByBaseline(), style = MaterialTheme.typography.titleSmall)
                    Column(Modifier.alignByBaseline(), horizontalAlignment = Alignment.End) {
                        Text(if (picked != null) s.texts[picked] else s.all, style = MaterialTheme.typography.titleLarge)
                        Text(if (picked != null) names[picked] else s.note, style = MaterialTheme.typography.bodySmall, color = muted)
                    }
                }
                Plot(s, names, slot, scroll, picked, onPick, Modifier.padding(top = 8.dp).horizontalScroll(scroll, enabled = wide).width(full).height(PLOT))
                // Under every chart: nobody has to look for the last one to know what a column is.
                Axis(labels, slot, scroll, picked, Modifier.padding(top = 4.dp).horizontalScroll(scroll, enabled = wide).width(full))
                Text(axis, Modifier.fillMaxWidth().padding(top = 2.dp), style = MaterialTheme.typography.labelMedium, color = muted, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
}

@Composable
private fun Plot(s: Series, names: List<String>, slot: Float, scroll: ScrollState, picked: Int?, onPick: (Int?) -> Unit, modifier: Modifier) {
    val palette = LocalPalette.current
    val colors = MaterialTheme.colorScheme
    val chosen by rememberUpdatedState(picked)
    val pick by rememberUpdatedState(onPick)
    val n = s.values.size
    val next = stringResource(R.string.analyse_next)
    val before = stringResource(R.string.analyse_previous)
    val description = stringResource(R.string.analyse_chart_of, s.title, n)
    val state = picked?.let { names[it] + ", " + s.texts[it] } ?: s.all
    fun step(by: Int): Boolean { pick(((chosen ?: if (by > 0) -1 else n) + by).coerceIn(0, n - 1)); return true }
    Spacer(
        modifier
            .semantics {
                contentDescription = description
                stateDescription = state
                customActions = listOf(CustomAccessibilityAction(next) { step(1) }, CustomAccessibilityAction(before) { step(-1) })
            }
            .pointerInput(n, slot) { detectTapGestures { p -> (p.x / slot).toInt().coerceIn(0, n - 1).let { pick(if (chosen == it) null else it) } } }
            .drawBehind {
                val known = s.values.filterNotNull()
                val top = known.maxOrNull() ?: 0.0
                val low = known.minOrNull() ?: 0.0
                val bar = min(28.dp.toPx(), slot * 0.72f)
                val corner = CornerRadius(min(4.dp.toPx(), bar / 2))
                val shownFrom = scroll.value.toFloat()
                val from = ((shownFrom / slot).toInt() - 1).coerceAtLeast(0)
                val until = (((shownFrom + if (scroll.viewportSize > 0) scroll.viewportSize.toFloat() else size.width) / slot).toInt() + 1).coerceAtMost(n - 1)
                val line = 1.dp.toPx()
                drawRect(colors.outlineVariant, Offset(0f, size.height - line), Size(size.width, line))
                for (i in from..until) {
                    val v = s.values[i] ?: continue
                    val x = slot * i + slot / 2
                    val pale = s.few[i]
                    val alpha = (if (pale) 0.45f else 1f) * if (picked != null && picked != i) 0.4f else 1f
                    if (s.dots) {
                        val r = min(5.dp.toPx(), slot * 0.4f)
                        val share = if (top > low) (v - low) / (top - low) else 0.5
                        val y = size.height - line - r * 1.6f - ((size.height - r * 3.4f) * share).toFloat()
                        drawCircle(palette.accent.copy(alpha = alpha), r, Offset(x, y))
                    } else if (v > 0 && top > 0) {
                        val h = max(3.dp.toPx(), ((size.height - line) * (v / top)).toFloat())
                        // Rounded at the end that says something, straight on the line.
                        val path = androidx.compose.ui.graphics.Path().apply {
                            addRoundRect(androidx.compose.ui.geometry.RoundRect(x - bar / 2, size.height - line - h, x + bar / 2, size.height - line, topLeftCornerRadius = corner, topRightCornerRadius = corner))
                        }
                        drawPath(path, palette.accent.copy(alpha = alpha))
                    }
                }
            },
    )
}

@Composable
private fun Axis(labels: List<String>, slot: Float, scroll: ScrollState, picked: Int?, modifier: Modifier) {
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelMedium.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val strong = MaterialTheme.colorScheme.onSurface
    val density = LocalDensity.current
    val widest = remember(labels, style) { labels.distinct().maxOfOrNull { measurer.measure(it, style, maxLines = 1).size.width } ?: 0 }
    val every = with(density) { max(1, kotlin.math.ceil((widest + 8.dp.toPx()) / slot).toInt()) }
    val height = with(density) { measurer.measure("0", style).size.height.toDp() }
    Spacer(
        modifier.height(height).drawBehind {
            val from = ((scroll.value / slot).toInt() - every).coerceAtLeast(0)
            val until = (((scroll.value + if (scroll.viewportSize > 0) scroll.viewportSize.toFloat() else size.width) / slot).toInt() + every).coerceAtMost(labels.size - 1)
            for (i in from..until) {
                // The touched column always has its label; the ones it would cover step aside.
                if (i != picked && (i % every != 0 || picked != null && kotlin.math.abs(i - picked) < every)) continue
                val t = measurer.measure(labels[i], style, maxLines = 1)
                val x = (slot * i + slot / 2 - t.size.width / 2f).coerceIn(0f, max(0f, size.width - t.size.width))
                drawText(t, if (i == picked) strong else style.color, Offset(x, 0f))
            }
        },
    )
}

/** Vehicles, places and tags: a group after the other, its figures as bars. */
@Composable
fun BarCharts(series: List<Series>, names: List<String>, axis: String, picked: Int?, onPick: (Int?) -> Unit) {
    var all by rememberSaveable(names.size) { mutableStateOf(false) }
    val palette = LocalPalette.current
    val colors = MaterialTheme.colorScheme
    val many = names.size > FIRST + 3
    Text(axis, Modifier.padding(bottom = 4.dp), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
    for (i in names.indices) {
        if (many && !all && i >= FIRST) break
        if (i > 0) HorizontalDivider(color = colors.outlineVariant)
        Column(Modifier.fillMaxWidth().selectable(picked == i) { onPick(if (picked == i) null else i) }.padding(vertical = 12.dp).semantics(mergeDescendants = true) {}) {
            Text(names[i], style = MaterialTheme.typography.titleSmall)
            series.forEach { s ->
                val known = s.values.filterNotNull()
                val top = known.maxOrNull() ?: 0.0
                val low = known.minOrNull() ?: 0.0
                val v = s.values[i]
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(s.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    Text(s.texts[i], style = MaterialTheme.typography.bodyMedium)
                }
                val alpha = (if (s.few[i]) 0.45f else 1f) * if (picked != null && picked != i) 0.4f else 1f
                Spacer(
                    Modifier.padding(top = 4.dp).fillMaxWidth().height(8.dp).drawBehind {
                        val r = CornerRadius(size.height / 2)
                        if (s.dots) {
                            val line = 2.dp.toPx()
                            drawRoundRect(colors.surfaceContainerHigh, Offset(0f, (size.height - line) / 2), Size(size.width, line), r)
                            if (v != null) drawCircle(palette.accent.copy(alpha = alpha), size.height / 2, Offset(size.height / 2 + (size.width - size.height) * (if (top > low) (v - low) / (top - low) else 0.5).toFloat(), size.height / 2))
                        } else {
                            drawRoundRect(colors.surfaceContainerHigh, cornerRadius = r)
                            if (v != null && v > 0 && top > 0) drawRoundRect(palette.accent.copy(alpha = alpha), size = Size(max(size.height, (size.width * (v / top)).toFloat()), size.height), cornerRadius = r)
                        }
                    },
                )
            }
        }
    }
    if (many) TextAction(onClick = { all = !all }) { Text(if (all) stringResource(R.string.analyse_fewer) else stringResource(R.string.analyse_show_all, names.size)) }
}

private const val FIRST = 8

/** Everything together, without a chart: the figures side by side. */
@Composable
fun Numbers(items: List<Triple<String, String, String>>, onClick: (Int) -> (() -> Unit)?) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp), maxItemsInEachRow = 2) {
        items.forEachIndexed { i, (title, value, note) ->
            val go = onClick(i)
            Column(
                Modifier.weight(1f).then(if (go != null) Modifier.selectable(false, onClick = go) else Modifier).padding(vertical = 8.dp).semantics(mergeDescendants = true) {},
            ) {
                Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(value, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.titleLarge)
                if (note.isNotEmpty()) Text(note, style = MaterialTheme.typography.bodySmall, color = if (go != null) LocalPalette.current.accentText else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (items.size % 2 == 1) Spacer(Modifier.weight(1f))
    }
}
