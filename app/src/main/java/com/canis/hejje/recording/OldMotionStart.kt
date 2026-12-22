package com.canis.hejje.recording

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * "Start by motion" is gone. A phone updated from a version that had it may still be watched by
 * Google Play services; cancelling the callbacks it was given ends that.
 */
internal object OldMotionStart {
    fun clear(context: Context) {
        val flags = PendingIntent.FLAG_NO_CREATE or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
        for (action in listOf("com.canis.hejje.action.ACTIVITY", "com.canis.hejje.action.PARKING")) runCatching {
            val intent = Intent(action).setClassName(context.packageName, "com.canis.hejje.recording.MotionReceiver")
            PendingIntent.getBroadcast(context, action.hashCode(), intent, flags)?.cancel()
        }
    }
}
