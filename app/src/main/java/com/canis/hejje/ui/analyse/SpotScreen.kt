package com.canis.hejje.ui.analyse

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.canis.hejje.R
import com.canis.hejje.domain.SavedView
import com.canis.hejje.domain.Spot
import com.canis.hejje.ui.LocalPlaces
import com.canis.hejje.ui.components.LocalContainer
import com.canis.hejje.ui.components.PullSheet
import com.canis.hejje.ui.components.SectionTitle
import com.canis.hejje.ui.components.SheetPage
import com.canis.hejje.ui.components.rememberHaptics
import com.canis.hejje.ui.components.rememberPullSheet
import com.canis.hejje.ui.detail.Headline
import com.canis.hejje.ui.insights.Driven
import com.canis.hejje.ui.rememberFormatter
import com.canis.hejje.ui.map.MapCentre
import com.canis.hejje.ui.map.MapRoute
import com.canis.hejje.ui.stretch.StretchMap
import com.canis.hejje.ui.theme.LocalPalette
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Reads "12.9716, 77.5946" as maps copy it; null when it is something else. */
internal fun position(text: String): Pair<Double, Double>? {
    val m = Regex("^\\s*\\(?\\s*(-?\\d{1,2}(?:\\.\\d+)?)\\s*°?\\s*[,;\\s]\\s*(-?\\d{1,3}(?:\\.\\d+)?)\\s*°?\\s*\\)?\\s*$").find(text) ?: return null
    val (a, b) = m.destructured
    return (a.toDouble() to b.toDouble()).takeIf { it.first in -85.0..85.0 && it.second in -180.0..180.0 }
}

/** What cannot be read now is not shown; the page still works. */
private suspend fun <T> orNull(block: suspend () -> T): T? = try { block() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }

/** The circle as a line on the map. */
private fun ring(s: Spot): MapRoute {
    val n = 48
    val k = 111_320.0 * cos(Math.toRadians(s.lat))
    return MapRoute(DoubleArray(n + 1) { s.lat + s.radiusM * sin(2 * PI * it / n) / 110_540.0 }, DoubleArray(n + 1) { s.lon + s.radiusM * cos(2 * PI * it / n) / k }, FloatArray(n + 1))
}

/**
 * Picks a junction or a piece of road: a tap on the map, one of the spots where you wait most, a place of
 * yours, or a position from another map. It is then written into a query.
 */
@Composable
fun SpotScreen(vm: AnalyseViewModel, onBack: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val pins by vm.pinned.collectAsStateWithLifecycle()
    val settings by LocalContainer.current.settings.data.collectAsStateWithLifecycle()
    val f = rememberFormatter(settings.miles)
    val takes = remember(vm) { vm.takesSpot() }
    val haptics = rememberHaptics()
    var lat by rememberSaveable { mutableDoubleStateOf(Double.NaN) }
    var lon by rememberSaveable { mutableDoubleStateOf(Double.NaN) }
    var radius by rememberSaveable { mutableIntStateOf(200) }
    var name by rememberSaveable { mutableStateOf("") }
    // A name typed here goes with the spot as it is moved; one that came with a place does not.
    var own by rememberSaveable { mutableStateOf(false) }
    var typed by rememberSaveable { mutableStateOf("") }
    val spot = if (lat.isNaN()) null else Spot(lat, lon, radius, name.trim())
    var passed by remember { mutableStateOf<Int?>(null) }
    var driven by remember { mutableStateOf<Driven?>(null) }
    var waits by remember { mutableStateOf<List<Triple<Spot, Long, Int>>>(emptyList()) }
    LaunchedEffect(state.trips) { if (state.trips.isNotEmpty()) { driven = vm.roads(state.trips.values.toList()); orNull { vm.waits() }?.let { waits = it } } }
    LaunchedEffect(lat, lon, radius, state.facts) { passed = null; if (!lat.isNaN() && !state.loading) passed = orNull { vm.passed(Spot(lat, lon, radius)) } }
    val centre = remember { MapCentre() }
    // The map moves to a spot chosen from the list, not to one that was just touched on it.
    var focus by remember { mutableStateOf<List<Pair<Double, Double>>?>(null) }
    fun choose(s: Spot, move: Boolean) {
        haptics.tick(); lat = short(s.lat); lon = short(s.lon)
        if (move) { name = s.name; own = false } else if (!own) name = ""
        if (move) focus = ring(s.copy(radiusM = 500)).let { r -> r.lat.toList().zip(r.lon.toList()) }
    }
    val lines = remember(driven) { driven?.roads?.roads.orEmpty().map { MapRoute(it.lat, it.lon, FloatArray(it.lat.size)) } }
    val levels = remember(driven) { driven?.roads?.roads.orEmpty().map { it.level } }
    val sheet = rememberPullSheet()
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    SheetPage(
        sheet, rememberLazyListState(), onBack, centre,
        map = { frame ->
            StretchMap(
                lines = lines, often = levels, frame = lines, a = null, b = null, stretch = spot?.let(::ring), centre = centre,
                onTap = { la, lo, _ -> choose(Spot(la, lo), false); if (sheet.rest == PullSheet.Stop.DOWN) sheet.go(PullSheet.Stop.MIDDLE) },
                modifier = Modifier.fillMaxSize(), description = stringResource(R.string.analyse_spot_map), size = frame, highlight = spot?.let { it.lat to it.lon }, focus = focus,
            )
            if (driven == null) CircularProgressIndicator(Modifier.align(Alignment.Center))
        },
        more = R.string.analyse_spot_more,
        head = {
            Column(Modifier.padding(bottom = 16.dp)) {
                // Or the first field takes the focus on older phones, and the keyboard comes up by itself.
                androidx.compose.foundation.layout.Box(Modifier.focusTarget())
                Headline(
                    if (spot == null) stringResource(R.string.analyse_near) else spot.name.ifBlank { stringResource(R.string.analyse_spot_here) },
                    if (spot == null) stringResource(R.string.analyse_spot_tap) else passed?.let { pluralStringResource(R.plurals.analyse_passed, it, it) } ?: stringResource(R.string.analyse_counting),
                )
            }
        },
    ) {
        if (spot != null) item(key = "chosen") {
            Column {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Spot.RADII.forEach { r ->
                        FilterChip(
                            radius == r, { haptics.tick(); radius = r }, { Text(stringResource(R.string.analyse_metres, r)) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = LocalPalette.current.accent.copy(alpha = 0.16f)),
                        )
                    }
                }
                OutlinedTextField(name, { name = it.take(SavedView.NAME_MAX); own = name.isNotBlank() }, Modifier.fillMaxWidth().padding(top = 8.dp), singleLine = true, label = { Text(stringResource(R.string.analyse_spot_name)) })
                FlowRow(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { haptics.confirm(); vm.askSpot(spot); onBack() }) { Text(stringResource(R.string.query_spot_here)) }
                    if (takes) TextButton(onClick = { haptics.confirm(); vm.addSpot(spot); onBack() }) { Text(stringResource(R.string.query_spot_add), color = LocalPalette.current.accentText) }
                }
            }
        }
        val yours = pins.mapNotNull { SavedView.decode(it.e.body)?.only?.spot }.filter { it.name.isNotEmpty() }.distinctBy { it.name }
        if (yours.isNotEmpty()) item(key = "yours") {
            Column {
                SectionTitle(stringResource(R.string.analyse_spots_yours))
                yours.forEach { s -> SpotRow(s.name, null) { radius = s.radiusM; choose(s, true) } }
            }
        }
        if (waits.isNotEmpty()) item(key = "waits") {
            Column {
                SectionTitle(stringResource(R.string.analyse_waits))
                waits.forEachIndexed { i, (s, ms, trips) ->
                    SpotRow(stringResource(R.string.analyse_wait, f.duration(ms)), pluralStringResource(R.plurals.analyse_wait_trips, trips, trips), i + 1) { choose(s, true) }
                }
            }
        }
        item(key = "position") {
            Column {
                SectionTitle(stringResource(R.string.analyse_position))
                OutlinedTextField(
                    typed, { s -> typed = s; position(s)?.let { (a, b) -> choose(Spot(a, b), true) } }, Modifier.fillMaxWidth(), singleLine = true,
                    placeholder = { Text("12.9716, 77.5946") }, isError = typed.length > 6 && position(typed) == null,
                    supportingText = { Text(stringResource(R.string.analyse_position_text)) },
                )
            }
        }
        val places = @Composable {
            val mine = LocalPlaces.current
            if (mine.isNotEmpty()) Column {
                SectionTitle(stringResource(R.string.analyse_places))
                mine.forEach { p -> SpotRow(p.name, null) { choose(Spot(p.lat, p.lon, radius, p.name), true) } }
            }
            Text(stringResource(R.string.analyse_spot_about), Modifier.padding(top = 24.dp), style = MaterialTheme.typography.bodySmall, color = muted)
        }
        item(key = "places") { Column { places() } }
    }
}

@Composable
private fun SpotRow(title: String, text: String?, number: Int? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (number != null) Text(number.toString(), Modifier.padding(end = 16.dp), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (text != null) Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** To a tenth of a metre: more digits only make the query longer. */
private fun short(degrees: Double) = Math.round(degrees * 1e6) / 1e6
