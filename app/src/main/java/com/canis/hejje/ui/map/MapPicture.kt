package com.canis.hejje.ui.map

import android.graphics.Bitmap
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import kotlin.coroutines.resume
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.maplibre.android.maps.MapView

/** What the map shows now, or null where it cannot be had. */
@Suppress("RedundantSuspendModifier") // On the desktop it is waited for.
internal suspend fun MapView.picture(): Bitmap? = runCatching { texture(this)?.takeIf { it.isAvailable }?.bitmap }.getOrNull()

private fun texture(v: View): TextureView? = v as? TextureView ?: (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { texture(g.getChildAt(it)) } }

/** Waits until all that was asked of the map is drawn; [SETTLE_MS] at most, for without internet some of it never comes. */
internal suspend fun MapView.settled() {
    // What was just asked is taken up with the next frame.
    delay(60)
    withTimeoutOrNull(SETTLE_MS) {
        suspendCancellableCoroutine { c ->
            val told = object : MapView.OnDidBecomeIdleListener {
                override fun onDidBecomeIdle() { removeOnDidBecomeIdleListener(this); if (c.isActive) c.resume(Unit) }
            }
            c.invokeOnCancellation { post { removeOnDidBecomeIdleListener(told) } }
            addOnDidBecomeIdleListener(told)
        }
    }
}

private const val SETTLE_MS = 1_200L
