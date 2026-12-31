package com.canis.hejje.ui.routes

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.canis.hejje.R
import com.canis.hejje.data.RouteBook
import com.canis.hejje.domain.Formatter
import com.canis.hejje.ui.LocalPlaces
import com.canis.hejje.ui.components.Field
import com.canis.hejje.ui.components.ListRow
import com.canis.hejje.ui.components.LocalContainer
import com.canis.hejje.ui.components.LocalUndo
import com.canis.hejje.ui.components.MainButton
import com.canis.hejje.ui.components.RouteThumb
import com.canis.hejje.ui.components.RowGroup
import com.canis.hejje.ui.components.RowOf
import com.canis.hejje.ui.components.ScreenPadding
import com.canis.hejje.ui.components.SheetTitle
import com.canis.hejje.ui.components.TonalButton
import com.canis.hejje.ui.components.rememberHaptics
import com.canis.hejje.ui.detail.dayOf
import com.canis.hejje.ui.settings.SwitchRow
import com.canis.hejje.ui.trips.tripTitle
import kotlinx.coroutines.launch

/** Every trip, latest first, to choose the one whose way becomes a route. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChooseTrip(f: Formatter, onDismiss: () -> Unit, onTrip: (Long) -> Unit) {
    val trips by LocalContainer.current.trips.trips.collectAsStateWithLifecycle(emptyList())
    val places = LocalPlaces.current
    val haptics = rememberHaptics()
    var text by rememberSaveable { mutableStateOf("") }
    val own = remember(trips, places) { trips.filter { !it.trip.passenger }.map { it.trip to tripTitle(it.trip, f, places) } }
    val shown = remember(own, text) { own.filter { (t, title) -> text.isBlank() || title.contains(text.trim(), true) || t.note.contains(text.trim(), true) } }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.background) {
        SheetTitle(stringResource(R.string.route_choose))
        Field(text, { text = it }, Modifier.fillMaxWidth().padding(horizontal = ScreenPadding).padding(bottom = 16.dp), placeholder = { Text(stringResource(R.string.route_choose_hint)) }, singleLine = true)
        LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(start = ScreenPadding, end = ScreenPadding, bottom = 32.dp)) {
            itemsIndexed(shown, key = { _, t -> t.first.id }) { i, (t, title) ->
                RowOf(i, shown.size, 0.dp) {
                    ListRow(title, stringResource(R.string.usual_joined, f.dayOf(t.startTime) + ", " + f.time(t.startTime), f.distance(t.distanceM)), { RouteThumb(t.thumb, Modifier.size(44.dp)) }, inset = 0.dp) { haptics.tick(); onTrip(t.id) }
                }
            }
        }
    }
}

/** Marks the way of a trip as the person's own route: its name, how many drives went that way, and the way back as well. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MarkRoute(tripId: Long, f: Formatter, onDone: () -> Unit) {
    val container = LocalContainer.current
    val undo = LocalUndo.current
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    val places = LocalPlaces.current
    var shown by remember(tripId) { mutableStateOf<RouteShown?>(null) }
    var back by remember(tripId) { mutableStateOf(0) }
    var both by rememberSaveable(tripId) { mutableStateOf(false) }
    var name by rememberSaveable(tripId) { mutableStateOf<String?>(null) }
    LaunchedEffect(tripId) {
        val route = container.routes.around(tripId)
        if (route == null) { onDone(); return@LaunchedEffect }
        back = if (route.round) 0 else container.routes.back(route)
        both = back > 0
        shown = shown(container, route, false)
    }
    val it = shown ?: return
    val route = it.route
    val title = it.title(f, places)
    val done = stringResource(R.string.route_marked_done)
    ModalBottomSheet(onDismissRequest = onDone, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.background) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = ScreenPadding).padding(bottom = 24.dp).navigationBarsPadding()) {
            SheetTitle(stringResource(R.string.route_mark), inset = 0.dp)
            Field(
                name ?: title, { n -> name = n.take(RouteBook.NAME_MAX) }, Modifier.fillMaxWidth().padding(top = 12.dp), label = { Text(stringResource(R.string.route_name)) }, singleLine = true,
            )
            val n = route.drives.size
            Text(
                if (n > 1) pluralStringResource(R.plurals.route_mark_drives, n, n) else stringResource(R.string.route_mark_first),
                Modifier.padding(vertical = 16.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!route.round) RowGroup(inset = 0.dp) {
                SwitchRow(
                    stringResource(R.string.route_back_too),
                    if (back > 0) pluralStringResource(R.plurals.stretch_drives, back, back) else stringResource(R.string.route_back_none), both,
                ) { on -> haptics.tick(); both = on }
            }
            MainButton({
                haptics.confirm()
                // The places at its ends are its name already: only another one is written down, so that a place renamed later is renamed here too.
                val given = name?.trim().orEmpty().takeIf { g -> g != title }.orEmpty().ifEmpty { route.name.orEmpty().takeIf { name == null }.orEmpty() }
                scope.launch { val take = container.routes.mark(route, given, both); undo.offer(done) { take() }; onDone() }
            }, Modifier.fillMaxWidth().padding(top = 24.dp)) { Text(stringResource(R.string.route_mark)) }
            TonalButton(onDone, Modifier.fillMaxWidth().padding(top = 8.dp)) { Text(stringResource(R.string.action_cancel)) }
        }
    }
}
