package com.canis.hejje.ui.analyse

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.canis.hejje.R
import com.canis.hejje.domain.Geo
import com.canis.hejje.domain.QueryText
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.LocalContainer
import com.canis.hejje.ui.components.PullSheet
import com.canis.hejje.ui.components.ScreenPadding
import com.canis.hejje.ui.components.SheetPage
import com.canis.hejje.ui.components.rememberHaptics
import com.canis.hejje.ui.components.rememberPullSheet
import com.canis.hejje.ui.detail.Headline
import com.canis.hejje.ui.map.MapCentre
import com.canis.hejje.ui.map.MapRoute
import com.canis.hejje.ui.rememberFormatter
import com.canis.hejje.ui.stretch.StretchMap
import com.canis.hejje.ui.theme.LocalPalette
import kotlin.math.max
import kotlin.math.min

/** Where the rows are, drawn without a map under it (no map engine in a page that scrolls); a tap opens the map. */
@Composable
fun PointsPreview(text: QueryText, rows: List<List<Any?>>) {
    val palette = LocalPalette.current
    val points = remember(text) { rows.mapNotNull(text::at) }
    Column {
        Canvas(Modifier.fillMaxWidth().height(220.dp).clipToBounds()) {
            drawRect(palette.mapBackground)
            if (points.isEmpty()) return@Canvas
            val south = points.minOf { it.first }; val north = points.maxOf { it.first }
            val west = points.minOf { it.second }; val east = points.maxOf { it.second }
            val lat0 = (south + north) / 2; val lon0 = (west + east) / 2
            val pad = 24.dp.toPx()
            val scale = min((size.width - 2 * pad) / max(200.0, Geo.x(east, lon0, lat0) - Geo.x(west, lon0, lat0)), (size.height - 2 * pad) / max(200.0, Geo.y(north, lat0) - Geo.y(south, lat0)))
            val r = (if (points.size > 200) 2.dp else 4.dp).toPx()
            for ((a, b) in points) drawCircle(palette.accent.copy(alpha = 0.7f), r, Offset((size.width / 2 + Geo.x(b, lon0, lat0) * scale).toFloat(), (size.height / 2 - Geo.y(a, lat0) * scale).toFloat()))
        }
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.query_open_map), style = MaterialTheme.typography.titleMedium)
                Text(
                    pluralStringResource(R.plurals.query_points, points.size, points.size) + if (points.size < rows.size) "  ·  " + stringResource(R.string.query_no_position, rows.size - points.size) else "",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(HejjeIcons.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** The answer's rows on the map. A tap picks the nearest: all it says, and its trip. */
@Composable
fun ResultMapScreen(vm: AnalyseViewModel, onBack: () -> Unit, onTrip: (Long) -> Unit) {
    val answers by vm.answers.collectAsStateWithLifecycle()
    val id by vm.shown.collectAsStateWithLifecycle()
    val state = answers[id]
    LaunchedEffect(id, state == null) { vm.load(id) }
    val all by vm.state.collectAsStateWithLifecycle()
    val settings by LocalContainer.current.settings.data.collectAsStateWithLifecycle()
    val f = rememberFormatter(settings.miles)
    val haptics = rememberHaptics()
    val done = state as? QueryState.Done
    // Opened again without its answer (it no longer has positions, or failed): back to the query.
    LaunchedEffect(state) { if (vm.asked.value.none { it.id == id } || state is QueryState.Failed || state is QueryState.Stopped) onBack() }
    val unit = remember(all.facts) { all.facts.mapNotNull { it.fuelUnit }.distinct().let { if (it.size > 1) null else it.firstOrNull() ?: "L" } }
    val text = remember(done, unit, f) { done?.let { QueryText(it.result.columns, it.result.rows, f::duration, unit) } }
    val rows = done?.result?.rows.orEmpty()
    val points = remember(text) { rows.map { text?.at(it) } }
    val dots = remember(points) { points.filterNotNull() }
    var picked by rememberSaveable { mutableStateOf<Int?>(null) }
    val pick = picked?.takeIf { points.getOrNull(it) != null }
    val frame = remember(dots) { if (dots.isEmpty()) emptyList() else listOf(MapRoute(DoubleArray(dots.size) { dots[it].first }, DoubleArray(dots.size) { dots[it].second }, FloatArray(dots.size))) }
    val alone = remember(dots) { dots.distinct().takeIf { it.size == 1 } }
    val centre = remember { MapCentre() }
    val sheet = rememberPullSheet()
    SheetPage(
        sheet, rememberLazyListState(), onBack, centre,
        map = { size ->
            StretchMap(
                lines = emptyList(), frame = frame, a = null, b = null, stretch = null, centre = centre, dots = dots, focus = alone,
                onTap = { la, lo, reach ->
                    val near = points.withIndex().filter { it.value != null }.minByOrNull { (_, p) -> Geo.distance(la, lo, p!!.first, p.second) }
                    picked = near?.index?.takeIf { Geo.distance(la, lo, near.value!!.first, near.value!!.second) <= reach }
                    haptics.tick()
                    if (picked != null && sheet.rest == PullSheet.Stop.DOWN) sheet.go(PullSheet.Stop.MIDDLE)
                },
                modifier = Modifier.fillMaxSize(), description = stringResource(R.string.query_map_about), size = size, highlight = pick?.let { points[it] },
            )
        },
        more = R.string.query_map_more,
        head = {
            Column(Modifier.padding(bottom = 16.dp)) {
                Headline(pluralStringResource(R.plurals.query_points, dots.size, dots.size), stringResource(R.string.query_map_tap))
            }
        },
    ) {
        if (pick != null && text != null) item(key = "picked") {
            Column {
                text.columns.filter { it != text.lat && it != text.lon && it != text.id }.forEach { c ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(c.title, Modifier.weight(1f).padding(end = 12.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(c.text(rows[pick][c.index]), style = MaterialTheme.typography.bodyLarge)
                    }
                }
                val trip = text.id?.let { rows[pick][it.index] as? Long }?.takeIf { it in all.trips }
                if (trip != null) Button(onClick = { haptics.tick(); onTrip(trip) }, Modifier.padding(top = 12.dp)) { Text(stringResource(R.string.query_open)) }
            }
        }
    }
}
