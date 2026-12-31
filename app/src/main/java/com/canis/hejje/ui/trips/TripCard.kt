package com.canis.hejje.ui.trips

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.canis.hejje.R
import com.canis.hejje.data.db.TripEntity
import com.canis.hejje.data.db.TripWithTags
import com.canis.hejje.domain.Formatter
import com.canis.hejje.domain.NamedPlace
import com.canis.hejje.domain.Places
import com.canis.hejje.ui.LocalPlaces
import com.canis.hejje.ui.ObdFormat
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.RouteThumb
import com.canis.hejje.ui.components.ShapeMark
import com.canis.hejje.ui.components.TripVehicleIcon
import com.canis.hejje.ui.theme.FigureStyle
import com.canis.hejje.ui.theme.LocalPalette

/** "Indiranagar, Bengaluru" next to a named place reads better as just "Indiranagar". */
private fun short(name: String): String = name.substringBefore(", ")

/**
 * "Indiranagar → MG Road": when both ends are in the same city the city is left out, so most
 * titles fit on one line. Until a place has a name: "From Home", "To MG Road", or just "Drive".
 */
fun tripTitle(trip: TripEntity, f: Formatter, places: List<NamedPlace> = emptyList()): String {
    val mineFrom = Places.placeAt(trip.startLat, trip.startLon, places)?.name
    val mineTo = Places.placeAt(trip.endLat, trip.endLon, places)?.name
    fun oneEnd(from: String?, to: String?): String? = when {
        from == null && to == null -> f.labels.tripUntitled
        to == null -> String.format(f.labels.tripFrom, from)
        from == null -> String.format(f.labels.tripTo, to)
        else -> null
    }
    if (mineFrom != null || mineTo != null) {
        // Next to a named place, a street name reads better without its city ("Indiranagar").
        val from = mineFrom ?: trip.startPlace?.let(::short)
        val to = mineTo ?: trip.endPlace?.let(::short)
        oneEnd(from, to)?.let { return it }
        return if (from == to) from!! else "$from \u2192 $to"
    }
    oneEnd(trip.startPlace, trip.endPlace)?.let { return it }
    val from = trip.startPlace!!
    val to = trip.endPlace!!
    if (from == to) return from
    val a = trip.startPlace?.split(", ")
    val b = trip.endPlace?.split(", ")
    if (a != null && b != null && a.size > 1 && b.size > 1 && a.last() == b.last()) {
        val x = a.dropLast(1).joinToString(", ")
        val y = b.dropLast(1).joinToString(", ")
        if (x != y) return "$x → $y"
    }
    return "$from → $to"
}

/** A trip as a row; several under each other are one group, round at the [first] and the [last]. [chosen]: picked with others by a long press; null: nothing is being picked. */
@Composable
fun TripCard(
    item: TripWithTags, f: Formatter, modifier: Modifier = Modifier, fuelUnit: String? = null, first: Boolean = true, last: Boolean = true,
    chosen: Boolean? = null, onLongClick: (() -> Unit)? = null, onClick: () -> Unit,
) {
    val trip = item.trip
    val title = tripTitle(trip, f, LocalPlaces.current)
    // No-break spaces keep "69 km/h" together when the line wraps.
    fun line(parts: List<String?>) = parts.filterNotNull().joinToString("  ·  ") { it.replace(' ', '\u00A0') }
    // Fuel (with OBD on: [fuelUnit] set) only for trips the adapter saw for most of their time.
    val fuel = fuelUnit?.let { unit -> trip.fuel?.takeIf { (trip.obdShare ?: 0.0) >= 0.5 }?.let { ObdFormat.fuel(it.toFloat(), unit) } }
    val top = if (first) 22.dp else 6.dp
    val bottom = if (last) 22.dp else 6.dp
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(top, top, bottom, bottom)
    val tap = Modifier.combinedClickable(onLongClickLabel = onLongClick?.let { stringResource(R.string.trips_select) }, onLongClick = onLongClick, onClick = onClick)
    Surface(modifier.fillMaxWidth().clip(shape).then(tap).then(if (chosen != null) Modifier.semantics { selected = chosen } else Modifier), shape = shape, color = if (chosen == true) colors.primaryContainer else colors.surfaceContainerLow) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            if (chosen == true) ShapeMark(HejjeIcons.Check, size = 52.dp, back = LocalPalette.current.accent, ink = LocalPalette.current.onAccent) else RouteThumb(trip.thumb, Modifier.size(52.dp))
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TripVehicleIcon(trip.vehicleId, trip.passenger)
                    Text("${f.time(trip.startTime)} – ${f.time(trip.endTime)}", Modifier.padding(start = 6.dp), style = MaterialTheme.typography.bodyMedium, color = muted)
                }
                Text(line(listOf(f.duration(trip.driveMs), f.speed(trip.avgMovingSpeed).replace("/", "/\u2060"), fuel)), style = MaterialTheme.typography.bodyMedium, color = muted)
                if (item.tags.isNotEmpty()) Text(
                    item.tags.joinToString("  ") { it.name }, style = MaterialTheme.typography.labelMedium,
                    color = LocalPalette.current.accentText, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp),
                )
            }
            Column(Modifier.semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.End) {
                Text(f.distanceValue(trip.distanceM), style = FigureStyle, maxLines = 1)
                Text(f.distanceUnit, style = MaterialTheme.typography.labelMedium, color = muted, maxLines = 1)
            }
        }
    }
}
