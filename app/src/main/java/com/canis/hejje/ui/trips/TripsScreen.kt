package com.canis.hejje.ui.trips

import androidx.activity.compose.BackHandler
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.canis.hejje.R
import com.canis.hejje.domain.Joining
import com.canis.hejje.ui.components.EmptyState
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.ListRow
import com.canis.hejje.ui.components.LocalContainer
import com.canis.hejje.ui.components.LocalUndo
import com.canis.hejje.ui.components.MainButton
import com.canis.hejje.ui.components.Pick
import com.canis.hejje.ui.components.RowGroup
import com.canis.hejje.ui.components.ScreenPadding
import com.canis.hejje.ui.components.ShapeMark
import com.canis.hejje.ui.components.TextAction
import com.canis.hejje.ui.components.TonalButton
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
fun TripsScreen(onTrip: (Long) -> Unit, onParked: () -> Unit, onSearch: () -> Unit, onSettings: () -> Unit = {}, onSetUp: () -> Unit = {}, onLive: () -> Unit = {}, onBackup: () -> Unit = {}) {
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
    val undo = LocalUndo.current
    val res = androidx.compose.ui.platform.LocalResources.current
    // Trips picked to be joined: a long press begins it, then every tap picks. One that is gone is no longer picked.
    var picked by rememberSaveable { mutableStateOf(LongArray(0)) }
    val chosen = remember(picked, state.all) { state.all.filter { it.id in picked } }
    val ids = remember(chosen) { chosen.mapTo(HashSet()) { it.id } }
    val picking = ids.isNotEmpty()
    fun pick(id: Long) { haptics.tick(); picked = (if (id in ids) ids - id else ids + id).toLongArray() }
    BackHandler(picking) { picked = LongArray(0) }
    Column(Modifier.fillMaxSize()) {
        val today = LocalDate.now()
        val driving by remember { derivedStateOf { live != null } }
        val list = rememberLazyListState()
        val scope = rememberCoroutineScope()
        // One with the card below it, as long as that is in sight.
        val away by remember { derivedStateOf { list.firstVisibleItemIndex > 0 } }
        val top by animateColorAsState(if (away) MaterialTheme.colorScheme.background else MaterialTheme.colorScheme.primaryContainer, label = "top")
        val ink = MaterialTheme.colorScheme.onPrimaryContainer
        if (picking) Row(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.primaryContainer).statusBarsPadding().height(64.dp).padding(start = ScreenPadding - 12.dp, end = ScreenPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val on = MaterialTheme.colorScheme.onPrimaryContainer
            IconButton(onClick = { picked = LongArray(0) }) { Icon(HejjeIcons.Close, stringResource(R.string.action_cancel), tint = on) }
            Text(stringResource(R.string.trips_picked, ids.size), Modifier.weight(1f).padding(start = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge, color = on)
            Text(f.distance(chosen.sumOf { it.distanceM }), style = MaterialTheme.typography.titleSmall, color = on)
        } else Row(Modifier.fillMaxWidth().background(top).statusBarsPadding().height(64.dp).padding(start = ScreenPadding, end = ScreenPadding - 12.dp), verticalAlignment = Alignment.CenterVertically) {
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
        val github by container.github.config.collectAsStateWithLifecycle()
        val alone = remember(state.all, state.settings, github) {
            !state.loading && !state.settings.copyAsked && state.settings.backupUri == null && !github.on &&
                (state.all.size >= ALONE_TRIPS || state.all.any { it.startTime < System.currentTimeMillis() - ALONE_MS })
        }
        // A plain snapshot of the state for the list: built from a State read, the list's items could
        // change in the middle of laying out one frame.
        val ui = state
        // The tag marks a fully loaded list, so screen tests can wait for it before moving on.
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().then(if (ui.loading) Modifier else Modifier.testTag(TRIPS_READY)), list,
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
                if (alone) CopyRow(ui.totalTrips, onOpen = onBackup) { scope.launch { container.settings.update { it.copy(copyAsked = true) } } }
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
                    EmptyState(
                        stringResource(if (ui.totalTrips == 0) R.string.trips_empty else R.string.trips_no_match),
                        action = if (ui.totalTrips > 0) null else ({ TextAction(onBackup) { Text(stringResource(R.string.trips_bring), textAlign = TextAlign.Center) } }),
                    )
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
                    TripCard(item, f, Modifier.padding(horizontal = ScreenPadding).padding(top = if (i == 0) 0.dp else 3.dp).animateItem(), first = i == 0, last = i == group.trips.lastIndex, chosen = if (picking) item.trip.id in ids else null, onLongClick = { pick(item.trip.id) }, fuelUnit = ui.settings.fuelUnit(item.trip.vehicleId, item.trip.startTime)) { if (picking) pick(item.trip.id) else onTrip(item.trip.id) }
                }
            }
        }
        if (picking) JoinBar(remember(ids, state.all) { Joining.check(ids, state.all) { state.settings.vehicle(it).id } }, ids.size, onMore = { more -> haptics.tick(); picked = (ids + more).toLongArray() }) {
            val done = R.string.detail_merged
            vm.join(ids) { u -> haptics.confirm(); undo.show(res.getString(if (u != null) done else R.string.detail_edit_failed), u) }
            picked = LongArray(0)
        }
    }
}

/** Said once, after some trips or some time: there is no second copy of them. */
@Composable
private fun CopyRow(n: Int, onOpen: () -> Unit, onNo: () -> Unit) = Box(Modifier.padding(horizontal = ScreenPadding).padding(bottom = 8.dp)) {
    RowGroup(inset = 0.dp) {
        ListRow(
            pluralStringResource(R.plurals.trips_alone, n, n), stringResource(R.string.trips_alone_note), { ShapeMark(HejjeIcons.Cloud) }, inset = 0.dp,
            end = { IconButton(onClick = onNo) { Icon(HejjeIcons.Close, stringResource(R.string.action_dismiss), tint = MaterialTheme.colorScheme.onSurfaceVariant) } }, onClick = onOpen,
        )
    }
}

private const val ALONE_TRIPS = 10
private const val ALONE_MS = 14 * 86_400_000L

/** What will be joined, or why it cannot be; a drive left out in between can be picked from here. */
@Composable
private fun JoinBar(check: Joining.Check, n: Int, onMore: (List<Long>) -> Unit, onJoin: () -> Unit) = Column(
    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).padding(horizontal = ScreenPadding, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
) {
    val between = check.between.size
    Text(
        when (check.no) {
            null -> stringResource(R.string.join_ready)
            Joining.No.ONE -> stringResource(R.string.join_one)
            Joining.No.OTHER_VEHICLE -> stringResource(R.string.join_vehicle)
            Joining.No.OVERLAP -> stringResource(R.string.join_overlap)
            Joining.No.SKIPPED -> pluralStringResource(R.plurals.join_between, between, between)
        },
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (check.no == Joining.No.SKIPPED) TonalButton({ onMore(check.between) }, Modifier.fillMaxWidth()) { Text(pluralStringResource(R.plurals.join_add, between, between)) }
    MainButton(onJoin, Modifier.fillMaxWidth(), enabled = check.no == null) { Text(if (n < 2) stringResource(R.string.join_action) else stringResource(R.string.join_action_n, n)) }
}

/** Test tag on the trip list once it has loaded. */
internal const val TRIPS_READY = "trips-ready"
