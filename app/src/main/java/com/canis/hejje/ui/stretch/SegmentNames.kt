package com.canis.hejje.ui.stretch

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.canis.hejje.R
import com.canis.hejje.data.PlaceRepository
import com.canis.hejje.domain.Geo
import com.canis.hejje.domain.NamedPlace

/** Names for the ends of a segment: a saved place at or near it, else the name of the area. */
internal object SegmentNames {
    private const val NEAR_M = 500.0

    /** With [lookUp] the area's name may be asked for; without, only names already known are used. */
    suspend fun end(lat: Double, lon: Double, saved: List<NamedPlace>, places: PlaceRepository, lookUp: Boolean): String? =
        saved.map { it to Geo.distance(lat, lon, it.lat, it.lon) }
            .filter { (p, d) -> d <= maxOf(p.radiusM, NEAR_M) }
            .minByOrNull { it.second }?.first?.name
            ?: try {
                if (lookUp) places.name(lat, lon) else places.cached(lat, lon)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }?.substringBefore(", ")
}

/** "Koramangala → Electronic City", "From Home", "To Office" or "Around Koramangala"; null when neither end is known. */
@Composable
internal fun segmentTitle(from: String?, to: String?): String? = when {
    from != null && to != null -> if (from == to) stringResource(R.string.segment_around, from) else stringResource(R.string.segment_from_to, from, to)
    from != null -> stringResource(R.string.segment_from, from)
    to != null -> stringResource(R.string.segment_to, to)
    else -> null
}
