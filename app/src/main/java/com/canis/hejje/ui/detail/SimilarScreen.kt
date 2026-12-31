package com.canis.hejje.ui.detail

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.canis.hejje.AppContainer
import com.canis.hejje.R
import com.canis.hejje.data.SimilarDrives
import com.canis.hejje.domain.Usual
import com.canis.hejje.ui.LocalPlaces
import com.canis.hejje.ui.components.EmptyState
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.HejjeTopBar
import com.canis.hejje.ui.components.LinkRow
import com.canis.hejje.ui.components.PageHead
import com.canis.hejje.ui.components.RowOf
import com.canis.hejje.ui.components.ScreenPadding
import com.canis.hejje.ui.components.SectionTitle
import com.canis.hejje.ui.components.rememberHaptics
import com.canis.hejje.ui.hejjeViewModel
import com.canis.hejje.ui.rememberFormatter
import com.canis.hejje.ui.stretch.AllDrives
import com.canis.hejje.ui.stretch.ByTimeOfDay
import com.canis.hejje.ui.stretch.ChartDrive
import com.canis.hejje.ui.trips.tripTitle
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class SimilarViewModel(private val container: AppContainer, tripId: Long) : ViewModel() {
    data class State(val loading: Boolean = true, val found: SimilarDrives.Found? = null, /** What each other route goes through. */ val via: List<String?> = emptyList())

    val state = MutableStateFlow(State())
    val miles get() = container.settings.current.miles

    init {
        viewModelScope.launch {
            val found = runCatching { container.similar.of(tripId) }.getOrNull()
            state.value = State(false, found, found?.routes.orEmpty().map { null })
            // Names come one at a time, and only when place names are looked up at all.
            found?.routes?.forEachIndexed { i, r ->
                val name = runCatching { container.places.name(r.lat, r.lon) }.getOrNull() ?: return@forEachIndexed
                state.value = state.value.copy(via = state.value.via.mapIndexed { k, v -> if (k == i) name else v })
            }
        }
    }
}

/** Every drive like this one: the best time to leave, the other ways there, and each of them. */
@Composable
fun SimilarScreen(tripId: Long, onBack: () -> Unit, onTrip: (Long) -> Unit) {
    val vm = hejjeViewModel(key = "similar-$tripId") { SimilarViewModel(it, tripId) }
    val state by vm.state.collectAsStateWithLifecycle()
    val f = rememberFormatter(vm.miles)
    val haptics = rememberHaptics()
    val open: (Long) -> Unit = { haptics.tick(); onTrip(it) }
    Column(Modifier.fillMaxSize()) {
        HejjeTopBar("", onBack)
        val found = state.found
        val usual = found?.usual
        if (usual == null) {
            if (state.loading) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            else { PageHead(stringResource(R.string.similar_title), HejjeIcons.History); EmptyState(stringResource(R.string.similar_none)) }
            return@Column
        }
        val drives = usual.all
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = ScreenPadding, end = ScreenPadding, bottom = 32.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
        ) {
            item(key = "head") {
                PageHead(stringResource(R.string.similar_title), HejjeIcons.History, tripTitle(found.trip, f, LocalPlaces.current) + "\n" + pluralStringResource(R.plurals.usual_drives, drives.size, drives.size), 0.dp)
            }
            if (drives.size >= Usual.USUAL_FROM) {
                item(key = "best") {
                    BestTime(drives + usual.me, f)
                    val shown = drives + usual.me
                    val times = shown.map { ChartDrive(it.start, it.totalMs, it === usual.me) }
                    SectionTitle(stringResource(R.string.times_all))
                    AllDrives(times, Usual.quartile(drives.map { it.totalMs }, 0.5), f, f::duration) { i ->
                        if (shown[i] !== usual.me) open(shown[i].tripId)
                    }
                    SectionTitle(stringResource(R.string.stretch_by_time))
                    ByTimeOfDay(times, f::duration)
                }
            }
            if (found.routes.isNotEmpty()) {
                item(key = "routes") { SectionTitle(stringResource(R.string.similar_routes)) }
                items(found.routes.size, key = { "r-$it" }) { i ->
                    val r = found.routes[i]
                    val time = f.duration(Usual.quartile(r.drives.map { it.totalMs }, 0.5))
                    RowOf(i, found.routes.size, 0.dp) { LinkRow(
                        state.via.getOrNull(i)?.let { stringResource(R.string.similar_via, it) } ?: stringResource(R.string.similar_other),
                        stringResource(
                            R.string.usual_joined, pluralStringResource(R.plurals.stretch_drives, r.drives.size, r.drives.size),
                            stringResource(if (r.drives.size >= Usual.USUAL_FROM) R.string.similar_usually else R.string.similar_took, time),
                        ), icon = HejjeIcons.Map, inset = 0.dp,
                    ) { open(r.drives.first().tripId) } }
                }
            }
            item(key = "all") { SectionTitle(stringResource(R.string.usual_all)) }
            itemsIndexed(drives, key = { _, d -> d.tripId }) { i, d ->
                RowOf(i, drives.size, 0.dp) { LinkRow(
                    f.dayOf(d.start) + ", " + f.time(d.start),
                    stringResource(R.string.usual_joined, f.duration(d.totalMs), stringResource(R.string.similar_stood, f.duration(d.standingMs))), inset = 0.dp,
                ) { open(d.tripId) } }
            }
        }
    }
}

/** The hour of the day to set off at. It is said either way: also that it cannot be known yet, and what is missing. */
@Composable
internal fun BestTime(drives: List<com.canis.hejje.domain.DriveTime>, f: com.canis.hejje.domain.Formatter) {
    val hours = Usual.hours(drives)
    fun hour(h: Int) = String.format(Locale.ROOT, "%02d:00", h)
    SectionTitle(stringResource(R.string.similar_best))
    if (hours != null) {
        val (best, worst) = hours
        Headline(
            stringResource(R.string.similar_around, hour(best.hour)),
            stringResource(R.string.similar_best_note, f.duration(best.usualMs), f.duration(worst.usualMs), hour(worst.hour), best.drives, worst.drives),
        )
    } else {
        val known = Usual.known(drives)
        val one = known.firstOrNull()
        if (one != null && known.size > 1) Headline(
            stringResource(R.string.similar_best_same),
            known.map { stringResource(R.string.similar_best_hour, hour(it.hour), f.duration(it.usualMs)) }.joinToString(" · "),
        ) else Headline(
            stringResource(R.string.similar_best_unknown),
            if (one == null) stringResource(R.string.similar_best_few, Usual.USUAL_FROM)
            else stringResource(R.string.similar_best_one, one.drives, hour(one.hour), f.duration(one.usualMs), Usual.USUAL_FROM),
        )
    }
    Spacer(Modifier.height(16.dp))
}
