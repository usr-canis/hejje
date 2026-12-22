package com.canis.hejje.auto

import android.content.Context
import androidx.core.content.edit
import com.canis.hejje.notify.Notifier
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * "Follow along" chosen for a trip on the phone. With Hejje open on the car it starts there at
 * once. An app cannot open itself on the car screen, so otherwise one notification offers it, and
 * opening Hejje there within [VALID_MS] starts it too. Main thread only.
 */
class FollowAlong(context: Context, private val notifier: Notifier) {
    private val prefs = context.getSharedPreferences("follow", Context.MODE_PRIVATE)
    private val _wanted = MutableStateFlow(prefs.getLong(TRIP, 0).takeIf { it > 0 })
    /** The trip waiting to be followed on the car screen. */
    val wanted: StateFlow<Long?> = _wanted.asStateFlow()
    /** Whether Hejje is open on the car (also behind another app). */
    var carOpen = false

    enum class Asked { STARTED, NOTIFIED, WAITING }

    fun ask(tripId: Long, title: String, now: Long = System.currentTimeMillis()): Asked {
        prefs.edit { putLong(TRIP, tripId).putLong(AT, now) }
        _wanted.value = tripId
        if (carOpen) return Asked.STARTED
        return if (notifier.followAlong(title, VALID_MS)) Asked.NOTIFIED else Asked.WAITING
    }

    /** Hands the waiting trip to the car screen, once; null when there is none or it is too old. */
    fun take(now: Long = System.currentTimeMillis()): Long? {
        val id = _wanted.value ?: return null
        val at = prefs.getLong(AT, 0)
        prefs.edit { clear() }
        _wanted.value = null
        notifier.cancel(Notifier.ID_FOLLOW)
        return id.takeIf { now - at in 0..VALID_MS }
    }

    companion object {
        private const val TRIP = "trip"
        private const val AT = "at"
        const val VALID_MS = 3_600_000L
    }
}
