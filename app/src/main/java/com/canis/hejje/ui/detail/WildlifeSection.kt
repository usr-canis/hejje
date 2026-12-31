package com.canis.hejje.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.canis.hejje.AppContainer
import com.canis.hejje.R
import com.canis.hejje.data.db.SightingEntity
import com.canis.hejje.domain.Animal
import com.canis.hejje.domain.DriveLight
import com.canis.hejje.domain.Forest
import com.canis.hejje.domain.Formatter
import com.canis.hejje.domain.Geo
import com.canis.hejje.domain.Gpx
import com.canis.hejje.domain.LandCover
import com.canis.hejje.domain.SavedWild
import com.canis.hejje.domain.Segment
import com.canis.hejje.domain.Wildlife
import com.canis.hejje.domain.Zone
import com.canis.hejje.ui.components.AnimalIcons
import com.canis.hejje.ui.components.Blob
import com.canis.hejje.ui.components.Chevron
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.InfoTitle
import com.canis.hejje.ui.components.ListRow
import com.canis.hejje.ui.components.PartTitle
import com.canis.hejje.ui.components.RowGroup
import com.canis.hejje.ui.components.ScreenPadding
import com.canis.hejje.ui.components.SheetTitle
import com.canis.hejje.ui.components.TonalButton
import java.io.IOException
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

/** A wild part of the drive with what was recorded there, and the name of a place in it once known. */
class WildPlace(
    val found: Wildlife.Found, val near: String?,
    /** Where its animals' marks stand, once the land is known: loosely in it, as in [Wildlife.shown]. */
    val spots: List<Pair<Double, Double>> = emptyList(),
)

/** The wild parts of the drive, as they are looked up one after another. [month] is the drive's own. */
class WildState(val places: List<WildPlace> = emptyList(), val month: Int = 1, /** A place's name could not be asked for now. */ val nameless: Boolean = false) {
    companion object {
        /**
         * What others recorded along [segments]. Private places are left out of everything asked for. What
         * was looked up before is there at once; the rest comes place by place. [whole]: it is to be kept, so it
         * throws when any of it cannot be had now.
         */
        fun of(container: AppContainer, segments: List<Segment>, land: Boolean, whole: Boolean = false): Flow<WildState> = flow {
            suspend fun look(places: List<Pair<Double, Double>>, time: Long): ((Double, Double) -> LandCover.Kind?)? =
                if (!land) null else if (whole) container.landTiles.land(places, time)::at else container.landTiles.kinds(places, time)
            val hidden = container.db.zones().all().filter { it.hide }.map { Zone(it.lat, it.lon, it.radiusM) }
            val pieces = Gpx.pointsOf(segments, hidden).map { p -> p.map { DriveLight.At(it.lat, it.lon, it.time) } }.filter { it.isNotEmpty() }
            if (pieces.isEmpty()) return@flow
            val all = pieces.flatten()
            val time = all[all.size / 2].time
            val month = Wildlife.month(time)
            // Without the land only the reserves are known to be wild.
            val kind = look(all.map { it.lat to it.lon }, time) ?: { _, _ -> null }
            val stretches = Wildlife.stretches(pieces, container.reserves, kind)
            // The land around the wild parts too, for what the forests cover.
            val around = (if (stretches.isNotEmpty()) look(stretches.flatMap(Forest::reach), time) else null) ?: { _, _ -> null }
            val forests = HashMap<Wildlife.Stretch, Forest?>()
            val records = LinkedHashMap<Wildlife.Cell, List<Wildlife.Record>>()
            val names = HashMap<Int, String?>()
            var nameless = false
            for (i in stretches.indices) {
                for (c in Wildlife.cells(stretches[i])) if (c !in records) {
                    val found = container.wildlife.of(c, month)
                    if (found != null) records[c] = found else if (whole) throw IOException("No records now")
                }
                if (stretches[i].reserve == null) {
                    // About a kilometre: enough for the name, and not where the vehicle was.
                    fun rough(v: Double) = Math.round(v * 100) / 100.0
                    try { names[i] = container.places.nameOrFail(rough(stretches[i].lat), rough(stretches[i].lon))?.substringBefore(',') } catch (_: IOException) { nameless = true }
                }
                val done = stretches.take(i + 1)
                val taken = ArrayList<Pair<Double, Double>>()
                emit(WildState(Wildlife.found(done, records.values.flatten()).map { f ->
                    val forest = forests.getOrPut(f.stretch) { Forest.of(f.stretch, container.reserves, around) }
                    val spots = forest?.places(Wildlife.shown(f).size, taken).orEmpty()
                    taken += spots
                    WildPlace(f, names[stretches.indexOf(f.stretch)], spots)
                }, month, nameless))
            }
        }.flowOn(Dispatchers.Default)

        /** As it was kept with the trip, of which now only [from] to [to] is left. */
        fun of(saved: SavedWild?, from: Long, to: Long): WildState {
            if (saved == null) return WildState()
            fun animal(name: String) = Animal.entries.firstOrNull { it.name == name } ?: Animal.PAW
            fun kinds(l: List<SavedWild.Kind>) = l.map { Wildlife.Species(it.name, it.sci, animal(it.animal), it.count) }
            return WildState(
                saved.places.filter { it.t.isNotEmpty() && it.t.first() < to && it.t.last() > from }.map { p ->
                    val points = p.t.indices.map { DriveLight.At(p.lat[it], p.lon[it], p.t[it]) }
                    val land = LandCover.Kind.entries.firstOrNull { it.name == p.land } ?: LandCover.Kind.MIXED
                    val found = Wildlife.Found(Wildlife.Stretch(points, p.km, land, p.reserve), kinds(p.near), kinds(p.hidden), if (p.years.size == 2) p.years[0]..p.years[1] else IntRange.EMPTY, p.mark?.let(::animal))
                    WildPlace(found, p.name, p.spotLat.zip(p.spotLon))
                }, saved.month,
            )
        }
    }

    /** To be kept with the trip. */
    fun saved(): SavedWild {
        fun kinds(l: List<Wildlife.Species>) = l.map { SavedWild.Kind(it.name, it.sci, it.animal.name, it.count) }
        fun short(v: Double) = Math.round(v * 1e5) / 1e5
        return SavedWild(month, places.map { p ->
            val s = p.found.stretch
            SavedWild.Place(
                s.points.map { it.time }, s.points.map { short(it.lat) }, s.points.map { short(it.lon) }, s.km, s.kind.name, s.reserve, kinds(p.found.near), kinds(p.found.hidden),
                if (p.found.years.isEmpty()) emptyList() else listOf(p.found.years.first, p.found.years.last), p.found.mark?.name, p.near, p.spots.map { short(it.first) }, p.spots.map { short(it.second) },
            )
        })
    }
}

/** An own sighting as this trip shows it: [here] when it was seen on this drive, else it came back from another. [passed] is when this drive went by. */
class MySighting(val entity: SightingEntity, val here: Boolean, val passed: Long) {
    val animal get() = animalOf(entity.kind)

    companion object {
        private const val SAME_PLACE_M = 1_000.0

        /** The sightings made on this drive, and those of other drives it passed within about a kilometre of. */
        fun on(all: List<SightingEntity>, segments: List<Segment>): List<MySighting> {
            if (all.isEmpty() || segments.isEmpty()) return emptyList()
            val points = Gpx.pointsOf(segments, emptyList()).flatten()
            val from = segments.minOf { it.start }
            val to = segments.maxOf { it.end }
            return all.mapNotNull { s ->
                if (s.time in from..to) return@mapNotNull MySighting(s, true, s.time)
                // A degree of latitude is 111 km: most are ruled out without measuring.
                val p = points.filter { kotlin.math.abs(it.lat - s.lat) < 0.0095 }.minByOrNull { Geo.distance(it.lat, it.lon, s.lat, s.lon) } ?: return@mapNotNull null
                if (Geo.distance(p.lat, p.lon, s.lat, s.lon) <= SAME_PLACE_M) MySighting(s, false, p.time) else null
            }.sortedWith(compareBy({ !it.here }, { it.passed }))
        }
    }
}

internal fun animalOf(kind: String) = Animal.entries.firstOrNull { it.name == kind } ?: Animal.PAW

private fun monthName(month: Int) = Month.of(month).getDisplayName(TextStyle.SHORT, Locale.getDefault())

@Composable
private fun monthsText(month: Int) = Wildlife.months(month).let { stringResource(R.string.wild_months, monthName(it.first()), monthName(it.last())) }

/** "Bandipur Tiger Reserve", "Forest near Kakanakote". */
@Composable
internal fun WildPlace.title(): String {
    found.stretch.reserve?.let { return stringResource(R.string.wild_reserve, it) }
    val kind = landName(found.stretch.kind)
    return near?.let { stringResource(R.string.wild_near, kind, it) } ?: kind
}

/** "Forest", "Grassland". */
@Composable
internal fun landName(land: LandCover.Kind): String =
    stringResource(
        when (land) {
            LandCover.Kind.SHRUB -> R.string.wild_scrub
            LandCover.Kind.GRASS -> R.string.wild_grassland
            LandCover.Kind.WETLAND -> R.string.wild_wetland
            LandCover.Kind.SAVANNA -> R.string.wild_woodland
            else -> R.string.wild_forest
        },
    )

/** What lives along the wild parts of the drive, the tiger reserves it went through, and what the user saw. */
@Composable
internal fun WildlifeSection(state: WildState, mine: List<MySighting>, f: Formatter, onPlace: (Int) -> Unit, onSighting: (Long) -> Unit, onAdd: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column {
        InfoTitle(stringResource(R.string.wild_title), stringResource(R.string.wild_note))
        // Tiger country says so first.
        val reserves = state.places.filter { it.found.stretch.reserve != null }
        if (reserves.isNotEmpty()) {
            val km = f.distance(reserves.sumOf { it.found.stretch.km } * 1000)
            Text(stringResource(R.string.wild_through, km, reserves.singleOrNull()?.title() ?: stringResource(R.string.wild_reserves)), Modifier.padding(bottom = 4.dp), style = MaterialTheme.typography.titleLarge)
            if (reserves.size > 1) {
                Text(reserves.joinToString(" · ") { it.found.stretch.reserve + " " + f.distance(it.found.stretch.km * 1000) }, Modifier.padding(bottom = 4.dp), style = MaterialTheme.typography.bodyMedium)
            }
        }
        val recorded = state.places.withIndex().filter { it.value.found.mark != null }
        if (recorded.isNotEmpty()) {
            Text(stringResource(R.string.wild_recorded, monthsText(state.month)), Modifier.padding(bottom = 4.dp), style = MaterialTheme.typography.bodyMedium, color = muted)
            RowGroup(Modifier.padding(top = 4.dp), inset = 0.dp) { for ((i, p) in recorded) {
                val all = p.found.all
                val rest = all.size - 2
                val first = all.take(2).joinToString(", ") { it.name }
                AnimalRow(p.found.mark!!, false, p.title(), if (rest > 0) pluralStringResource(R.plurals.wild_more, rest, first, rest) else first) { onPlace(i) }
            } }
        }
        if (mine.isNotEmpty()) {
            PartTitle(stringResource(R.string.wild_mine))
            RowGroup(Modifier.padding(top = 4.dp), inset = 0.dp) { for (s in mine) {
                val name = s.entity.name ?: stringResource(AnimalIcons.label(s.animal))
                AnimalRow(
                    s.animal, true, if (s.entity.count > 1) stringResource(R.string.usual_joined, name, s.entity.count.toString()) else name,
                    if (s.here) f.time(s.entity.time) else stringResource(R.string.wild_seen_before, f.dayOf(s.entity.time)),
                ) { onSighting(s.entity.id) }
            } }
        }
        TonalButton(onAdd, Modifier.padding(top = 16.dp)) {
            Icon(HejjeIcons.Plus, null, Modifier.padding(end = 8.dp).size(20.dp))
            Text(stringResource(R.string.sighting_add))
        }
    }
}

/** An animal's drawing with two lines beside it: outlined for what others recorded, filled for the user's own. */
@Composable
private fun AnimalRow(animal: Animal, mine: Boolean, title: String, note: String, end: String? = null, onClick: (() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    ListRow(
        title, note, {
            Box(Modifier.size(48.dp).clip(Blob.FLOWER.shape).background(if (mine) colors.inverseSurface else colors.secondaryContainer), contentAlignment = Alignment.Center) {
                Icon(AnimalIcons.icon(animal), null, Modifier.size(28.dp), tint = if (mine) colors.inverseOnSurface else colors.onSecondaryContainer)
            }
        }, inset = 0.dp, onClick = onClick, end = {
            if (end != null) Text(end, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            if (onClick != null) Chevron()
        },
    )
}

/** Everything recorded in one wild part of the drive. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WildPlaceSheet(place: WildPlace, month: Int, f: Formatter, onDismiss: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.background) {
        LazyColumn(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding)) {
            item {
                val years = place.found.years
                val when_ = if (years.isEmpty()) monthsText(month) else stringResource(R.string.wild_years, monthsText(month), if (years.first == years.last) "${years.first}" else "${years.first}–${years.last}")
                SheetTitle(place.title(), stringResource(R.string.usual_joined, stringResource(R.string.wild_of_drive, f.distance(place.found.stretch.km * 1000)), when_), inset = 0.dp)
            }
            for ((title, note, list) in listOf(
                Triple(R.string.wild_in_forest, R.string.wild_in_forest_note, place.found.hidden), Triple(R.string.wild_by_road, R.string.wild_by_road_note, place.found.near),
            )) {
                if (list.isEmpty()) continue
                item {
                    PartTitle(stringResource(title))
                    Text(if (note == R.string.wild_by_road_note) stringResource(note, f.distance(Wildlife.NEAR_KM * 1000).replace(Regex("[.,]0(?= )"), "")) else stringResource(note), Modifier.padding(bottom = 4.dp), style = MaterialTheme.typography.bodyMedium, color = muted)
                }
                item { RowGroup(Modifier.padding(top = 8.dp), inset = 0.dp) { for (it in list.take(SHOWN)) AnimalRow(it.animal, false, it.name, it.sci, pluralStringResource(R.plurals.wild_records, it.count, it.count)) } }
                if (list.size > SHOWN) item { Text(stringResource(R.string.wild_and_more, list.size - SHOWN), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, color = muted) }
            }
            item { Text(stringResource(R.string.wild_credit), Modifier.padding(top = 24.dp, bottom = 32.dp), style = MaterialTheme.typography.bodySmall, color = muted) }
        }
    }
}

private const val SHOWN = 12
