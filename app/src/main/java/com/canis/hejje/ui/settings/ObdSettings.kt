package com.canis.hejje.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.canis.hejje.R
import com.canis.hejje.auto.ChamberReading
import com.canis.hejje.auto.EngineMotion
import com.canis.hejje.data.CarPanel
import com.canis.hejje.data.SettingsData
import com.canis.hejje.obd.FuelType
import com.canis.hejje.obd.ObdProfile
import com.canis.hejje.obd.ObdTransport
import com.canis.hejje.obd.Pid
import com.canis.hejje.obd.RpmLimit
import com.canis.hejje.ui.Routes
import com.canis.hejje.ui.components.HejjeCard
import com.canis.hejje.ui.components.HejjeIcons
import com.canis.hejje.ui.components.LocalContainer
import com.canis.hejje.ui.components.ScreenPadding
import com.canis.hejje.ui.theme.LocalPalette
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

private enum class ObdPicker { FUEL, ENGINE, CYLINDERS, MAX_RPM, PANEL }

/** The "Car data (OBD)" part of Settings: one switch while off; the adapter and its options while on. */
@Composable
fun ObdSettings(s: SettingsData, onOpen: (String) -> Unit) {
    val container = LocalContainer.current
    val scope = rememberCoroutineScope()
    var picker by remember { mutableStateOf<ObdPicker?>(null) }
    fun set(change: (SettingsData) -> SettingsData) {
        scope.launch { container.settings.update(change) }
    }
    val profile = remember(s.obdProfile) { container.obd.profile(s) }

    SwitchRow(stringResource(R.string.obd_use), stringResource(R.string.obd_use_summary), s.obdEnabled) { v ->
        set { it.copy(obdEnabled = v) }
        // Turning it on for the first time: go straight to finding an adapter.
        if (v && s.obdAddress == null) onOpen(Routes.OBD)
    }
    if (!s.obdEnabled) return

    val address = s.obdAddress
    if (address == null || profile == null) {
        SettingRow(stringResource(R.string.obd_add), stringResource(R.string.obd_add_summary), chevron = true) { onOpen(Routes.OBD) }
    } else {
        AdapterCard(s, profile, onCheck = { onOpen(Routes.obdCheck(address)) }, onChange = { onOpen(Routes.OBD) })
        SwitchRow(stringResource(R.string.obd_auto), stringResource(R.string.obd_auto_summary), s.obdAuto) { v -> set { it.copy(obdAuto = v) } }
    }
    val fuel = FuelType.entries.getOrElse(s.fuelType) { FuelType.PETROL }
    SettingRow(stringResource(R.string.obd_fuel), stringResource(R.string.obd_fuel_summary, stringResource(fuelLabel(fuel)))) { picker = ObdPicker.FUEL }
    // Only cars without an air flow sensor (or the engine's own fuel rate) need the engine size.
    if (profile != null && !profile.has(Pid.MAF) && !profile.has(Pid.FUEL_RATE)) {
        SettingRow(stringResource(R.string.obd_engine), stringResource(R.string.obd_engine_summary, s.engineCc)) { picker = ObdPicker.ENGINE }
    }
    // The chamber is offered only when the car reports what it needs (air, an oxygen sensor, the fuel system status).
    val panels = CarPanel.entries.filter { it != CarPanel.CHAMBER || ChamberReading.supported(profile, fuel) }
    val panel = CarPanel.of(s.carPanel).takeIf { it in panels } ?: CarPanel.AUTOMATIC
    SettingRow(stringResource(R.string.obd_car_panel), panelLabel(panel, withSummary = true)) { picker = ObdPicker.PANEL }
    SettingRow(stringResource(R.string.obd_cylinders), stringResource(R.string.obd_cylinders_summary, s.cylinders)) { picker = ObdPicker.CYLINDERS }
    SettingRow(
        stringResource(R.string.obd_max_rpm),
        if (s.maxRpm > 0) stringResource(R.string.obd_max_rpm_summary, rpm(s.maxRpm), rpm(RpmLimit.of(s.maxRpm).roundToInt()))
        else stringResource(R.string.obd_max_rpm_unset, rpm(RpmLimit.UNSET.roundToInt())),
    ) { picker = ObdPicker.MAX_RPM }
    if (profile != null) {
        val pct = (s.obdScale - 1f) * 100f
        SettingRow(
            stringResource(R.string.obd_speed),
            if (s.obdScaleCount < LEARNED_AFTER) stringResource(R.string.obd_speed_learning)
            else stringResource(R.string.obd_speed_summary, (if (pct >= 0) "+" else "−") + "%.1f".format(kotlin.math.abs(pct))),
        ) {}
    }
    Text(
        stringResource(R.string.obd_read_only),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = ScreenPadding).padding(top = 4.dp, bottom = 8.dp),
    )

    when (picker) {
        ObdPicker.FUEL -> ChoiceDialog(
            stringResource(R.string.obd_fuel), FuelType.entries.map { it to stringResource(fuelLabel(it)) }, fuel,
            onSelect = { v -> set { it.copy(fuelType = v.ordinal) } }, onDismiss = { picker = null },
        )
        ObdPicker.ENGINE -> ChoiceDialog(
            stringResource(R.string.obd_engine), ENGINE_SIZES.map { it to stringResource(R.string.obd_engine_cc, it) }, s.engineCc,
            onSelect = { v -> set { it.copy(engineCc = v) } }, onDismiss = { picker = null },
        )
        ObdPicker.CYLINDERS -> ChoiceDialog(
            stringResource(R.string.obd_cylinders), CYLINDERS.map { it to it.toString() }, s.cylinders,
            onSelect = { v -> set { it.copy(cylinders = v) } }, onDismiss = { picker = null },
        )
        ObdPicker.MAX_RPM -> ChoiceDialog(
            stringResource(R.string.obd_max_rpm),
            MAX_RPMS.map { it to if (it == 0) stringResource(R.string.obd_max_rpm_none) else stringResource(R.string.obd_max_rpm_value, rpm(it)) },
            s.maxRpm.takeIf { it in MAX_RPMS } ?: 0,
            onSelect = { v -> set { it.copy(maxRpm = v) } }, onDismiss = { picker = null },
        )
        ObdPicker.PANEL -> ChoiceDialog(
            stringResource(R.string.obd_car_panel), panels.map { it to panelLabel(it, withSummary = false) }, panel,
            onSelect = { v -> set { it.copy(carPanel = v.ordinal) } }, onDismiss = { picker = null },
        )
        null -> Unit
    }
}

@Composable
private fun AdapterCard(s: SettingsData, profile: ObdProfile, onCheck: () -> Unit, onChange: () -> Unit) {
    val palette = LocalPalette.current
    HejjeCard(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                s.obdName ?: s.obdAddress.orEmpty(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Chip(stringResource(if (ObdTransport.of(s.obdTransport) == ObdTransport.BLE) R.string.obd_ble else R.string.obd_classic))
        }
        Text(
            "${profile.elm} · ${profile.protocolName}", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp),
        )
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(HejjeIcons.Ok, null, Modifier.size(18.dp), tint = palette.accentText)
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.obd_checked), style = MaterialTheme.typography.bodyMedium, color = palette.accentText, fontWeight = FontWeight.SemiBold)
            val readings = profile.pids.count { it % 0x20 != 0 }
            Text(" · " + pluralStringResource(R.plurals.obd_readings, readings, readings), style = MaterialTheme.typography.bodyMedium)
        }
        val checked = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(s.obdCheckedAt))
        Text(
            stringResource(R.string.obd_last_checked, checked) + (profile.vin?.let { " · VIN …" + it.takeLast(4) } ?: ""),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onCheck, contentPadding = PaddingValues(horizontal = 14.dp)) { Text(stringResource(R.string.obd_check_again)) }
            OutlinedButton(onClick = onChange, contentPadding = PaddingValues(horizontal = 14.dp)) { Text(stringResource(R.string.obd_change)) }
        }
    }
}

/** A small tag ("Classic BT", "Paired"), in the accent's light shade or neutral. */
@Composable
fun Chip(text: String, neutral: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    Text(
        text, style = MaterialTheme.typography.labelSmall,
        color = if (neutral) scheme.onSurfaceVariant else scheme.onPrimaryContainer,
        modifier = Modifier.background(if (neutral) scheme.surfaceVariant else scheme.primaryContainer, RoundedCornerShape(8.dp))
            .padding(horizontal = 7.dp, vertical = 2.dp),
    )
}

@Composable
private fun panelLabel(p: CarPanel, withSummary: Boolean): String = when (p) {
    CarPanel.AUTOMATIC -> stringResource(R.string.obd_car_panel_auto) + if (withSummary) " · " + stringResource(R.string.obd_car_panel_auto_summary) else ""
    CarPanel.ENGINE -> stringResource(R.string.obd_car_panel_engine)
    CarPanel.CHAMBER -> stringResource(R.string.obd_car_panel_chamber) + if (withSummary) " · " + stringResource(R.string.obd_car_panel_chamber_summary) else ""
    CarPanel.COMPASS -> stringResource(R.string.obd_car_panel_compass)
}

fun fuelLabel(f: FuelType) = when (f) {
    FuelType.PETROL -> R.string.obd_fuel_petrol
    FuelType.DIESEL -> R.string.obd_fuel_diesel
    FuelType.CNG -> R.string.obd_fuel_cng
}

private const val LEARNED_AFTER = 30
private val CYLINDERS = (EngineMotion.MIN_CYLINDERS..EngineMotion.MAX_CYLINDERS).toList()
private val ENGINE_SIZES = listOf(800, 1000, 1200, 1500, 1800, 2000, 2500, 3000)
private val MAX_RPMS = listOf(0) + (4000..9000 step 500)

/** "5,500" */
private fun rpm(value: Int): String = "%,d".format(value)
