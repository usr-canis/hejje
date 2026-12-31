package com.canis.hejje.ui.trips

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.canis.hejje.R
import com.canis.hejje.obd.EngineLimits
import com.canis.hejje.obd.ObdLive
import com.canis.hejje.obd.ObdStatus
import com.canis.hejje.ui.ObdFormat
import com.canis.hejje.ui.components.HejjeIcons

/** What the driver should know now, the most serious first; readings that are fine are never shown while recording. */
internal enum class DriveWarning { UNWRITTEN, HOT, CHECK_ENGINE, BATTERY, ADAPTER_LOST, ADAPTER_MISSING }

/** All that is wrong now, in that order, the same as aloud ([com.canis.hejje.obd.EngineVoice]): a lamp that is always lit hides no hot engine. */
internal fun driveWarnings(obd: ObdLive?, unwritten: Boolean = false): List<DriveWarning> = buildList {
    if (unwritten) add(DriveWarning.UNWRITTEN)
    when (obd?.status) {
        ObdStatus.LOST -> add(if (obd.connected) DriveWarning.ADAPTER_LOST else DriveWarning.ADAPTER_MISSING)
        ObdStatus.LIVE -> obd.sample?.let { s ->
            if (!s.coolant.isNaN() && s.coolant >= EngineLimits.HOT_C) add(DriveWarning.HOT)
            if (obd.mil) add(DriveWarning.CHECK_ENGINE)
            if (obd.lowSince?.let { s.t - it >= EngineLimits.LOW_FOR_MS } == true) add(DriveWarning.BATTERY)
        }
        else -> Unit
    }
}

/** Each warning on a line of its own; nothing at all while all is well. */
@Composable
internal fun WarningLine(obd: ObdLive?, unwritten: Boolean, modifier: Modifier = Modifier) {
    val all = driveWarnings(obd, unwritten)
    if (all.isNotEmpty()) Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) { for (w in all) OneWarning(w, obd) }
}

@Composable
private fun OneWarning(w: DriveWarning, obd: ObdLive?) {
    val text = when (w) {
        DriveWarning.UNWRITTEN -> stringResource(R.string.drive_alert_unwritten)
        DriveWarning.CHECK_ENGINE -> stringResource(R.string.drive_alert_check)
        DriveWarning.HOT -> stringResource(R.string.drive_alert_hot, ObdFormat.temp(obd!!.sample!!.coolant))
        DriveWarning.BATTERY -> stringResource(R.string.drive_alert_battery, ObdFormat.volts(obd!!.sample!!.volts))
        DriveWarning.ADAPTER_LOST -> stringResource(R.string.drive_alert_lost)
        DriveWarning.ADAPTER_MISSING -> stringResource(R.string.drive_alert_missing)
    }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Drive.warnBack).padding(horizontal = 16.dp, vertical = 8.dp).semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(HejjeIcons.Warning, null, Modifier.size(16.dp), tint = Drive.warn)
        Text(text, style = MaterialTheme.typography.labelLarge, color = Drive.warn)
    }
}
