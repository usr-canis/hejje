package com.canis.hejje.recording

import android.content.Context
import androidx.core.content.edit

/** When the parked place was measured, if that was well before the drive ended: the vehicle may stand elsewhere. */
object ParkedFix {
    private const val OLD_MS = 60_000L

    private fun prefs(context: Context) = context.getSharedPreferences("parked-fix", Context.MODE_PRIVATE)

    fun note(context: Context, parkedAt: Long, fixAt: Long, accuracyM: Float = Float.NaN) = prefs(context).edit {
        clear()
        if (accuracyM > 0) putFloat("$parkedAt-m", accuracyM)
        if (parkedAt - fixAt > OLD_MS) putLong(parkedAt.toString(), fixAt)
    }

    /** The time of the last position before [parkedAt], when it is too old to be the parked place; else null. */
    fun of(context: Context, parkedAt: Long): Long? = prefs(context).getLong(parkedAt.toString(), 0).takeIf { it > 0 }

    /** How far off that position may be, m; null when nobody said. */
    fun accuracy(context: Context, parkedAt: Long): Float? = prefs(context).getFloat("$parkedAt-m", 0f).takeIf { it > 0 }
}
