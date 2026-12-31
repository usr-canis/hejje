package com.canis.hejje.ui.insights

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.canis.hejje.AppContainer
import com.canis.hejje.R
import com.canis.hejje.data.db.TripWithTags
import com.canis.hejje.data.toPlace
import com.canis.hejje.domain.Coverage
import com.canis.hejje.domain.Formatter
import com.canis.hejje.domain.Insights
import com.canis.hejje.domain.Period
import com.canis.hejje.domain.PeriodKind
import com.canis.hejje.domain.Places
import com.canis.hejje.domain.PrivacyZones
import com.canis.hejje.ui.components.HejjeTopBar
import com.canis.hejje.ui.components.LocalUndo
import com.canis.hejje.ui.components.MainButton
import com.canis.hejje.ui.components.Pick
import com.canis.hejje.ui.components.ScreenPadding
import com.canis.hejje.ui.components.SectionTitle
import com.canis.hejje.ui.components.StatRow
import com.canis.hejje.ui.components.StatTile
import com.canis.hejje.ui.components.TonalButton
import com.canis.hejje.ui.components.label
import com.canis.hejje.ui.components.rememberHaptics
import com.canis.hejje.ui.components.tripLabel
import com.canis.hejje.ui.hejjeViewModel
import com.canis.hejje.ui.rememberFormatter
import com.canis.hejje.ui.search.DatePick
import com.canis.hejje.ui.share.LogRow
import com.canis.hejje.ui.share.Logbook
import com.canis.hejje.ui.trips.TripCard
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class LogbookViewModel(private val container: AppContainer) : ViewModel() {
    val state: StateFlow<InsightsState> = combine(container.trips.trips, container.settings.data, container.db.zones().observe()) { trips, settings, zones ->
        InsightsState(false, tripSummaries(trips, settings, zones), trips, settings)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), InsightsState())

    /** Which trip of how many is being read; null while nothing is written. */
    val reading = MutableStateFlow<Pair<Int, Int>?>(null)

    /** Each trip as it goes into the book. Its recording is read too: only that tells what was not measured. */
    suspend fun rows(trips: List<TripWithTags>): List<LogRow> = withContext(Dispatchers.Default) {
        val zones = container.db.zones().all()
        val places = zones.map { it.toPlace() }
        val hidden = Places.zones(places)
        val hiddenName = container.app.getString(R.string.pdf_private)
        val settings = container.settings.current
        fun name(lat: Double, lon: Double, known: String?) = if (PrivacyZones.inside(lat, lon, hidden)) hiddenName else Places.placeAt(lat, lon, places)?.name ?: known
        trips.mapIndexed { i, t ->
            reading.value = i + 1 to trips.size
            val e = t.trip
            val cover = runCatching { Coverage.of(container.trips.segments(e.id), container.trips.raw(e.id)) }.getOrNull()
            val unrecorded = cover?.unrecordedMs ?: 0
            LogRow(
                e.startTime, e.endTime, name(e.startLat, e.startLon, e.startPlace), name(e.endLat, e.endLon, e.endPlace), e.note.trim(),
                settings.vehicle(e.vehicleId).tripLabel(container.app, e.passenger), e.passenger, t.tags.map { it.name },
                e.distanceM, e.driveMs, e.movingMs, (e.stoppedMs - unrecorded).coerceAtLeast(0), (cover?.noGpsMs ?: 0) + unrecorded,
            )
        }
    }

    /** Outlives the page: a book once begun is written to its end. */
    fun write(uri: Uri, csv: Boolean, trips: List<TripWithTags>, title: String, below: String, f: Formatter, done: (Boolean) -> Unit) = container.scope.launch {
        val ok = runCatching {
            val rows = rows(trips)
            withContext(Dispatchers.IO) {
                container.app.contentResolver.openOutputStream(uri, "wt")!!.use { out ->
                    if (csv) out.write(Logbook.csv(rows, f.miles).toByteArray())
                    else Logbook.paper(container.app, title).let { it.write(Logbook.blocks(it, title, below, rows, f), out) }
                }
            }
        }.isSuccess
        reading.value = null
        withContext(Dispatchers.Main) { done(ok) }
    }
}

/** Trips of any time as a table to keep or hand in: the days, vehicle and tag are chosen, then it is saved as PDF or CSV. */
@Composable
fun LogbookScreen(startKind: PeriodKind, startBack: Int, startWho: String, onBack: () -> Unit, onTrip: (Long) -> Unit) {
    val vm = hejjeViewModel { LogbookViewModel(it) }
    val all by vm.state.collectAsStateWithLifecycle()
    val reading by vm.reading.collectAsStateWithLifecycle()
    val f = rememberFormatter(all.settings.miles)
    val haptics = rememberHaptics()
    val undo = LocalUndo.current
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    var who by rememberSaveable { mutableStateOf(startWho) }
    var tag by rememberSaveable { mutableStateOf<String?>(null) }
    var picking by rememberSaveable { mutableStateOf(false) }
    val mine = remember(all, who) { all.only(who) }
    val first = remember(all) { all.summaries.minOfOrNull { it.start }?.let { Insights.dayOf(it, zone) } ?: today }
    // Whole days, as two dates; empty until the trips are there, for "All" begins with the first of them.
    var days by rememberSaveable { mutableStateOf<Pair<LocalDate, LocalDate>?>(null) }
    LaunchedEffect(all.loading) { if (!all.loading && days == null) days = Period.of(startKind, today, startBack, first).let { it.from to it.to } }
    val (from, to) = days ?: (today to today)
    val inTime = remember(mine, from, to) { mine.trips.filter { Insights.dayOf(it.trip.startTime, zone).let { d -> d >= from && d <= to } }.sortedByDescending { it.trip.startTime } }
    val tags = remember(inTime) { inTime.flatMap { t -> t.tags.map { it.name } }.distinct().sorted() }
    val trips = remember(inTime, tag) { if (tag == null) inTime else inTime.filter { t -> t.tags.any { it.name == tag } } }

    val title = Logbook.span(from, to)
    val whose = when (who) {
        WHO_MINE -> stringResource(R.string.filter_my_vehicles)
        WHO_PASSENGER -> stringResource(R.string.passenger)
        else -> all.settings.vehicles.firstOrNull { "v${it.id}" == who }?.label() ?: stringResource(R.string.vehicle_not_set)
    }
    val below = listOfNotNull(whose, tag, stringResource(R.string.logbook_below, trips.size, inTime.size).takeIf { trips.size != inTime.size }).joinToString("  ·  ")
    val saved = stringResource(R.string.logbook_saved)
    val failed = stringResource(R.string.logbook_failed)
    fun write(uri: Uri?, csv: Boolean) { if (uri != null) vm.write(uri, csv, trips, title, below, f) { ok -> undo.show(if (ok) saved else failed) } }
    val pdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { write(it, false) }
    val csv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { write(it, true) }
    val file = "hejje-logbook-$from-$to"

    Column(Modifier.fillMaxSize()) {
        HejjeTopBar(stringResource(R.string.logbook), onBack)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 48.dp)) {
            item(key = "choose") {
                Row(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((label, day) in listOf(R.string.logbook_from to from, R.string.logbook_to to to)) Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainerLow).clickable { haptics.tick(); picking = true }.padding(horizontal = 14.dp, vertical = 12.dp),
                    ) {
                        Text(stringResource(label), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(day.format(DAY), style = MaterialTheme.typography.titleSmall)
                    }
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = ScreenPadding, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val month = today.withDayOfMonth(1)
                    val last = month.minusMonths(1)
                    listOf(
                        stringResource(R.string.search_date_month) to (month to today), stringResource(R.string.search_date_last_month) to (last to month.minusDays(1)),
                        stringResource(R.string.search_date_year) to (today.withDayOfYear(1) to today), stringResource(R.string.period_all) to (first to today),
                    ).forEach { (name, span) -> Pick(selected = days == span, onClick = { haptics.tick(); days = span }, label = { Text(name) }) }
                }
                if (all.settings.vehicles.size > 1 || all.trips.any { it.trip.passenger }) Head(R.string.logbook_vehicle)
                WhoChips(all, who) { haptics.tick(); who = it }
                if (tags.isNotEmpty() || tag != null) Head(R.string.logbook_tag)
                if (tags.isNotEmpty() || tag != null) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pick(selected = tag == null, onClick = { haptics.tick(); tag = null }, label = { Text(stringResource(R.string.search_tag_any)) })
                    (tags + listOfNotNull(tag)).distinct().forEach { t -> Pick(selected = tag == t, onClick = { haptics.tick(); tag = t }, label = { Text(t) }) }
                }
            }
            if (trips.isEmpty()) {
                if (!all.loading) item(key = "none") { Text(stringResource(R.string.logbook_none), Modifier.padding(horizontal = ScreenPadding, vertical = 24.dp), style = MaterialTheme.typography.bodyLarge) }
            } else {
                item(key = "sums") {
                    Head(R.string.logbook_file)
                    Column(Modifier.padding(horizontal = ScreenPadding)) {
                        StatRow {
                            StatTile(stringResource(R.string.insights_trips), trips.size.toString(), Modifier.weight(1f))
                            StatTile(stringResource(R.string.stat_distance), f.distance(trips.sumOf { it.trip.distanceM }), Modifier.weight(1f))
                            StatTile(stringResource(R.string.stat_time), f.duration(trips.sumOf { it.trip.driveMs }), Modifier.weight(1f))
                        }
                        Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            MainButton({ haptics.tick(); pdf.launch("$file.pdf") }, Modifier.weight(1f), enabled = reading == null) { Text(stringResource(R.string.logbook_save_pdf)) }
                            TonalButton({ haptics.tick(); csv.launch("$file.csv") }, Modifier.weight(1f), enabled = reading == null) { Text(stringResource(R.string.logbook_save_csv)) }
                        }
                        Text(
                            reading?.let { (i, n) -> stringResource(R.string.logbook_reading, i, n) } ?: stringResource(R.string.logbook_about),
                            Modifier.padding(top = 8.dp, bottom = 16.dp).semantics { liveRegion = LiveRegionMode.Polite },
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                item(key = "in") { Head(R.string.logbook_in) }
                itemsIndexed(trips, key = { _, t -> t.trip.id }) { i, t ->
                    TripCard(t, f, Modifier.padding(horizontal = ScreenPadding).padding(top = if (i == 0) 0.dp else 3.dp), first = i == 0, last = i == trips.lastIndex) { onTrip(t.trip.id) }
                }
            }
        }
    }
    if (picking) DatePick(onDismiss = { picking = false }) { a, b -> picking = false; days = a to (b ?: a) }
}

private val DAY = java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy")

@Composable
private fun Head(text: Int) = SectionTitle(stringResource(text), Modifier.padding(horizontal = ScreenPadding))
