package com.canis.hejje.ui.trips

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.canis.hejje.R
import com.canis.hejje.ui.components.EmptyState
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.LocalContainer
import com.canis.hejje.ui.components.Pick
import com.canis.hejje.ui.components.ScreenPadding
import com.canis.hejje.ui.components.VehicleChooser
import com.canis.hejje.ui.components.rememberHaptics
import com.canis.hejje.ui.hejjeViewModel
import com.canis.hejje.ui.rememberFormatter
import com.canis.hejje.ui.theme.LocalPalette
import com.canis.hejje.ui.theme.Wordmark
import java.time.LocalDate
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TripsScreen(onTrip: (Long) -> Unit, onParked: () -> Unit, onSearch: () -> Unit, onSettings: () -> Unit = {}, onSetUp: () -> Unit = {}, onLive: () -> Unit = {}) {
    val container = LocalContainer.current
    val vm = hejjeViewModel { TripsViewModel(it) }
    val state by vm.state.collectAsStateWithLifecycle()
    // Collected separately: it changes with every GPS fix and must not redraw the whole list.
    val live by vm.live.collectAsStateWithLifecycle()
    var choosingVehicle by remember { mutableStateOf(false) }
    live?.takeIf { choosingVehicle }?.let { l ->
        VehicleChooser(
            state.settings.vehicles, l.vehicleId, l.passenger,
            onDone = { id, passenger -> choosingVehicle = false; vm.setLiveVehicle(id, passenger) },
            onDismiss = { choosingVehicle = false },
        )
    }
    val obd by container.obd.live.collectAsStateWithLifecycle()
    val f = rememberFormatter(state.settings.miles)
    val haptics = rememberHaptics()
    Column(Modifier.fillMaxSize()) {
        val today = LocalDate.now()
        val driving by remember { derivedStateOf { live != null } }
        val list = rememberLazyListState()
        val scope = rememberCoroutineScope()
        // One with the card below it, as long as that is in sight.
        val away by remember { derivedStateOf { list.firstVisibleItemIndex > 0 } }
        val top by animateColorAsState(if (away) MaterialTheme.colorScheme.background else MaterialTheme.colorScheme.primaryContainer, label = "top")
        val ink = MaterialTheme.colorScheme.onPrimaryContainer
        Row(Modifier.fillMaxWidth().background(top).statusBarsPadding().height(64.dp).padding(start = ScreenPadding, end = ScreenPadding - 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Wordmark(TextStyle(fontSize = 28.sp, color = ink), LocalPalette.current.accentText, Modifier.semantics { heading() }) }
            IconButton(onClick = onSearch) { Icon(HejjeIcons.Search, stringResource(R.string.action_search), tint = ink) }
            IconButton(onClick = onSettings) { Icon(HejjeIcons.Settings, stringResource(R.string.tab_settings), tint = ink) }
        }
        var choosingMonth by remember { mutableStateOf(false) }
        val months = remember(state.groups) { tripMonths(state.groups) }
        if (choosingMonth) MonthSheet(months, f, onDismiss = { choosingMonth = false }) { m ->
            choosingMonth = false
            haptics.tick()
            // The card and the tags come before the days.
            scope.launch { list.scrollToItem(m.index + if (state.tags.isEmpty()) 1 else 2) }
        }
        // A plain snapshot of the state for the list: built from a State read, the list's items could
        // change in the middle of laying out one frame.
        val ui = state
        // The tag marks a fully loaded list, so screen tests can wait for it before moving on.
        LazyColumn(
            Modifier.fillMaxSize().then(if (ui.loading) Modifier else Modifier.testTag(TRIPS_READY)), list,
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            item(key = "summary") {
                InstrumentCluster(
                    settings = ui.settings, live = live, f = f, parkedPlace = ui.parkedPlace,
                    onParked = onParked, onSetUp = onSetUp, onMap = { haptics.tick(); onLive() },
                    onVehicle = { haptics.tick(); choosingVehicle = true },
                    obd = obd.takeIf { ui.settings.obdEnabled && it.status != com.canis.hejje.obd.ObdStatus.OFF },
                    modifier = Modifier.padding(bottom = 16.dp),
                )
            }
            if (ui.tags.isNotEmpty()) {
                item(key = "tags") {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = ScreenPadding).padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ui.tags.forEach { tag ->
                            Pick(
                                selected = tag == ui.selectedTag, onClick = { haptics.tick(); vm.selectTag(tag) }, label = { Text(tag) }
                            )
                        }
                    }
                }
            }
            // While the first drive is being recorded there is nothing to explain.
            if (!ui.loading && ui.groups.isEmpty() && !(driving && ui.totalTrips == 0)) {
                item(key = "empty") {
                    EmptyState(stringResource(if (ui.totalTrips == 0) R.string.trips_empty else R.string.trips_no_match))
                }
            }
            ui.groups.forEachIndexed { index, group ->
                stickyHeader(key = "day-${group.day}") {
                    Row(
                        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background)
                            .padding(horizontal = ScreenPadding).padding(top = if (index == 0) 12.dp else 28.dp, bottom = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // The date opens a list of months, once there is more than one.
                        val open = months.size > 1
                        Row(
                            if (open) Modifier.clickable(onClickLabel = stringResource(R.string.trips_months)) { haptics.tick(); choosingMonth = true } else Modifier,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                f.dayLabel(group.day, today), style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.semantics { heading() },
                            )
                            if (open) Icon(HejjeIcons.ChevronDown, null, Modifier.padding(start = 2.dp).size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(f.distance(group.distanceM), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                itemsIndexed(group.trips, key = { _, t -> t.trip.id }) { i, item ->
                    TripCard(item, f, Modifier.padding(horizontal = ScreenPadding).padding(top = if (i == 0) 0.dp else 3.dp).animateItem(), first = i == 0, last = i == group.trips.lastIndex, fuelUnit = ui.settings.fuelUnit(item.trip.vehicleId, item.trip.startTime)) { onTrip(item.trip.id) }
                }
            }
        }
    }
}

/** Test tag on the trip list once it has loaded. */
internal const val TRIPS_READY = "trips-ready"
