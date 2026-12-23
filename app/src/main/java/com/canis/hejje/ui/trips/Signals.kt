package com.canis.hejje.ui.trips

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.canis.hejje.R
import com.canis.hejje.obd.ObdLive
import com.canis.hejje.obd.ObdStatus
import com.canis.hejje.recording.LiveState

/** How well a drive is being recorded, 0 to 4: GPS by how near and how fresh its position is, the adapter by how fresh its answer is. */
internal object Signal {
    const val MOST = 4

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

    /** In words that fit a notification or a widget: "GPS ●●●○". */
    fun text(context: Context, live: LiveState, obd: ObdLive?, now: Long): String = listOfNotNull(
        context.getString(R.string.drive_signal_gps) to gps(live, now), obd(obd, now)?.let { context.getString(R.string.drive_signal_car) to it },
    ).joinToString("  ") { (name, n) -> name + " " + "●".repeat(n) + "○".repeat(MOST - n) }
}

/** The signals as four circles each; one or none left turns [low]. */
@Composable
internal fun Signals(live: LiveState, obd: ObdLive?, now: Long, color: Color, low: Color, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Circles(stringResource(R.string.drive_signal_gps), Signal.gps(live, now), color, low)
        Signal.obd(obd, now)?.let { Circles(stringResource(R.string.drive_signal_car), it, color, low) }
    }
}

@Composable
private fun Circles(name: String, level: Int, color: Color, low: Color) {
    val c = if (level < 2) low else color
    val said = stringResource(R.string.drive_signal_said, name, level)
    Row(Modifier.clearAndSetSemantics { contentDescription = said }, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, style = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold), color = c, maxLines = 1)
        Canvas(Modifier.width(37.dp).height(7.dp)) {
            val r = size.height / 2
            for (i in 0 until Signal.MOST) {
                val at = Offset(r + i * 10.dp.toPx(), r)
                if (i < level) drawCircle(c, r, at) else drawCircle(c.copy(alpha = .5f), r - .75.dp.toPx(), at, style = Stroke(1.5.dp.toPx()))
            }
        }
    }
}
