package com.canis.hejje.ui.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.canis.hejje.AppContainer
import com.canis.hejje.R
import com.canis.hejje.data.db.SightingEntity
import com.canis.hejje.domain.Animal
import com.canis.hejje.domain.Geo
import com.canis.hejje.domain.Gpx
import com.canis.hejje.ui.components.AnimalIcons
import com.canis.hejje.ui.components.Blob
import com.canis.hejje.ui.components.EmptyState
import com.canis.hejje.ui.components.Field
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.HejjeTopBar
import com.canis.hejje.ui.components.LocalUndo
import com.canis.hejje.ui.components.MainButton
import com.canis.hejje.ui.components.ScreenPadding
import com.canis.hejje.ui.components.TextAction
import com.canis.hejje.ui.components.rememberHaptics
import com.canis.hejje.ui.components.sliderColors
import com.canis.hejje.ui.hejjeViewModel
import com.canis.hejje.ui.map.MapRoute
import com.canis.hejje.ui.map.TripMap
import com.canis.hejje.ui.map.WildMark
import com.canis.hejje.ui.rememberFormatter
import com.canis.hejje.ui.theme.LocalPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The places of a drive a sighting can be put on. */
class SightingRoad(private val points: List<Gpx.Point>) {
    val size get() = points.size
    private val along = DoubleArray(points.size).also { for (i in 1 until it.size) it[i] = it[i - 1] + Geo.distance(points[i - 1].lat, points[i - 1].lon, points[i].lat, points[i].lon) }

    operator fun get(i: Int) = points[i]

    fun fraction(i: Int): Float = if (along.last() > 0) (along[i] / along.last()).toFloat() else 0f

    fun at(fraction: Float): Int = along.indices.minBy { kotlin.math.abs(along[it] - fraction * along.last()) }

    fun at(time: Long): Int = points.indices.minBy { kotlin.math.abs(points[it].time - time) }

    /**
     * The point nearest to where the finger is. On a road driven twice it stays on the pass it was on ([now]),
     * so dragging along it does not jump to hours later.
     */
    fun nearest(lat: Double, lon: Double, now: Int): Int {
        fun far(i: Int) = Geo.distance(points[i].lat, points[i].lon, lat, lon)
        val best = points.indices.minBy(::far)
        val same = points.indices.filter { kotlin.math.abs(along[it] - along[now]) < NEAR_M }.minBy(::far)
        return if (far(same) <= far(best) + 30) same else best
    }

    private companion object { const val NEAR_M = 5_000.0 }
}

class SightingViewModel(private val container: AppContainer, tripId: Long, id: Long) : ViewModel() {
    class State(val routes: List<MapRoute>, val road: SightingRoad, val old: SightingEntity?)

    val state = MutableStateFlow<State?>(null)
    /** There is no route to put an animal on. */
    val nothing = MutableStateFlow(false)
    val miles get() = container.settings.current.miles

    init {
        viewModelScope.launch {
            val segments = container.trips.segments(tripId)
            val points = Gpx.pointsOf(segments, emptyList())
            if (points.sumOf { it.size } < 2) { nothing.value = true; return@launch }
            state.value = State(segments.map { MapRoute.of(it.data.route) }.filter { it.size > 0 }, SightingRoad(points.flatten()), container.db.sightings().byId(id))
        }
    }

    fun save(s: SightingEntity, done: () -> Unit) = container.scope.launch {
        container.db.sightings().upsert(s)
        withContext(Dispatchers.Main) { done() }
    }

    fun remove(s: SightingEntity, done: (suspend () -> Unit) -> Unit) = container.scope.launch {
        container.db.sightings().delete(s.id)
        withContext(Dispatchers.Main) { done { container.db.sightings().upsert(s) } }
    }
}

/** Adds or changes an animal the user saw: which, how many, and where along the drive. */
@Composable
fun SightingScreen(tripId: Long, id: Long, onBack: () -> Unit) {
    val vm = hejjeViewModel(key = "sighting-$tripId-$id") { SightingViewModel(it, tripId, id) }
    val state by vm.state.collectAsStateWithLifecycle()
    val f = rememberFormatter(vm.miles)
    val haptics = rememberHaptics()
    val undo = LocalUndo.current
    val palette = LocalPalette.current
    val colors = MaterialTheme.colorScheme
    val muted = colors.onSurfaceVariant
    val msgSaved = stringResource(R.string.sighting_saved)
    val msgRemoved = stringResource(R.string.sighting_removed)
    Column(Modifier.fillMaxSize()) {
        HejjeTopBar(stringResource(if (id > 0) R.string.sighting_edit else R.string.sighting_add), onBack)
        val nothing by vm.nothing.collectAsStateWithLifecycle()
        val s = state
        if (s == null) {
            if (nothing) EmptyState(stringResource(R.string.sighting_none))
            else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Column
        }
        val road = s.road
        val old = s.old
        // One seen on another drive keeps its place and time until it is moved.
        var at by remember(s) { mutableStateOf(old?.let { o -> road.at(o.time).takeIf { Geo.distance(road[it].lat, road[it].lon, o.lat, o.lon) < 200 } ?: road.nearest(o.lat, o.lon, 0) } ?: (road.size / 2)) }
        var moved by remember(s) { mutableStateOf(old == null) }
        var animal by remember(s) { mutableStateOf(old?.let { animalOf(it.kind) } ?: Animal.ELEPHANT) }
        var name by remember(s) { mutableStateOf(old?.name.orEmpty()) }
        var count by remember(s) { mutableStateOf(old?.count ?: 1) }
        val lat = if (moved) road[at].lat else old!!.lat
        val lon = if (moved) road[at].lon else old!!.lon
        val time = if (moved) road[at].time else old!!.time
        Box(Modifier.fillMaxWidth().weight(1f)) {
            TripMap(
                s.routes, Modifier.fillMaxSize(), bySpeed = false, description = stringResource(R.string.sighting_map),
                pin = WildMark("pin", lat, lon, animal, true, time), onPin = { la, lo -> at = road.nearest(la, lo, at); moved = true },
            )
        }
        Column(Modifier.fillMaxWidth().imePadding().navigationBarsPadding()) {
            val low = LocalConfiguration.current.screenHeightDp * 0.42f
            Column(Modifier.heightIn(max = low.dp).verticalScroll(rememberScrollState()).padding(horizontal = ScreenPadding)) {
                Text(stringResource(R.string.usual_joined, f.dayOf(time), f.time(time)), Modifier.padding(top = 16.dp), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.sighting_drag), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, color = muted)
                val where = stringResource(R.string.sighting_where)
                Slider(
                    road.fraction(at), { at = road.at(it); moved = true }, Modifier.semantics { contentDescription = where },
                    colors = sliderColors(),
                )
                // Labels need the room: fewer in a row on a small screen or with large text.
                val across = if (LocalConfiguration.current.screenWidthDp / LocalDensity.current.fontScale < 350) 4 else 6
                for (row in Animal.entries.chunked(across)) Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (a in row) {
                        val on = a == animal
                        Column(
                            Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).selectable(on, role = Role.RadioButton) { haptics.tick(); animal = a }.padding(vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Surface(shape = Blob.FLOWER.shape, color = if (on) colors.primary else colors.surfaceContainerHigh, contentColor = if (on) colors.onPrimary else colors.onSurface) {
                                Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) { Icon(AnimalIcons.icon(a), null, Modifier.size(28.dp)) }
                            }
                            Text(
                                stringResource(AnimalIcons.label(a)), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                color = if (on) colors.onSurface else muted, textAlign = TextAlign.Center,
                            )
                        }
                    }
                    repeat(across - row.size) { Spacer(Modifier.weight(1f)) }
                }
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Field(name, { name = it.take(30) }, Modifier.weight(1f), label = { Text(stringResource(R.string.sighting_name)) }, singleLine = true)
                    Spacer(Modifier.size(8.dp))
                    IconButton(onClick = { haptics.tick(); count-- }, enabled = count > 1) { Icon(HejjeIcons.Minus, stringResource(R.string.sighting_fewer), Modifier.size(20.dp)) }
                    val many = stringResource(R.string.sighting_count, count)
                    Text("$count", Modifier.widthIn(min = 24.dp).semantics { contentDescription = many }, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                    IconButton(onClick = { haptics.tick(); count++ }, enabled = count < 99) { Icon(HejjeIcons.Plus, stringResource(R.string.sighting_more), Modifier.size(20.dp)) }
                }
                Text(stringResource(R.string.sighting_private), Modifier.padding(top = 16.dp), style = MaterialTheme.typography.bodySmall, color = muted)
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (old != null) TextAction(onClick = { haptics.confirm(); vm.remove(old) { back -> undo.offer(msgRemoved) { back() }; onBack() } }) { Text(stringResource(R.string.action_delete), color = colors.error) }
                MainButton(
                    onClick = {
                        haptics.confirm()
                        vm.save(SightingEntity(old?.id ?: 0, animal.name, name.trim().ifEmpty { null }, count, lat, lon, time, old?.createdAt ?: System.currentTimeMillis())) { undo.show(msgSaved); onBack() }
                    },
                    Modifier.weight(1f)
                ) { Text(stringResource(R.string.action_save)) }
            }
        }
    }
}
