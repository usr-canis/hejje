package com.canis.hejje.domain

import kotlinx.serialization.json.Json

/** How views are kept as text. */
object SavedView {
    const val VIEW = "view"
    const val QUERY = "query"
    const val NAME_MAX = 60

    /**
     * Strict on purpose: a view with something this version does not know (a filter, say) must not be shown
     * without it, for its figures would be wrong. Defaults are left out, so views that use nothing new still
     * open in older versions: never change a default.
     */
    private val json = Json { ignoreUnknownKeys = false; encodeDefaults = false }

    fun encode(view: AnalyseView): String = json.encodeToString(AnalyseView.serializer(), view)

    /** Null: made by a newer Hejje, or damaged. */
    fun decode(body: String): AnalyseView? = runCatching { json.decodeFromString(AnalyseView.serializer(), body) }.getOrNull()?.takeIf { v ->
        v.show.isNotEmpty() && v.show.all { it.way in it.measure.ways } && known(v.only) && runCatching { v.time.range(java.time.LocalDate.of(2026, 1, 1)) }.isSuccess
    }

    /** Kept as plain text and numbers, so what a newer version means by them must be looked at here: else it would pass for all days, or for your own drives. */
    private fun known(o: Only): Boolean =
        (o.who == Only.MINE || o.who == Only.PASSENGER || o.who.startsWith("v") && o.who.drop(1).toLongOrNull() != null) && o.days.all { it in 1..7 } &&
            (o.fromMin ?: 0) in 0..24 * 60 && (o.untilMin ?: 0) in 0..24 * 60 && o.spot.let { it == null || it.radiusM > 0 && it.lat in -90.0..90.0 }
}
