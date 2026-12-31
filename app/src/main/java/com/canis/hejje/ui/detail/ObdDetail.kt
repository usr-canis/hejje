package com.canis.hejje.ui.detail

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.canis.hejje.R
import com.canis.hejje.domain.FaultCodes
import com.canis.hejje.domain.Formatter
import com.canis.hejje.obd.ObdStats
import com.canis.hejje.ui.ObdFormat
import com.canis.hejje.ui.components.BandBars
import com.canis.hejje.ui.components.Blob
import com.canis.hejje.ui.components.GraphTime
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.InfoTitle
import com.canis.hejje.ui.components.ListRow
import com.canis.hejje.ui.components.LocalContainer
import com.canis.hejje.ui.components.PartTitle
import com.canis.hejje.ui.components.RowGroup
import com.canis.hejje.ui.components.SectionTitle
import com.canis.hejje.ui.components.SeriesChart
import com.canis.hejje.ui.components.ShapeMark
import com.canis.hejje.ui.components.StatGrid
import com.canis.hejje.ui.components.StatRow
import com.canis.hejje.ui.components.StatTile
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** From this share of the drive on, per cent, the adapter's figures are the whole drive's. */
internal const val ALL_READ = 95

/**
 * The trip's car figures from the OBD adapter: engine, time by RPM, and the car's health. [healthRead]: whether the
 * car was asked for that; null, nobody knows any more, and only what it told is shown.
 */
@Composable
internal fun ObdSections(s: ObdStats, f: Formatter, codes: FaultCodes? = null, healthRead: Boolean? = null, intake: @Composable () -> Unit = {}) {
    val est = stringResource(R.string.obd_est)
    Column {
        if (s.fuel != null) InfoTitle(stringResource(R.string.obd_engine_section), stringResource(R.string.obd_fuel_note), reading = stringResource(R.string.obd_from)) else InfoTitle(stringResource(R.string.obd_engine_section), null, reading = stringResource(R.string.obd_from))
        // Only what the car reported on this trip: no tiles of dashes for readings it never gives.
        val tiles = buildList {
            if (s.fuel != null) {
                add(stringResource(R.string.obd_fuel_used) + " · " + est to ObdFormat.fuel(s.fuel, s.fuelUnit))
                add(stringResource(R.string.obd_economy) + " · " + est to (s.economy?.let { ObdFormat.economy(it, s.fuelUnit, f.miles) } ?: "–"))
            }
            s.idleMs?.let { add(stringResource(R.string.obd_idling) to f.duration(it)) }
            s.idleFuel?.takeIf { s.idleMs != null }?.let { add(stringResource(R.string.obd_idle_fuel) + " · " + est to ObdFormat.fuel(it, s.fuelUnit)) }
            if (s.rpmMax != null) {
                add(stringResource(R.string.obd_rpm_avg_top) to (if (s.rpmAvg == null) "–" else "%,d / %,d".format(s.rpmAvg.roundToInt(), s.rpmMax.roundToInt())))
            }
            if (s.coolantMax != null) {
                add(stringResource(R.string.obd_warm_up) to (s.warmUpMs?.let { f.duration(it) } ?: "–"))
                add(stringResource(R.string.obd_coolant_peak) to ObdFormat.temp(s.coolantMax))
            }
            if (s.voltStart != null && s.voltEnd != null) add(stringResource(R.string.obd_battery) to "%.1f → %.1f V".format(s.voltStart, s.voltEnd))
        }
        StatGrid(tiles)
        val pct = (s.share * 100).roundToInt()
        // The figures above are of the time the adapter answered, not of the whole drive.
        if (pct < ALL_READ) {
            Text(stringResource(R.string.obd_part_read, pct), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        s.rpmBandsMs?.takeIf { it.sum() > 0 }?.let { bands ->
            PartTitle(stringResource(R.string.insights_rpm_bands))
            BandBars(bands.toList(), f, label = { ObdFormat.rpmBand(it, s.rpmEdges) })
        }
        // Trips stored before readings were checked: say what was left out.
        if (s.rpmLeftOut > 0) {
            Text(
                stringResource(R.string.obd_rpm_left_out, "%,d".format(s.rpmLimit.roundToInt())),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        intake()
        val asked = healthRead ?: if (s.mil || s.codes.isNotEmpty()) true else null
        if (asked != null) SectionTitle(stringResource(R.string.obd_health_section))
        if (asked != null) StatRow {
            StatTile(stringResource(R.string.obd_fault_lamp), stringResource(if (!asked) R.string.obd_not_read else if (s.mil) R.string.obd_lamp_on else R.string.obd_lamp_off), Modifier.weight(1f))
            StatTile(
                stringResource(R.string.obd_codes),
                if (!asked) stringResource(R.string.obd_not_read) else if (s.codes.isEmpty()) stringResource(R.string.obd_codes_none) else s.codes.size.toString(),
                Modifier.weight(1f),
            )
        }
        if (s.codes.isNotEmpty()) RowGroup(Modifier.padding(top = 8.dp), inset = 0.dp) { s.codes.forEach { CodeRow(it, codes) } }
        if (pct >= ALL_READ) Text(
            stringResource(R.string.obd_source_share, pct),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 10.dp),
        )
    }
}

/** What the fault codes of [s] mean, read once and only when there are any. */
@Composable
internal fun faultCodes(s: ObdStats): FaultCodes? {
    val container = LocalContainer.current
    return produceState<FaultCodes?>(null, s.codes.isEmpty()) { if (s.codes.isNotEmpty()) value = withContext(Dispatchers.IO) { runCatching { container.faultCodes }.getOrNull() } }.value
}

/** A fault code, its name and what it means in plain words. */
@Composable
private fun CodeRow(code: String, codes: FaultCodes?) {
    val known = codes?.of(code)
    val text = when {
        codes == null -> null
        known != null -> listOfNotNull(known.title, known.plain).joinToString("\n")
        else -> stringResource(if (FaultCodes.ofMaker(code)) R.string.obd_code_maker else R.string.obd_code_unknown)
    }
    ListRow(code, text, { ShapeMark(HejjeIcons.Warning, blob = Blob.TRIANGLE, back = MaterialTheme.colorScheme.tertiaryContainer, ink = MaterialTheme.colorScheme.onTertiaryContainer) }, inset = 0.dp)
}

/** The air going into the engine over the drive ([values], see [com.canis.hejje.obd.IntakeTrend]), in line with the other charts. */
@Composable
internal fun IntakeSection(values: FloatArray, selected: Int, onSelect: (Int) -> Unit, over: GraphTime? = null) {
    val known = values.filter { !it.isNaN() }
    if (known.size < 2) return
    val lo = known.min()
    val hi = known.max()
    // At least 20 degrees tall, so a steady temperature looks steady.
    val low = floor(((lo + hi) / 2f - max(20f, hi - lo) / 2f) / 5f) * 5f
    val high = ceil(((lo + hi) / 2f + max(20f, hi - lo) / 2f) / 5f) * 5f
    InfoTitle(stringResource(R.string.obd_intake), stringResource(R.string.obd_intake_note))
    SeriesChart(
        values, low, high, ObdFormat.temp(high), ObdFormat.temp(low),
        stringResource(R.string.obd_intake_description, ObdFormat.temp(lo), ObdFormat.temp(hi)),
        selected = selected, onSelect = onSelect, valueLabel = { ObdFormat.temp(it) }, over = over,
    )
    StatRow {
        StatTile(stringResource(R.string.obd_intake_low), ObdFormat.temp(lo), Modifier.weight(1f))
        StatTile(stringResource(R.string.obd_intake_high), ObdFormat.temp(hi), Modifier.weight(1f))
    }
}
