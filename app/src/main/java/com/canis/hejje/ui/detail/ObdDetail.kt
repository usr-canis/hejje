package com.canis.hejje.ui.detail

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.canis.hejje.R
import com.canis.hejje.domain.Formatter
import com.canis.hejje.obd.ObdStats
import com.canis.hejje.ui.ObdFormat
import com.canis.hejje.ui.components.SectionTitle
import com.canis.hejje.ui.components.StatRow
import com.canis.hejje.ui.components.StatTile
import com.canis.hejje.ui.theme.LocalPalette
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/** The trip's car figures from the OBD adapter: engine, RPM over time, and the car's health. */
@Composable
internal fun ObdSections(s: ObdStats, f: Formatter) {
    val est = stringResource(R.string.obd_est)
    Column {
        SectionTitle(stringResource(R.string.obd_engine_section))
        StatRow {
            StatTile(stringResource(R.string.obd_fuel_used) + " · " + est, s.fuel?.let { ObdFormat.fuel(it, s.fuelUnit) } ?: "–", Modifier.weight(1f))
            StatTile(stringResource(R.string.obd_economy) + " · " + est, s.economy?.let { ObdFormat.economy(it, s.fuelUnit, f.miles) } ?: "–", Modifier.weight(1f))
        }
        StatRow {
            StatTile(stringResource(R.string.obd_idling), f.duration(s.idleMs), Modifier.weight(1f))
            StatTile(stringResource(R.string.obd_idle_fuel), s.idleFuel?.let { ObdFormat.fuel(it, s.fuelUnit) } ?: "–", Modifier.weight(1f))
        }
        StatRow {
            StatTile(
                stringResource(R.string.obd_rpm_avg_top),
                if (s.rpmAvg == null || s.rpmMax == null) "–" else "%,d / %,d".format(s.rpmAvg.roundToInt(), s.rpmMax.roundToInt()),
                Modifier.weight(1f),
            )
            StatTile(stringResource(R.string.obd_warm_up), s.warmUpMs?.let { f.duration(it) } ?: "–", Modifier.weight(1f))
        }
        StatRow {
            StatTile(stringResource(R.string.obd_coolant_peak), s.coolantMax?.let(ObdFormat::temp) ?: "–", Modifier.weight(1f))
            StatTile(
                stringResource(R.string.obd_battery),
                if (s.voltStart == null || s.voltEnd == null) "–" else "%.1f → %.1f V".format(s.voltStart, s.voltEnd),
                Modifier.weight(1f),
            )
        }
        if (s.rpmSeries.count { !it.isNaN() } >= 2) {
            SectionTitle(stringResource(R.string.obd_rpm_over_time))
            RpmChart(s.rpmSeries, stringResource(R.string.obd_rpm_chart_description, s.rpmAvg?.roundToInt() ?: 0, s.rpmMax?.roundToInt() ?: 0))
        }
        // Trips stored before readings were checked: say what was left out.
        if (s.rpmLeftOut > 0) {
            Text(
                stringResource(R.string.obd_rpm_left_out, "%,d".format(s.rpmLimit.roundToInt())),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        SectionTitle(stringResource(R.string.obd_health_section))
        StatRow {
            StatTile(stringResource(R.string.obd_fault_lamp), stringResource(if (s.mil) R.string.obd_lamp_on else R.string.obd_lamp_off), Modifier.weight(1f))
            StatTile(
                stringResource(R.string.obd_codes),
                if (s.codes.isEmpty()) stringResource(R.string.obd_codes_none) else s.codes.joinToString(", "),
                Modifier.weight(1f),
            )
        }
        val obdPct = (s.share * 100).roundToInt()
        Text(
            stringResource(R.string.obd_source_share, obdPct, 100 - obdPct),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 10.dp),
        )
    }
}

/** Engine speed per window as a soft area chart, in the speed chart's style; gaps where unknown. */
@Composable
private fun RpmChart(rpm: FloatArray, description: String) {
    val palette = LocalPalette.current
    val grid = MaterialTheme.colorScheme.outlineVariant
    val peak = rpm.filter { !it.isNaN() }.maxOrNull() ?: 0f
    val top = max(3000f, ceil(peak / 1000f) * 1000f)
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("%,d rpm".format(top.roundToInt()), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(6.dp))
        Canvas(Modifier.fillMaxWidth().height(96.dp).semantics { contentDescription = description }) {
            val w = size.width
            val h = size.height
            for (i in 0..2) drawLine(grid, Offset(0f, h * i / 2f), Offset(w, h * i / 2f), 1.dp.toPx())
            if (rpm.size < 2) return@Canvas
            fun x(i: Int) = w * i / (rpm.size - 1)
            fun y(v: Float) = h - (v / top).coerceIn(0f, 1f) * h
            var i = 0
            while (i < rpm.size) {
                if (rpm[i].isNaN()) { i++; continue }
                val start = i
                val line = Path().apply { moveTo(x(i), y(rpm[i])) }
                i++
                while (i < rpm.size && !rpm[i].isNaN()) { line.lineTo(x(i), y(rpm[i])); i++ }
                val end = i - 1
                val area = Path().apply { addPath(line); lineTo(x(end), h); lineTo(x(start), h); close() }
                drawPath(area, Brush.verticalGradient(listOf(palette.accent.copy(alpha = 0.32f), palette.accent.copy(alpha = 0.03f))))
                drawPath(line, palette.accent, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}
