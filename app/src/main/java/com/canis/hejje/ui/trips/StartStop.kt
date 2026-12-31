package com.canis.hejje.ui.trips

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.canis.hejje.R
import com.canis.hejje.recording.LiveState
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.LocalContainer
import com.canis.hejje.ui.components.LocalUndo
import com.canis.hejje.ui.components.rememberHaptics
import com.canis.hejje.ui.rememberFormatter
import kotlinx.coroutines.launch

/** Starts a drive by hand, asking for the location first when it is not allowed yet. */
@Composable
internal fun rememberStart(): () -> Unit {
    val controller = LocalContainer.current.controller
    val undo = LocalUndo.current
    val haptics = rememberHaptics()
    val context = LocalContext.current
    val needed = stringResource(R.string.trips_need_location)
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result[Manifest.permission.ACCESS_FINE_LOCATION] == true) controller.manualStart() else undo.show(needed)
    }
    return {
        haptics.confirm()
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) controller.manualStart()
        else ask.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }
}

/**
 * What can be done with the drive being recorded: mark a moment (on its page), pause it (one started by hand,
 * with no car connected) and stop it. Each is one tap, so for a moment one tap also takes it back.
 */
@Composable
internal fun DriveButtons(live: LiveState, modifier: Modifier = Modifier, mark: Boolean = false) {
    val container = LocalContainer.current
    val controller = container.controller
    val undo = LocalUndo.current
    val haptics = rememberHaptics()
    val res = LocalResources.current
    val f = rememberFormatter(container.settings.current.miles)
    val colors = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (mark) Big(HejjeIcons.Mark, stringResource(R.string.moment_mark), colors.primaryContainer, colors.onPrimaryContainer, 1.35f) {
            haptics.confirm()
            // The moment is now, however long the writing takes.
            val at = controller.time()
            val now = controller.live.value ?: return@Big
            val obd = container.obd.live.value.sample
            container.scope.launch {
                runCatching { container.moments.mark(at, now, obd) }
                    .onSuccess { id -> undo.offer(res.getString(R.string.moment_marked, f.time(at))) { container.moments.delete(id) } }
                    .onFailure { undo.show(res.getString(R.string.moment_not_marked)) }
            }
        }
        if (live.paused) Small(HejjeIcons.Resume, stringResource(R.string.action_resume)) { haptics.confirm(); controller.resumeDrive() }
        else if (live.canPause) Small(HejjeIcons.Pause, stringResource(R.string.action_pause)) { haptics.confirm(); controller.pause() }
        Big(HejjeIcons.Stop, stringResource(if (mark || live.paused || live.canPause) R.string.stop_short else R.string.stop_drive), colors.inverseSurface, colors.inverseOnSurface) {
            haptics.confirm()
            controller.manualStop()
            undo.offer(res.getString(R.string.drive_stopped), res.getString(R.string.drive_continue)) { controller.continueDrive() }
        }
    }
}

/** The one between them, a square: its icon above its word. */
@Composable
private fun Small(icon: ImageVector, text: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(onClick, Modifier.heightIn(min = 72.dp).widthIn(min = 76.dp), shape = RoundedCornerShape(24.dp), color = colors.secondaryContainer, contentColor = colors.onSecondaryContainer) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 10.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            Icon(icon, null, Modifier.size(20.dp))
            Text(text, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

@Composable
private fun RowScope.Big(icon: ImageVector, text: String, back: Color, ink: Color, share: Float = 1f, onClick: () -> Unit) {
    Surface(onClick, Modifier.weight(share).heightIn(min = 72.dp), shape = RoundedCornerShape(24.dp), color = back, contentColor = ink) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(20.dp))
            Text(text, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
