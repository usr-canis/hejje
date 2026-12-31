package com.canis.hejje.ui.trips

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.canis.hejje.R
import com.canis.hejje.obd.ObdLive
import com.canis.hejje.obd.ObdStatus
import com.canis.hejje.recording.LiveState

/** How well a drive is being recorded, 0 to 4: GPS by how near and how fresh its position is, the adapter by how fresh its answer is. */
internal object Signal {
    /** From here on it is good; below it is weak, and 0 is none. */
    const val GOOD = 2

    fun gps(live: LiveState, now: Long): Int {
        val age = now - live.lastFixAt
        if (!live.hasFix || age > 10_000) return 0
        val acc = live.last?.acc ?: Float.NaN
        val near = when {
            acc.isNaN() || acc <= 15f && acc > 8f -> 3
            acc <= 8f -> 4
            acc <= 30f -> 2
            else -> 1
        }
        return if (live.gap || age > 4_000) 1 else near
    }

    /** Null without an adapter: nothing is shown then. */
    fun obd(obd: ObdLive?, now: Long): Int? = when (obd?.status) {
        null, ObdStatus.OFF -> null
        ObdStatus.LOST -> 0
        ObdStatus.CONNECTING -> 1
        ObdStatus.LIVE -> { val age = now - (obd.sample?.t ?: 0L); if (age <= 2_500) 4 else if (age <= 5_000) 3 else if (age <= 8_000) 2 else 1 }
    }
}

/** How well it records, in as little as can be: for each, its name and a dot. Full is good, a ring is weak, and none is a ring and its name in [low]. */
@Composable
internal fun Signals(live: LiveState, obd: ObdLive?, now: Long, color: Color, low: Color, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Dot(stringResource(R.string.drive_signal_gps), Signal.gps(live, now), color, low)
        Signal.obd(obd, now)?.let { Dot(stringResource(R.string.drive_signal_car), it, color, low) }
    }
}

@Composable
private fun Dot(name: String, level: Int, color: Color, low: Color) {
    val c = if (level == 0) low else color
    val said = stringResource(if (level == 0) R.string.drive_signal_none else if (level < Signal.GOOD) R.string.drive_signal_weak else R.string.drive_signal_good, name)
    Row(Modifier.clearAndSetSemantics { contentDescription = said }, horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(7.dp)) {
            if (level >= Signal.GOOD) drawCircle(c) else drawCircle(c, size.minDimension / 2 - .75.dp.toPx(), style = Stroke(1.5.dp.toPx()))
        }
        Text(name, style = MaterialTheme.typography.labelMedium, color = c, maxLines = 1)
    }
}
