package com.canis.hejje.ui.map

import android.graphics.Bitmap
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import org.maplibre.android.maps.MapView

/** What the map shows now: the picture its engine makes of where it is, waited for a moment, or null when none comes. */
internal suspend fun MapView.picture(): Bitmap? = withTimeoutOrNull(700) { while (shown() == null) delay(16); shown() }

/** Waits until no new picture has come for a moment: all that was asked of the map is drawn. */
internal suspend fun MapView.settled() {
    delay(60)
    withTimeoutOrNull(1_200L) { while (System.nanoTime() - drawnAt < 250_000_000L) delay(16) }
}
