package com.canis.hejje.ui.trips

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.canis.hejje.R
import com.canis.hejje.obd.EngineLimits
import com.canis.hejje.obd.ObdLive
import com.canis.hejje.obd.ObdStatus
import com.canis.hejje.ui.ObdFormat
import com.canis.hejje.ui.components.HejjeIcons

/** Battery below this while the engine runs: the alternator is not charging it. */
private const val LOW_VOLTS = 12.5f

/** What the driver should know now, the most serious first; readings that are fine are never shown while recording. */
internal enum class DriveWarning { CHECK_ENGINE, HOT, BATTERY, ADAPTER_LOST, ADAPTER_MISSING }

internal fun driveWarning(obd: ObdLive?): DriveWarning? = when (obd?.status) {
    ObdStatus.LOST -> if (obd.connected) DriveWarning.ADAPTER_LOST else DriveWarning.ADAPTER_MISSING
    ObdStatus.LIVE -> obd.sample?.let { s ->
        when {
            obd.mil -> DriveWarning.CHECK_ENGINE
            !s.coolant.isNaN() && s.coolant >= EngineLimits.HOT_C -> DriveWarning.HOT
            !s.volts.isNaN() && !s.rpm.isNaN() && s.rpm > EngineLimits.CAUGHT_RPM && s.volts < LOW_VOLTS -> DriveWarning.BATTERY
            else -> null
        }
    }
    else -> null
}

/** The warning on a line of its own; nothing at all while all is well. */
@Composable
internal fun WarningLine(obd: ObdLive?, modifier: Modifier = Modifier) {
    val text = when (driveWarning(obd) ?: return) {
        DriveWarning.CHECK_ENGINE -> stringResource(R.string.drive_alert_check)
        DriveWarning.HOT -> stringResource(R.string.drive_alert_hot, ObdFormat.temp(obd!!.sample!!.coolant))
        DriveWarning.BATTERY -> stringResource(R.string.drive_alert_battery, ObdFormat.volts(obd!!.sample!!.volts))
        DriveWarning.ADAPTER_LOST -> stringResource(R.string.drive_alert_lost)
        DriveWarning.ADAPTER_MISSING -> stringResource(R.string.drive_alert_missing)
    }
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Drive.warnBack).padding(horizontal = 16.dp, vertical = 8.dp).semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(HejjeIcons.Warning, null, Modifier.size(16.dp), tint = Drive.warn)
        Text(text, style = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium), color = Drive.warn)
    }
}
