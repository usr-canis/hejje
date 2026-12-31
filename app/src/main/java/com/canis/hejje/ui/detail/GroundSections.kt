package com.canis.hejje.ui.detail

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.canis.hejje.R
import com.canis.hejje.data.ExtraForm
import com.canis.hejje.data.held
import com.canis.hejje.domain.Extras
import com.canis.hejje.domain.Formatter
import com.canis.hejje.domain.Saved
import com.canis.hejje.ui.components.InfoTitle
import com.canis.hejje.ui.components.ShareBars
import com.canis.hejje.ui.theme.LocalPalette

/** The kinds of road (metres of each, [Extras.UNKNOWN] included) and the landscapes of a drive; empty while they are not known. */
class GroundState(val roads: Map<String, Double> = emptyMap(), val lands: List<Extras.Crossed> = emptyList()) {
    companion object {
        /** [distanceM]: the whole drive. Where the roads of only a part of it are known (a drive that was added to), the rest is said to be unknown. */
        fun of(known: Map<String, Saved>, start: Long, end: Long, distanceM: Double) = GroundState(
            known[Extras.ROAD]?.takeIf { it.state == Extras.DONE }?.let { s ->
                val m = runCatching { Extras.sums(Extras.clip(ExtraForm.spans(s.body), start, end)) }.getOrNull() ?: return@let null
                if (s.fits(start, end)) m else m + (Extras.UNKNOWN to (m[Extras.UNKNOWN] ?: 0.0) + (distanceM - m.values.sum()).coerceAtLeast(0.0))
            }?.takeIf { m -> Extras.ROADS.any { (m[it] ?: 0.0) > 0 } }.orEmpty(),
            known.held(Extras.LAND, start, end, ExtraForm::spans)?.let { Extras.crossed(Extras.clip(it, start, end)) }.orEmpty(),
        )
    }
}

/** How much of the drive was in the city, on highways, main and small roads. What is not known is said, not shared out. */
@Composable
internal fun RoadSection(roads: Map<String, Double>, f: Formatter) {
    InfoTitle(stringResource(R.string.road_title), stringResource(R.string.road_note))
    RoadBars(roads, f)
    val unknown = roads[Extras.UNKNOWN] ?: 0.0
    if (unknown >= 100) Text(stringResource(R.string.road_unknown, f.distance(unknown)), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun RoadBars(roads: Map<String, Double>, f: Formatter) {
    val total = Extras.ROADS.sumOf { roads[it] ?: 0.0 }
    val shown = Extras.ROADS.filter { (roads[it] ?: 0.0) >= 50 }
    if (total <= 0) return
    ShareBars(
        shown.map { (roads.getValue(it) / total).toFloat() },
        value = { f.distance(roads.getValue(shown[it])) },
        label = { stringResource(roadName(shown[it])) },
        colours = LocalPalette.current.kinds.let { all -> shown.map { all[ROAD_ORDER.indexOf(it).coerceIn(all.indices)] } },
    )
}

private val ROAD_ORDER = listOf(Extras.HIGHWAY, Extras.CITY, Extras.MAIN, Extras.SMALL)

internal fun roadName(kind: String): Int = when (kind) {
    Extras.CITY -> R.string.road_city
    Extras.HIGHWAY -> R.string.road_highway
    Extras.MAIN -> R.string.road_main
    else -> R.string.road_small
}

/** The landscapes in the order they were crossed, each with where in the drive. What has no name on the map says so: the shares are of the [whole] drive. */
@Composable
internal fun LandSection(lands: List<Extras.Crossed>, whole: Double, f: Formatter) {
    InfoTitle(stringResource(R.string.land_title), stringResource(R.string.land_note))
    val parts = remember(lands, whole) { withGaps(lands, whole) }
    // The same landscape crossed twice keeps its colour.
    val names = lands.map { it.name }.distinct()
    val colours = LocalPalette.current.kinds(names.size)
    val blank = MaterialTheme.colorScheme.surfaceContainerHighest
    val total = parts.sumOf { it.toM - it.fromM }.coerceAtLeast(1.0)
    ShareBars(
        parts.map { ((it.toM - it.fromM) / total).toFloat() }, label = { parts[it].name.ifEmpty { stringResource(R.string.land_unnamed) } },
        colours = parts.map { if (it.name.isEmpty()) blank else colours[names.indexOf(it.name)] },
        value = { stringResource(R.string.land_range, f.whole(parts[it].fromM), f.whole(parts[it].toM), f.distanceUnit) },
    )
}

/** [lands] with what lies between them, before and after, as parts without a name. Under a kilometre is the map's own roughness. */
internal fun withGaps(lands: List<Extras.Crossed>, whole: Double): List<Extras.Crossed> = buildList {
    var at = 0.0
    for (l in lands) {
        if (l.fromM - at >= 1_000) add(Extras.Crossed("", at, l.fromM))
        add(l)
        at = l.toM
    }
    if (whole - at >= 1_000) add(Extras.Crossed("", at, whole))
}
